package com.neuq.tt.core.network

import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Cookie 落盘的最小接口：生产由 Keystore 加密实现，单测用内存实现。 */
interface CookieStorage {
    fun read(): String?
    fun write(value: String)
    fun clear()
}

/** 一条已解析的 Cookie。`expiresAt == null` 表示会话 Cookie。 */
data class StoredCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String,
    val expiresAt: Long?,
    val secure: Boolean,
    val httpOnly: Boolean,
    /** 无 Domain 属性时为 true：只发回原 host，不能泄漏到子域。 */
    val hostOnly: Boolean,
    val createdAt: Long,
)

/**
 * 教务 Cookie 的持久实现。
 *
 * 与旧版 `CookieJar.java` 的差异（都是旧版的边界缺陷）：
 * - `Max-Age=0` 与负数一律视为删除；旧版把 0 当会话 Cookie，删不掉。
 * - `Max-Age` 存在时严格优先于 `Expires`，即使 `Max-Age` 解析失败也按删除处理。
 * - 区分 host-only 与 Domain Cookie：没有 Domain 的 Cookie 不会被发到子域。
 * - 发送前按 path 长度、创建时间排序（RFC 6265 的推荐顺序），不再按插入顺序。
 * - 只持久化本层自己的 JSON；不读取、不迁移旧版明文 `neuq_cookies`。
 * - Domain 属性只接受与请求 host 完全一致的值：`Domain=neuq.edu.cn` 这类父域 Cookie 直接丢弃，
 *   不在 ids 与 jwxt 之间共享（旧版会共享，但没有业务理由）。
 */
class PersistentCookieJar(
    private val storage: CookieStorage,
    private val clock: () -> Long = System::currentTimeMillis,
    /** 允许出现 Cookie 的 host 白名单；默认就是两个教务域，杜绝父域 Cookie 串站。 */
    private val allowedHosts: Set<String> = RedirectPolicy.PRODUCTION_ORIGINS.map { it.host }.toSet(),
) {

    private val lock = Any()
    private val cookies = mutableListOf<StoredCookie>()

    init {
        load()
    }

    /** 返回可直接放进 `Cookie` 请求头的值；没有匹配项时返回 null。 */
    fun headerFor(url: HttpUrl): String? = synchronized(lock) {
        val now = clock()
        pruneLocked(now)
        val host = url.host.lowercase(Locale.US)
        val requestPath = url.encodedPath.ifEmpty { "/" }
        val matched = cookies.filter { cookie ->
            (!cookie.secure || url.isHttps) &&
                domainMatches(cookie, host) &&
                pathMatches(cookie.path, requestPath)
        }.sortedWith(
            compareByDescending<StoredCookie> { it.path.length }
                .thenBy { it.createdAt }
        )
        if (matched.isEmpty()) null else matched.joinToString("; ") { "${it.name}=${it.value}" }
    }

    /**
     * 处理一条响应的全部 `Set-Cookie`。
     * 调用方必须在决定是否跟随重定向前调用，保证跳转后的请求能带上新 Cookie。
     *
     * 内存状态与落盘保持一致：先快照，全部解析完再持久化；持久化失败则回滚到快照并把
     * [CookieStorageException] 原样抛出。不允许「写入失败但内存里已经用上了新 Cookie」。
     */
    fun saveFromResponse(url: HttpUrl, setCookieHeaders: List<String>) {
        if (setCookieHeaders.isEmpty()) return
        val now = clock()
        synchronized(lock) {
            val before = cookies.toList()
            try {
                setCookieHeaders.forEach { parseAndApply(url, it, now) }
                pruneLocked(now)
                persistLocked()
            } catch (failure: Exception) {
                cookies.clear()
                cookies.addAll(before)
                throw failure
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            cookies.clear()
            storage.clear()
        }
    }

    /** 当前内存中的全部 Cookie；仅供测试与诊断，不对外暴露。 */
    internal fun snapshot(): List<StoredCookie> = synchronized(lock) { cookies.toList() }

    private fun parseAndApply(url: HttpUrl, raw: String, now: Long) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return

        val parts = trimmed.split(';')
        val pair = parts[0]
        val eq = pair.indexOf('=')
        if (eq <= 0) return
        val name = pair.substring(0, eq).trim()
        val value = pair.substring(eq + 1).trim()
        if (name.isEmpty()) return

        var domainAttr: String? = null
        var pathAttr: String? = null
        var maxAgePresent = false
        var maxAge: Long = 0
        var expiresAt: Long? = null
        var secure = false
        var httpOnly = false

        for (i in 1 until parts.size) {
            val attr = parts[i].trim()
            if (attr.isEmpty()) continue
            val attrEq = attr.indexOf('=')
            val key = (if (attrEq < 0) attr else attr.substring(0, attrEq)).trim().lowercase(Locale.US)
            val attrValue = if (attrEq < 0) "" else attr.substring(attrEq + 1).trim()
            when (key) {
                "domain" -> if (attrValue.isNotEmpty()) {
                    domainAttr = attrValue.removePrefix(".").lowercase(Locale.US)
                }
                "path" -> if (attrValue.startsWith("/")) pathAttr = attrValue
                "max-age" -> {
                    maxAgePresent = true
                    /* 解析失败按 0 处理：既然声明了 Max-Age，就不能退回用 Expires 猜测。 */
                    maxAge = attrValue.toLongOrNull() ?: 0L
                }
                "expires" -> if (!maxAgePresent) {
                    parseHttpDate(attrValue)?.let { expiresAt = it }
                }
                "secure" -> secure = true
                "httponly" -> httpOnly = true
            }
        }

        val host = url.host.lowercase(Locale.US)
        val hostOnly: Boolean
        val domain: String
        if (domainAttr != null) {
            /*
             * 只接受与请求 host 完全一致的 Domain。旧版允许任意父域（.neuq.edu.cn 会同时发给
             * ids 与 jwxt），本项目没有跨主机的业务需求：CAS 与 EAMS 各自的会话 Cookie 都按
             * 当前 host 下发，收紧到 host 级别可以避免一处泄漏波及另一处。
             */
            if (domainAttr != host || host !in allowedHosts) return
            domain = domainAttr
            hostOnly = false
        } else {
            domain = host
            hostOnly = true
        }

        val requestPath = url.encodedPath.ifEmpty { "/" }
        val path = pathAttr ?: defaultPath(requestPath)

        if (maxAgePresent) {
            expiresAt = if (maxAge <= 0L) 0L else addSeconds(now, maxAge)
        }

        val deleting = value.isEmpty() ||
            value.equals("null", ignoreCase = true) ||
            expiresAt?.let { it <= now } == true
        if (deleting) {
            removeMatching(name, domain, path)
            return
        }

        removeMatching(name, domain, path)
        cookies += StoredCookie(
            name = name,
            value = value,
            domain = domain,
            path = path,
            expiresAt = expiresAt,
            secure = secure,
            httpOnly = httpOnly,
            hostOnly = hostOnly,
            createdAt = now,
        )
    }

    private fun pruneLocked(now: Long) {
        val it = cookies.iterator()
        while (it.hasNext()) {
            val cookie = it.next()
            if (cookie.name.isEmpty() || cookie.expiresAt != null && cookie.expiresAt <= now) {
                it.remove()
            }
        }
    }

    private fun removeMatching(name: String, domain: String, path: String) {
        cookies.removeAll { it.name == name && it.domain == domain && it.path == path }
    }

    private fun persistLocked() {
        val array = JSONArray()
        cookies.forEach { cookie ->
            val obj = JSONObject()
                .put("n", cookie.name)
                .put("v", cookie.value)
                .put("d", cookie.domain)
                .put("p", cookie.path)
                .put("s", cookie.secure)
                .put("h", cookie.httpOnly)
                .put("o", cookie.hostOnly)
                .put("c", cookie.createdAt)
            cookie.expiresAt?.let { obj.put("e", it) }
            array.put(obj)
        }
        storage.write(JSONObject().put("version", 1).put("cookies", array).toString())
    }

    private fun load() {
        val raw = storage.read()?.takeIf { it.isNotEmpty() } ?: return
        try {
            val root = JSONObject(raw)
            val array = root.optJSONArray("cookies") ?: JSONArray()
            synchronized(lock) {
                cookies.clear()
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val name = obj.optString("n", "")
                    val domain = obj.optString("d", "").lowercase(Locale.US)
                    if (name.isEmpty() || domain.isEmpty()) continue
                    /* 只恢复本白名单内的 host；落盘数据被改成父域也进不来。 */
                    if (domain !in allowedHosts) continue
                    cookies += StoredCookie(
                        name = name,
                        value = obj.optString("v", ""),
                        domain = domain.lowercase(Locale.US),
                        path = obj.optString("p", "/"),
                        expiresAt = if (obj.has("e")) obj.optLong("e") else null,
                        secure = obj.optBoolean("s", false),
                        httpOnly = obj.optBoolean("h", false),
                        hostOnly = obj.optBoolean("o", true),
                        createdAt = obj.optLong("c", 0L),
                    )
                }
                pruneLocked(clock())
            }
        } catch (ignored: Exception) {
            /* 存储损坏就当没有 Cookie：宁可重新登录，也不带着半份状态发请求。 */
            synchronized(lock) {
                cookies.clear()
                storage.clear()
            }
        }
    }

    private fun domainMatches(cookie: StoredCookie, host: String): Boolean =
        if (cookie.hostOnly) host == cookie.domain else hostMatchesDomain(host, cookie.domain)

    private fun hostMatchesDomain(host: String, domain: String): Boolean =
        host == domain || host.endsWith(".$domain")

    private fun pathMatches(cookiePath: String, requestPath: String): Boolean {
        if (requestPath == cookiePath) return true
        if (!requestPath.startsWith(cookiePath)) return false
        return cookiePath.endsWith("/") || requestPath[cookiePath.length] == '/'
    }

    private fun defaultPath(requestPath: String): String {
        val slash = requestPath.lastIndexOf('/')
        return if (slash <= 0) "/" else requestPath.substring(0, slash)
    }

    private fun addSeconds(now: Long, seconds: Long): Long {
        val millis = if (seconds > (Long.MAX_VALUE - now) / 1000L) Long.MAX_VALUE else seconds * 1000L
        return if (millis > Long.MAX_VALUE - now) Long.MAX_VALUE else now + millis
    }

    private fun parseHttpDate(value: String): Long? {
        if (value.isEmpty()) return null
        for (pattern in DATE_PATTERNS) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US)
                format.timeZone = TimeZone.getTimeZone("GMT")
                val date: Date = format.parse(value) ?: continue
                return date.time
            } catch (ignored: Exception) {
                /* 试下一种格式 */
            }
        }
        return null
    }

    private companion object {
        val DATE_PATTERNS = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd-MMM-yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
        )
    }
}

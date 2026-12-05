package com.neuq.tt.core.network

import com.google.common.truth.Truth.assertThat
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test

/** 内存存储：模拟重启时从同一份落盘数据恢复。 */
private class MemoryStorage(initial: String? = null) : CookieStorage {
    var value: String? = initial
        private set

    override fun read(): String? = value
    override fun write(value: String) {
        this.value = value
    }

    override fun clear() {
        value = null
    }
}

/** 写入永远失败：验证存储异常不会被静默吞掉。 */
private class FailingStorage : CookieStorage {
    override fun read(): String? = null
    override fun write(value: String) {
        throw CookieStorageException("write failed")
    }

    override fun clear() {
        /* no-op */
    }
}

/** 可切换失败的内存存储：用于验证「写失败回滚到写前状态」。 */
private class FlakyStorage : CookieStorage {
    var failing = false
    var value: String? = null
        private set

    override fun read(): String? = value

    override fun write(value: String) {
        if (failing) throw CookieStorageException("write failed")
        this.value = value
    }

    override fun clear() {
        value = null
    }
}

class PersistentCookieJarTest {

    private var now = 1_700_000_000_000L
    private val storage = MemoryStorage()
    private val jar = PersistentCookieJar(storage, clock = { now })

    private val jwxt = "http://jwxt.neuq.edu.cn/eams/courseTableForStd.action".toHttpUrl()
    private val jwxtHome = "http://jwxt.neuq.edu.cn/eams/homeExt.action".toHttpUrl()
    private val ids = "http://ids.neuq.edu.cn/authserver/login".toHttpUrl()
    private val jwxtHttps = "https://jwxt.neuq.edu.cn/eams/homeExt.action".toHttpUrl()

    @Test
    fun `多条 Set-Cookie 都能保存并按路径长度排序回填`() {
        jar.saveFromResponse(
            jwxt,
            listOf(
                "JSESSIONID=abc; Path=/; HttpOnly",
                "route=xyz; Path=/eams",
            ),
        )

        val header = jar.headerFor(jwxtHome)
        assertThat(header).isEqualTo("route=xyz; JSESSIONID=abc")
    }

    @Test
    fun `Domain Cookie 只发给匹配的域`() {
        jar.saveFromResponse(jwxt, listOf("route=xyz; Domain=jwxt.neuq.edu.cn; Path=/"))

        assertThat(jar.headerFor(jwxtHome)).contains("route=xyz")
        assertThat(jar.headerFor(ids)).isNull()
    }

    @Test
    fun `没有 Domain 的 host-only Cookie 不会泄漏到子域`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))
        val subdomain = "http://sub.jwxt.neuq.edu.cn/eams/homeExt.action".toHttpUrl()

        assertThat(jar.headerFor(subdomain)).isNull()
    }

    @Test
    fun `Path 匹配要求目录边界`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/eams"))
        val other = "http://jwxt.neuq.edu.cn/eamsx/home.action".toHttpUrl()

        assertThat(jar.headerFor(jwxtHome)).isNotNull()
        assertThat(jar.headerFor(other)).isNull()
    }

    @Test
    fun `Secure Cookie 不通过 HTTP 发送`() {
        jar.saveFromResponse(jwxtHttps, listOf("token=1; Secure; Path=/"))

        assertThat(jar.headerFor(jwxtHttps)).contains("token=1")
        assertThat(jar.headerFor(jwxtHome)).isNull()
    }

    @Test
    fun `Max-Age 为零必须删除已有 Cookie`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))
        assertThat(jar.headerFor(jwxtHome)).isNotNull()

        jar.saveFromResponse(jwxt, listOf("sid=; Path=/; Max-Age=0"))

        assertThat(jar.headerFor(jwxtHome)).isNull()
    }

    @Test
    fun `Max-Age 为负数也必须删除`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/; Max-Age=-5"))

        assertThat(jar.headerFor(jwxtHome)).isNull()
    }

    @Test
    fun `Max-Age 优先于已过期的 Expires`() {
        jar.saveFromResponse(
            jwxt,
            listOf("sid=1; Path=/; Expires=Wed, 21 Oct 2015 07:28:00 GMT; Max-Age=3600"),
        )

        assertThat(jar.headerFor(jwxtHome)).contains("sid=1")
    }

    @Test
    fun `Max-Age 为零时即使 Expires 在未来也删除`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))
        jar.saveFromResponse(
            jwxt,
            listOf("sid=1; Path=/; Expires=Fri, 01 Jan 2100 00:00:00 GMT; Max-Age=0"),
        )

        assertThat(jar.headerFor(jwxtHome)).isNull()
    }

    @Test
    fun `同名同域同路径的新值覆盖旧值`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))
        jar.saveFromResponse(jwxt, listOf("sid=2; Path=/"))

        assertThat(jar.headerFor(jwxtHome)).isEqualTo("sid=2")
    }

    @Test
    fun `重启后能从落盘数据恢复`() {
        jar.saveFromResponse(jwxt, listOf("sid=persisted; Path=/; HttpOnly"))
        val restored = PersistentCookieJar(storage, clock = { now })

        assertThat(restored.headerFor(jwxtHome)).isEqualTo("sid=persisted")
        assertThat(restored.snapshot().single().httpOnly).isTrue()
    }

    @Test
    fun `过期 Cookie 在回填前被清理`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/; Max-Age=60"))
        now += 61_000

        assertThat(jar.headerFor(jwxtHome)).isNull()
    }

    @Test
    fun `无值 Cookie 视为删除`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))
        jar.saveFromResponse(jwxt, listOf("sid=; Path=/"))

        assertThat(jar.headerFor(jwxtHome)).isNull()
    }

    @Test
    fun `父域 Domain Cookie 一律丢弃`() {
        jar.saveFromResponse(jwxt, listOf("shared=1; Domain=neuq.edu.cn; Path=/"))

        assertThat(jar.snapshot()).isEmpty()
        assertThat(jar.headerFor(jwxtHome)).isNull()
        assertThat(jar.headerFor(ids)).isNull()
    }

    @Test
    fun `Cookie 不会从一个教务主机泄漏到另一个`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))

        assertThat(jar.headerFor(jwxtHome)).contains("sid=1")
        assertThat(jar.headerFor(ids)).isNull()
    }

    @Test
    fun `写入失败后内存回滚到修改前`() {
        val storage = FlakyStorage()
        val jar = PersistentCookieJar(storage, clock = { now })
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))
        assertThat(jar.headerFor(jwxtHome)).isEqualTo("sid=1")

        storage.failing = true
        try {
            jar.saveFromResponse(jwxt, listOf("new=2; Path=/"))
            throw AssertionError("应当抛出 CookieStorageException")
        } catch (expected: CookieStorageException) {
            /* 预期 */
        }

        assertThat(jar.snapshot().map { it.name }).containsExactly("sid")
        assertThat(jar.headerFor(jwxtHome)).isEqualTo("sid=1")
        assertThat(jar.headerFor(jwxtHome)).doesNotContain("new=2")
        assertThat(storage.value).contains("sid")
    }

    @Test
    fun `删除 Cookie 时持久化失败原 Cookie 仍保持原状态`() {
        val storage = FlakyStorage()
        val jar = PersistentCookieJar(storage, clock = { now })
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))

        storage.failing = true
        try {
            jar.saveFromResponse(jwxt, listOf("sid=; Path=/; Max-Age=0"))
            throw AssertionError("应当抛出 CookieStorageException")
        } catch (expected: CookieStorageException) {
            /* 预期 */
        }

        assertThat(jar.snapshot().single().name).isEqualTo("sid")
        assertThat(jar.headerFor(jwxtHome)).isEqualTo("sid=1")
    }

    @Test
    fun `写入失败时抛出存储异常而不是静默忽略`() {
        val failing = PersistentCookieJar(FailingStorage(), clock = { now })

        try {
            failing.saveFromResponse(jwxt, listOf("sid=1; Path=/"))
            throw AssertionError("应当抛出 CookieStorageException")
        } catch (expected: CookieStorageException) {
            assertThat(expected.message.orEmpty()).doesNotContain("sid")
        }
    }

    @Test
    fun `不会读取旧版 CookieJar 的 JSON 数组格式`() {
        val legacy = """
            [{"name":"sid","value":"old","domain":"jwxt.neuq.edu.cn","path":"/",
              "expires":9223372036854775807,"secure":false,"httpOnly":true}]
        """.trimIndent()
        val legacyStorage = MemoryStorage(legacy)
        val restored = PersistentCookieJar(legacyStorage, clock = { now })

        assertThat(restored.snapshot()).isEmpty()
        assertThat(restored.headerFor(jwxtHome)).isNull()
        assertThat(legacyStorage.value).isNull()
    }

    @Test
    fun `落盘恢复时父域 Cookie 被过滤`() {
        val poisoned = """
            {"version":1,"cookies":[
              {"n":"shared","v":"1","d":"neuq.edu.cn","p":"/","o":false,"c":0},
              {"n":"sid","v":"2","d":"jwxt.neuq.edu.cn","p":"/","o":true,"c":0}
            ]}
        """.trimIndent()
        val restored = PersistentCookieJar(MemoryStorage(poisoned), clock = { now })

        assertThat(restored.snapshot().map { it.name }).containsExactly("sid")
    }

    @Test
    fun `新存储使用 jar_v2 键`() {
        assertThat(SecureStoreCookieStorage.KEY).isEqualTo("jar_v2")
    }

    @Test
    fun `clear 同时清内存与存储`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))
        jar.clear()

        assertThat(jar.headerFor(jwxtHome)).isNull()
        assertThat(storage.value).isNull()
    }
}

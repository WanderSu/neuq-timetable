package com.neuq.tt.core.network

import okhttp3.HttpUrl
import java.util.Locale

/** 一个完整的网络 origin：scheme + host + port，三者都要精确匹配。 */
data class Origin(val scheme: String, val host: String, val port: Int) {

    companion object {
        fun of(url: HttpUrl): Origin =
            Origin(url.scheme.lowercase(Locale.US), url.host.lowercase(Locale.US), url.port)
    }
}

/**
 * 手动重定向策略。
 *
 * - 生产只允许两个精确 origin：`http://ids.neuq.edu.cn:80` 与 `http://jwxt.neuq.edu.cn:80`
 *   （当前 CAS 与教务接口都是 HTTP + 80）。非默认端口、HTTPS 都不在名单内，一律拒绝。
 * - 不做 `.neuq.edu.cn` 之类的后缀放行：host 不在名单按跨域处理，scheme/port 不符按 origin 不符处理。
 * - 显式拒绝 HTTPS → HTTP 降级；未来若教务迁到 HTTPS，用 [Origin] 显式加入名单即可，不提前放宽。
 * - 301/302/303 降级为 GET 并丢弃请求体；307/308 保留方法与请求体。
 * - 最多跟随 [maxHops] 跳，超过即失败，避免循环重定向把请求拖死。
 *
 * [allowedOrigins] 可注入：生产用 [PRODUCTION_ORIGINS]，测试用 MockWebServer 的动态端口。
 */
class RedirectPolicy(
    val allowedOrigins: Set<Origin> = PRODUCTION_ORIGINS,
    val maxHops: Int = MAX_HOPS,
    val allowHttpsToHttpDowngrade: Boolean = false,
) {

    private val allowedHosts: Set<String> = allowedOrigins.map { it.host }.toSet()

    /** 校验一个独立请求的目标（没有来源，不做降级判断）。 */
    fun requireAllowed(url: HttpUrl) = requireAllowed(null, url)

    /**
     * 校验跳转目标：host 必须在名单内，scheme+port 必须精确命中某个 origin；
     * [from] 非空时还要拒绝 HTTPS → HTTP。
     */
    fun requireAllowed(from: HttpUrl?, to: HttpUrl) {
        val host = to.host.lowercase(Locale.US)
        if (host !in allowedHosts) throw NetworkException.CrossHostRedirect()
        if (Origin.of(to) !in allowedOrigins) {
            throw NetworkException.DisallowedOrigin(to.scheme.lowercase(Locale.US), to.port)
        }
        if (!allowHttpsToHttpDowngrade && from != null && from.isHttps && !to.isHttps) {
            throw NetworkException.DowngradeRedirect()
        }
    }

    /** 3xx 时下一跳使用的方法；非 3xx 不会被调用。 */
    fun nextMethod(status: Int, currentMethod: String): String =
        if (status in 301..303) "GET" else currentMethod

    fun dropsBody(status: Int): Boolean = status in 301..303

    companion object {
        const val MAX_HOPS = 9

        /** 精确 origin，两个之外一律不放行；HTTP 默认端口即 80。 */
        val PRODUCTION_ORIGINS: Set<Origin> = setOf(
            Origin("http", "ids.neuq.edu.cn", 80),
            Origin("http", "jwxt.neuq.edu.cn", 80),
        )

        /** 测试或未来扩展用：显式给出 origin，绝不按后缀推断。 */
        fun allowing(vararg origins: Origin): RedirectPolicy = RedirectPolicy(origins.toSet())

        /** MockWebServer 用：只放行这台假服务器的 http origin。 */
        fun forServer(url: HttpUrl): RedirectPolicy = RedirectPolicy(setOf(Origin.of(url)))
    }
}

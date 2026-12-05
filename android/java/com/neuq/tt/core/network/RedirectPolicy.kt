package com.neuq.tt.core.network

import okhttp3.HttpUrl
import java.util.Locale

/**
 * 手动重定向策略。
 *
 * - 只允许精确的教务域名，不做 `.neuq.edu.cn` 之类的后缀放行：跳转目标一旦落到别的域，
 *   立刻拒绝，不把 Cookie 或认证信息发出去。
 * - 301/302/303 降级为 GET 并丢弃请求体；307/308 保留方法与请求体。
 * - 最多跟随 [maxHops] 跳，超过即失败，避免循环重定向把请求拖死。
 *
 * [allowedHosts] 可注入：生产用 [NEUQ_HOSTS]，测试用 MockWebServer 的地址。
 */
class RedirectPolicy(
    allowedHosts: Set<String> = NEUQ_HOSTS,
    val maxHops: Int = MAX_HOPS,
) {

    private val hosts: Set<String> = allowedHosts.map { it.lowercase(Locale.US) }.toSet()

    fun requireAllowed(url: HttpUrl) {
        val host = url.host.lowercase(Locale.US)
        if (host !in hosts) throw NetworkException.CrossHostRedirect()
    }

    /** 3xx 时下一跳使用的方法；非 3xx 不会被调用。 */
    fun nextMethod(status: Int, currentMethod: String): String =
        if (status in 301..303) "GET" else currentMethod

    fun dropsBody(status: Int): Boolean = status in 301..303

    companion object {
        const val MAX_HOPS = 9

        /** 精确匹配，两个域之外一律不放行。 */
        val NEUQ_HOSTS: Set<String> = setOf("ids.neuq.edu.cn", "jwxt.neuq.edu.cn")
    }
}

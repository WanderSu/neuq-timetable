package com.neuq.tt.core.network

import com.google.common.truth.Truth.assertThat
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test

class RedirectPolicyTest {

    private val policy = RedirectPolicy()

    @Test
    fun `生产环境允许的 origin 可放行`() {
        policy.requireAllowed("http://ids.neuq.edu.cn/authserver/login".toHttpUrl())
        policy.requireAllowed("http://jwxt.neuq.edu.cn/eams/".toHttpUrl())
        /* 显式写出默认端口也等价 */
        policy.requireAllowed("http://jwxt.neuq.edu.cn:80/eams/".toHttpUrl())
    }

    @Test
    fun `非默认端口一律拒绝`() {
        for (url in listOf(
            "http://jwxt.neuq.edu.cn:8080/eams/",
            "http://ids.neuq.edu.cn:81/authserver/login",
            "http://jwxt.neuq.edu.cn:443/eams/",
        )) {
            try {
                policy.requireAllowed(url.toHttpUrl())
                throw AssertionError("应当拒绝非默认端口 $url")
            } catch (expected: NetworkException.DisallowedOrigin) {
                assertThat(expected.port).isEqualTo(url.toHttpUrl().port)
            }
        }
    }

    @Test
    fun `未授权 scheme 一律拒绝`() {
        for (url in listOf(
            "https://ids.neuq.edu.cn/authserver/login",
            "https://jwxt.neuq.edu.cn/eams/",
        )) {
            try {
                policy.requireAllowed(url.toHttpUrl())
                throw AssertionError("应当拒绝未授权 scheme $url")
            } catch (expected: NetworkException.DisallowedOrigin) {
                assertThat(expected.scheme).isEqualTo("https")
            }
        }
    }

    @Test
    fun `HTTPS 降级到 HTTP 被拒绝`() {
        val from = "https://jwxt.neuq.edu.cn/eams/".toHttpUrl()
        val to = "http://jwxt.neuq.edu.cn/eams/home".toHttpUrl()

        try {
            policy.requireAllowed(from, to)
            throw AssertionError("应当拒绝 HTTPS → HTTP")
        } catch (expected: NetworkException.DowngradeRedirect) {
            /* 预期 */
        }
    }

    @Test
    fun `跨主机跳转按跨域拒绝`() {
        for (url in listOf(
            "http://jwxt.neuq.edu.cn.evil.com/eams/",
            "http://sub.jwxt.neuq.edu.cn/eams/",
            "http://neuq.edu.cn/",
            "http://jwxt.edu.cn/",
            "http://ids.neuq.edu.cn:80@evil.com/",
        )) {
            try {
                policy.requireAllowed("http://jwxt.neuq.edu.cn/eams/".toHttpUrl(), url.toHttpUrl())
                throw AssertionError("应当拒绝 $url")
            } catch (expected: NetworkException.CrossHostRedirect) {
                /* 预期 */
            }
        }
    }

    @Test
    fun `测试专用 origin 只能显式注入且不影响生产名单`() {
        val testPolicy = RedirectPolicy.allowing(Origin("http", "localhost", 8081))
        testPolicy.requireAllowed("http://localhost:8081/eams/".toHttpUrl())

        try {
            testPolicy.requireAllowed("http://jwxt.neuq.edu.cn/eams/".toHttpUrl())
            throw AssertionError("测试策略不应顺带放行生产域名")
        } catch (expected: NetworkException.CrossHostRedirect) {
            /* 预期 */
        }

        assertThat(RedirectPolicy.PRODUCTION_ORIGINS.map { it.host }.toSet())
            .containsExactly("ids.neuq.edu.cn", "jwxt.neuq.edu.cn")
    }

    @Test
    fun `301 302 303 降级为 GET`() {
        for (status in listOf(301, 302, 303)) {
            assertThat(policy.nextMethod(status, "POST")).isEqualTo("GET")
            assertThat(policy.dropsBody(status)).isTrue()
        }
    }

    @Test
    fun `307 308 保留原方法与请求体`() {
        for (status in listOf(307, 308)) {
            assertThat(policy.nextMethod(status, "POST")).isEqualTo("POST")
            assertThat(policy.dropsBody(status)).isFalse()
        }
    }

    @Test
    fun `默认最多 9 跳`() {
        assertThat(policy.maxHops).isEqualTo(9)
        assertThat(RedirectPolicy.MAX_HOPS).isEqualTo(9)
    }
}

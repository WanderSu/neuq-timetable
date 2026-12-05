package com.neuq.tt.core.network

import com.google.common.truth.Truth.assertThat
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test

class RedirectPolicyTest {

    private val policy = RedirectPolicy()

    @Test
    fun `只放行两个精确教务域名`() {
        policy.requireAllowed("http://ids.neuq.edu.cn/authserver/login".toHttpUrl())
        policy.requireAllowed("http://jwxt.neuq.edu.cn/eams/".toHttpUrl())

        for (url in listOf(
            "http://jwxt.neuq.edu.cn.evil.com/eams/",
            "http://sub.jwxt.neuq.edu.cn/eams/",
            "http://neuq.edu.cn/",
            "http://jwxt.edu.cn/",
        )) {
            try {
                policy.requireAllowed(url.toHttpUrl())
                throw AssertionError("应当拒绝 $url")
            } catch (expected: NetworkException.CrossHostRedirect) {
                /* 预期 */
            }
        }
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

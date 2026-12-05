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

class PersistentCookieJarTest {

    private var now = 1_700_000_000_000L
    private val storage = MemoryStorage()
    private val jar = PersistentCookieJar(storage) { now }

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
        val restored = PersistentCookieJar(storage) { now }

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
    fun `clear 同时清内存与存储`() {
        jar.saveFromResponse(jwxt, listOf("sid=1; Path=/"))
        jar.clear()

        assertThat(jar.headerFor(jwxtHome)).isNull()
        assertThat(storage.value).isNull()
    }
}

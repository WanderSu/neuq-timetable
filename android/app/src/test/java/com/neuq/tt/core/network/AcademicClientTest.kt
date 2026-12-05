package com.neuq.tt.core.network

import com.google.common.truth.Truth.assertThat
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

private class MemStorage : CookieStorage {
    private var value: String? = null
    override fun read(): String? = value
    override fun write(value: String) {
        this.value = value
    }

    override fun clear() {
        value = null
    }
}

/** 写入永远失败的存储。 */
private class AlwaysFailStorage : CookieStorage {
    override fun read(): String? = null
    override fun write(value: String) {
        throw CookieStorageException("write failed")
    }

    override fun clear() {
        /* no-op */
    }
}

/** 能记录是否被关闭的响应体。 */
private class TrackingSource(private val delegate: Source, private val failOnRead: Boolean) : Source {
    var closed = false
        private set

    override fun read(sink: Buffer, byteCount: Long): Long {
        if (failOnRead) throw IOException("broken stream")
        return delegate.read(sink, byteCount)
    }

    override fun timeout(): Timeout = delegate.timeout()

    override fun close() {
        closed = true
        delegate.close()
    }
}

private class TrackingBody(text: String, failOnRead: Boolean = false) : ResponseBody() {
    private val source = TrackingSource(Buffer().writeUtf8(text), failOnRead)
    private val length = text.length.toLong()

    val closed: Boolean get() = source.closed

    override fun contentType() = "text/plain".toMediaTypeOrNull()

    override fun contentLength(): Long = length

    override fun source(): BufferedSource = source.buffer()
}

private class FakeCall(private val req: Request, private val resp: Response) : Call {
    override fun request(): Request = req
    override fun execute(): Response = resp
    override fun enqueue(responseCallback: Callback) = throw UnsupportedOperationException()
    override fun cancel() {}
    override fun isExecuted(): Boolean = false
    override fun isCanceled(): Boolean = false
    override fun timeout(): Timeout = Timeout.NONE
    override fun clone(): Call = FakeCall(req, resp)
}

class AcademicClientTest {

    private lateinit var server: MockWebServer
    private lateinit var jar: PersistentCookieJar
    private lateinit var client: AcademicClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        jar = PersistentCookieJar(MemStorage(), allowedHosts = setOf(server.url("/").host))
        client = newClient(base = server.url("/"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun newClient(
        base: HttpUrl,
        callFactory: OkHttpClient = OkHttpClient.Builder().followRedirects(false).build(),
    ) = AcademicClient(
        cookies = jar,
        policy = RedirectPolicy.forServer(base),
        callFactory = callFactory,
    )

    @Test
    fun `301 把 POST 降为 GET 并丢弃请求体`() = assertDowngrade(301)

    @Test
    fun `302 把 POST 降为 GET 并丢弃请求体`() = assertDowngrade(302)

    @Test
    fun `303 把 POST 降为 GET 并丢弃请求体`() = assertDowngrade(303)

    private fun assertDowngrade(status: Int) {
        server.enqueue(MockResponse().setResponseCode(status).setHeader("Location", "/next"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        val response = client.postForm(server.url("/login").toString(), mapOf("username" to "s1"))

        assertThat(response.status).isEqualTo(200)
        server.takeRequest()
        val redirected = server.takeRequest()
        assertThat(redirected.method).isEqualTo("GET")
        assertThat(redirected.body.readUtf8()).isEmpty()
    }

    @Test
    fun `307 保留 POST 与请求体`() = assertKeep(307)

    @Test
    fun `308 保留 POST 与请求体`() = assertKeep(308)

    private fun assertKeep(status: Int) {
        server.enqueue(MockResponse().setResponseCode(status).setHeader("Location", "/next"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        client.postForm(server.url("/login").toString(), mapOf("username" to "s1"))

        server.takeRequest()
        val redirected = server.takeRequest()
        assertThat(redirected.method).isEqualTo("POST")
        assertThat(redirected.body.readUtf8()).isEqualTo("username=s1")
    }

    @Test
    fun `根相对 Location 解析到同域根路径`() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/eams/home"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("home"))

        val response = client.get(server.url("/eams/start").toString())

        assertThat(response.status).isEqualTo(200)
        assertThat(server.takeRequest().path).isEqualTo("/eams/start")
        assertThat(server.takeRequest().path).isEqualTo("/eams/home")
    }

    @Test
    fun `路径相对 Location 按当前路径解析`() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "next/step"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        client.get(server.url("/eams/a/b").toString())

        server.takeRequest()
        assertThat(server.takeRequest().path).isEqualTo("/eams/a/next/step")
    }

    @Test
    fun `超过 9 跳直接失败`() {
        repeat(10) {
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/loop"))
        }

        try {
            client.get(server.url("/loop").toString())
            throw AssertionError("应当因重定向过多失败")
        } catch (expected: NetworkException.TooManyRedirects) {
            assertThat(expected.limit).isEqualTo(9)
        }
        assertThat(server.requestCount).isEqualTo(10)
    }

    @Test
    fun `3xx 没有 Location 时报错`() {
        server.enqueue(MockResponse().setResponseCode(302))

        try {
            client.get(server.url("/eams/").toString())
            throw AssertionError("应当因缺少 Location 失败")
        } catch (expected: NetworkException.MissingLocation) {
            assertThat(expected.status).isEqualTo(302)
        }
    }

    @Test
    fun `多条 Set-Cookie 在跳转前保存并在下一跳带上`() {
        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", "/eams/home")
                .addHeader("Set-Cookie", "JSESSIONID=abc; Path=/; HttpOnly")
                .addHeader("Set-Cookie", "route=xyz; Path=/eams"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        client.get(server.url("/eams/login").toString())

        server.takeRequest()
        val second = server.takeRequest()
        assertThat(second.getHeader("Cookie")).contains("JSESSIONID=abc")
        assertThat(second.getHeader("Cookie")).contains("route=xyz")
    }

    @Test
    fun `跨域跳转被拒绝且不会请求目标域`() {
        val baseHost = server.url("/").host
        val foreignHost = if (baseHost == "localhost") "127.0.0.1" else "localhost"
        val other = MockWebServer()
        other.start(InetAddress.getByName(foreignHost), 0)
        try {
            val foreign = "http://$foreignHost:${other.port}/steal"
            server.enqueue(
                MockResponse().setResponseCode(302).setHeader("Location", foreign),
            )

            try {
                client.get(server.url("/eams/").toString())
                throw AssertionError("应当拒绝跨域跳转")
            } catch (expected: NetworkException.CrossHostRedirect) {
                /* 预期 */
            }
            assertThat(other.requestCount).isEqualTo(0)
        } finally {
            other.shutdown()
        }
    }

    @Test
    fun `跳转到非默认端口被拒绝且不会发出请求`() {
        val otherPort = server.port + 1000
        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", "http://${server.url("/").host}:$otherPort/steal"),
        )

        try {
            client.get(server.url("/eams/").toString())
            throw AssertionError("应当拒绝非默认端口跳转")
        } catch (expected: NetworkException.DisallowedOrigin) {
            assertThat(expected.port).isEqualTo(otherPort)
        }
        assertThat(server.requestCount).isEqualTo(1)
    }

    private fun fakeResponse(
        url: HttpUrl,
        code: Int,
        body: TrackingBody,
        location: String? = null,
        setCookie: String? = null,
    ): Response = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code == 200) "OK" else "Redirect")
        .apply {
            location?.let { header("Location", it) }
            setCookie?.let { header("Set-Cookie", it) }
        }
        .body(body)
        .build()

    @Test
    fun `Cookie 保存失败时关闭响应并交出存储异常`() {
        val url = "http://localhost:80/eams/".toHttpUrl()
        val body = TrackingBody("ok")
        val response = fakeResponse(url, 200, body, setCookie = "sid=1; Path=/")
        val failing = AcademicClient(
            cookies = PersistentCookieJar(AlwaysFailStorage(), allowedHosts = setOf("localhost")),
            policy = RedirectPolicy.forServer(url),
            callFactory = Call.Factory { req -> FakeCall(req, response) },
        )

        try {
            failing.get(url.toString())
            throw AssertionError("应当抛出 CookieStorageException")
        } catch (expected: CookieStorageException) {
            /* 预期 */
        }
        assertThat(body.closed).isTrue()
    }

    @Test
    fun `重定向响应在 Cookie 保存失败时也会关闭`() {
        val url = "http://localhost:80/eams/".toHttpUrl()
        val body = TrackingBody("")
        val response = fakeResponse(url, 302, body, location = "/next", setCookie = "sid=1; Path=/")
        val failing = AcademicClient(
            cookies = PersistentCookieJar(AlwaysFailStorage(), allowedHosts = setOf("localhost")),
            policy = RedirectPolicy.forServer(url),
            callFactory = Call.Factory { req -> FakeCall(req, response) },
        )

        try {
            failing.get(url.toString())
            throw AssertionError("应当抛出 CookieStorageException")
        } catch (expected: CookieStorageException) {
            /* 预期 */
        }
        assertThat(body.closed).isTrue()
    }

    @Test
    fun `读取正文失败时也会关闭响应`() {
        val url = "http://localhost:80/eams/".toHttpUrl()
        val body = TrackingBody("broken", failOnRead = true)
        val response = fakeResponse(url, 200, body)
        val failing = AcademicClient(
            cookies = PersistentCookieJar(MemStorage(), allowedHosts = setOf("localhost")),
            policy = RedirectPolicy.forServer(url),
            callFactory = Call.Factory { req -> FakeCall(req, response) },
        )

        try {
            failing.get(url.toString())
            throw AssertionError("应当抛出 ReadFailed")
        } catch (expected: NetworkException.ReadFailed) {
            /* 预期 */
        }
        assertThat(body.closed).isTrue()
    }

    @Test
    fun `Cookie 写入失败时终止请求且不跟随重定向`() {
        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", "/next")
                .addHeader("Set-Cookie", "sid=1; Path=/"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val host = server.url("/").host
        val failingJar = PersistentCookieJar(AlwaysFailStorage(), allowedHosts = setOf(host))
        val failingClient = AcademicClient(
            cookies = failingJar,
            policy = RedirectPolicy.forServer(server.url("/")),
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
        )

        try {
            failingClient.get(server.url("/eams/").toString())
            throw AssertionError("应当抛出 CookieStorageException")
        } catch (expected: CookieStorageException) {
            /* 预期 */
        }
        assertThat(server.requestCount).isEqualTo(1)
        assertThat(failingJar.snapshot()).isEmpty()
    }

    @Test
    fun `读取超时映射为 Timeout`() {
        val shortClient = OkHttpClient.Builder()
            .followRedirects(false)
            .readTimeout(300, TimeUnit.MILLISECONDS)
            .callTimeout(2, TimeUnit.SECONDS)
            .build()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("late").setBodyDelay(800, TimeUnit.MILLISECONDS),
        )

        try {
            newClient(server.url("/"), shortClient).get(server.url("/eams/").toString())
            throw AssertionError("应当超时")
        } catch (expected: NetworkException.Timeout) {
            /* 预期 */
        }
    }

    @Test
    fun `正文始终按 UTF-8 解码并忽略响应头里的 charset`() {
        val body = "课表：高等数学（一）"
        /* 声明成 GBK 也必须仍按 UTF-8 读：旧版 Bridge.readAll() 就是这样，行为不能漂移。 */
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html; charset=GBK")
                .setBody(body),
        )

        val response = client.get(server.url("/eams/").toString())

        assertThat(response.body).isEqualTo(body)
    }

    @Test
    fun `固定请求头与旧版一致`() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        client.get(server.url("/eams/").toString())
        val request = server.takeRequest()

        assertThat(request.getHeader("User-Agent"))
            .isEqualTo("Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
        assertThat(request.getHeader("Accept-Encoding")).isEqualTo("identity")
        assertThat(request.getHeader("Accept-Language")).isEqualTo("zh-CN,zh;q=0.9")
    }

    @Test
    fun `POST 使用 form-urlencoded`() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        client.postForm(server.url("/login").toString(), mapOf("username" to "s1", "password" to "p"))

        val request = server.takeRequest()
        assertThat(request.method).isEqualTo("POST")
        assertThat(request.getHeader("Content-Type")).contains("application/x-www-form-urlencoded")
        assertThat(request.body.readUtf8()).isEqualTo("username=s1&password=p")
    }
}

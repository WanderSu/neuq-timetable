package com.neuq.tt.core.network

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.model.LoginFailureKind
import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.model.SessionState
import com.neuq.tt.domain.model.SessionUnavailableReason
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.URLDecoder

private class AuthMemStorage : CookieStorage {
    private var value: String? = null
    override fun read(): String? = value
    override fun write(value: String) {
        this.value = value
    }

    override fun clear() {
        value = null
    }
}

private class AuthFailStorage : CookieStorage {
    override fun read(): String? = null
    override fun write(value: String) {
        throw CookieStorageException("write failed")
    }

    override fun clear() {
        /* no-op */
    }
}

class AuthManagerTest {

    private lateinit var server: MockWebServer
    private lateinit var jar: PersistentCookieJar
    private lateinit var client: AcademicClient
    private lateinit var auth: AuthManager
    private lateinit var clientLogs: MutableList<String>
    private lateinit var authLogs: MutableList<String>

    private val account = "20239999"
    private val password = "TestPass!234"
    private val salt = "0123456789abcdef"
    private val crypto = CasCrypto(CasCrypto.fixedPrefix("P".repeat(CasCrypto.PREFIX_LENGTH)))

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        jar = PersistentCookieJar(AuthMemStorage(), allowedHosts = setOf(server.url("/").host))
        clientLogs = mutableListOf()
        authLogs = mutableListOf()
        client = AcademicClient(
            cookies = jar,
            policy = RedirectPolicy.forServer(server.url("/")),
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
            logger = { clientLogs += it },
        )
        auth = newAuth(client)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun newAuth(
        academicClient: AcademicClient,
        loginUrl: String = casUrl(),
    ) = AuthManager(
        client = academicClient,
        crypto = crypto,
        casLoginUrl = loginUrl,
        eamsRoot = server.url("/eams/").toString(),
        logger = { authLogs += it },
    )

    private fun casUrl(): String = server.url("/authserver/login?service=%2Feams%2F").toString()

    private fun page(
        saltLine: String = """var pwdDefaultEncryptSalt = "$salt";""",
        execution: String = """<input name="execution" value="e1s1">""",
        lt: String = """<input name="lt" value="LT-1">""",
    ) = """<html><body>$saltLine<form>$execution$lt</form></body></html>"""

    private fun enqueueLoginPage(cookie: String? = null) {
        val response = MockResponse().setResponseCode(200).setBody(page())
        cookie?.let { response.addHeader("Set-Cookie", it) }
        server.enqueue(response)
    }

    private fun enqueueRedirect(location: String, cookie: String? = null) {
        val response = MockResponse().setResponseCode(302).setHeader("Location", location)
        cookie?.let { response.addHeader("Set-Cookie", it) }
        server.enqueue(response)
    }

    private fun formOf(request: RecordedRequest): Map<String, String> =
        request.body.readUtf8().split('&').associate { part ->
            val separator = part.indexOf('=')
            val key = if (separator < 0) part else part.substring(0, separator)
            val value = if (separator < 0) "" else part.substring(separator + 1)
            URLDecoder.decode(key, "UTF-8") to URLDecoder.decode(value, "UTF-8")
        }

    @Test
    fun `正常登录成功并跟随重定向到 EAMS`() {
        enqueueLoginPage()
        enqueueRedirect("/eams/")
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>home</html>"))

        val outcome = auth.login(account, password)

        assertThat(outcome).isEqualTo(LoginOutcome.Success)
        assertThat(auth.currentSession()).isEqualTo(SessionState.Valid)
        assertThat(server.requestCount).isEqualTo(3)

        val getPage = server.takeRequest()
        assertThat(getPage.method).isEqualTo("GET")
        val post = server.takeRequest()
        assertThat(post.method).isEqualTo("POST")
        val form = formOf(post)
        assertThat(form["username"]).isEqualTo(account)
        assertThat(form["password"]).isEqualTo(crypto.encrypt(password, salt))
        assertThat(form["password"]).isNotEqualTo(password)
        assertThat(form["lt"]).isEqualTo("LT-1")
        assertThat(form["dllt"]).isEqualTo("userNamePasswordLogin")
        assertThat(form["execution"]).isEqualTo("e1s1")
        assertThat(form["_eventId"]).isEqualTo("submit")
        assertThat(form["rmShown"]).isEqualTo("1")
        assertThat(form["captchaResponse"]).isEmpty()

        val landing = server.takeRequest()
        assertThat(landing.method).isEqualTo("GET")
        assertThat(landing.path).isEqualTo("/eams/")
    }

    @Test
    fun `已有有效会话时直接成功且不提交密码`() {
        enqueueRedirect("/eams/")
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>已有会话 home</html>"))

        val outcome = auth.login(account, password)

        assertThat(outcome).isEqualTo(LoginOutcome.Success)
        assertThat(auth.currentSession()).isEqualTo(SessionState.Valid)
        assertThat(server.requestCount).isEqualTo(2)
        assertThat(server.takeRequest().method).isEqualTo("GET")
        assertThat(server.takeRequest().method).isEqualTo("GET")
    }

    @Test
    fun `同主机非 EAMS 路径不视为已有会话`() {
        enqueueRedirect("/other/")
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>已有会话 home</html>"))

        val outcome = auth.login(account, password)

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.PROTOCOL_CHANGED))
        assertThat(auth.currentSession())
            .isEqualTo(SessionState.Unavailable(SessionUnavailableReason.PROTOCOL_CHANGED))
        assertThat(server.requestCount).isEqualTo(2)
        assertThat(server.takeRequest().method).isEqualTo("GET")
        assertThat(server.takeRequest().method).isEqualTo("GET")
    }

    @Test
    fun `Cookie 在认证跳转中保存并在下一跳携带`() {
        enqueueLoginPage(cookie = "CAS-1=cas-value; Path=/")
        enqueueRedirect("/eams/", cookie = "SESSION-1=session-value; Path=/")
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>home</html>"))

        assertThat(auth.login(account, password)).isEqualTo(LoginOutcome.Success)

        val getPage = server.takeRequest()
        assertThat(getPage.getHeader("Cookie")).isNull()
        val post = server.takeRequest()
        assertThat(post.getHeader("Cookie")).contains("CAS-1=cas-value")
        val landing = server.takeRequest()
        assertThat(landing.getHeader("Cookie")).contains("CAS-1=cas-value")
        assertThat(landing.getHeader("Cookie")).contains("SESSION-1=session-value")
    }

    @Test
    fun `错误凭据不会报告认证成功`() {
        enqueueLoginPage()
        server.enqueue(MockResponse().setResponseCode(200).setBody(page()))

        val outcome = auth.login(account, password)

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.BAD_CREDENTIALS))
        assertThat(auth.currentSession()).isEqualTo(SessionState.Expired)
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test
    fun `验证码要求单独分类`() {
        enqueueLoginPage()
        server.enqueue(MockResponse().setResponseCode(200).setBody(page() + "<div>验证码不正确</div>"))

        val outcome = auth.login(account, password)

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.CAPTCHA_REQUIRED))
        assertThat(auth.currentSession()).isEqualTo(SessionState.Expired)
    }

    @Test
    fun `限流提示单独分类`() {
        enqueueLoginPage()
        server.enqueue(MockResponse().setResponseCode(200).setBody("请不要过快点击"))

        val outcome = auth.login(account, password)

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.RATE_LIMITED))
        assertThat(auth.currentSession())
            .isEqualTo(SessionState.Unavailable(SessionUnavailableReason.RATE_LIMITED))
    }

    @Test
    fun `登录页结构变化时终止流程且不提交表单`() {
        server.enqueue(MockResponse().setResponseCode(200).setBody(page(execution = "")))

        val outcome = auth.login(account, password)

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.PROTOCOL_CHANGED))
        assertThat(auth.currentSession())
            .isEqualTo(SessionState.Unavailable(SessionUnavailableReason.PROTOCOL_CHANGED))
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `会话探测有效`() {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("<html>" + "x".repeat(220) + "</html>"),
        )

        val state = auth.probe()

        assertThat(state).isEqualTo(SessionState.Valid)
        assertThat(auth.currentSession()).isEqualTo(SessionState.Valid)
        assertThat(server.takeRequest().path).isEqualTo("/eams/homeExt.action")
    }

    @Test
    fun `会话探测落到登录页判定过期`() {
        server.enqueue(MockResponse().setResponseCode(200).setBody(page()))

        val state = auth.probe()

        assertThat(state).isEqualTo(SessionState.Expired)
        assertThat(auth.currentSession()).isEqualTo(SessionState.Expired)
    }

    @Test
    fun `会话探测网络异常与过期区分`() {
        val offline = AcademicClient(
            cookies = jar,
            policy = RedirectPolicy.forServer(server.url("/")),
            callFactory = Call.Factory { throw IOException("offline") },
        )
        val offlineAuth = newAuth(offline)

        val state = offlineAuth.probe()

        assertThat(state).isEqualTo(SessionState.Unavailable(SessionUnavailableReason.NETWORK))
    }

    @Test
    fun `登录时 Cookie 写入失败终止流程并交出存储失败`() {
        val failingJar = PersistentCookieJar(
            AuthFailStorage(),
            allowedHosts = setOf(server.url("/").host),
        )
        val failingClient = AcademicClient(
            cookies = failingJar,
            policy = RedirectPolicy.forServer(server.url("/")),
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
        )
        val failingAuth = newAuth(failingClient)
        server.enqueue(
            MockResponse().setResponseCode(200)
                .addHeader("Set-Cookie", "CAS-1=cas-value; Path=/")
                .setBody(page()),
        )

        val outcome = failingAuth.login(account, password)

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.STORAGE))
        assertThat(failingAuth.currentSession())
            .isEqualTo(SessionState.Unavailable(SessionUnavailableReason.STORAGE))
        assertThat(server.requestCount).isEqualTo(1)
        assertThat(failingJar.snapshot()).isEmpty()
    }

    @Test
    fun `日志与失败结果不包含密码、密文或 Cookie`() {
        enqueueLoginPage(cookie = "CAS-1=cas-value; Path=/")
        server.enqueue(MockResponse().setResponseCode(200).setBody(page()))

        val outcome = auth.login(account, password)

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.BAD_CREDENTIALS))
        assertThat(clientLogs + authLogs).isNotEmpty()
        (clientLogs + authLogs).forEach { line ->
            assertThat(line).doesNotContain(password)
            assertThat(line).doesNotContain(crypto.encrypt(password, salt))
            assertThat(line).doesNotContain("cas-value")
        }
    }
}

package com.neuq.tt.core.network

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.model.LoginFailureKind
import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.model.SessionState
import com.neuq.tt.domain.model.SessionUnavailableReason
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test

class CasLoginTest {

    private val eamsRoot = "http://localhost/eams/".toHttpUrl()

    private fun page(
        salt: String = """var pwdDefaultEncryptSalt = "0123456789abcdef";""",
        execution: String = """<input value="e1s1" name="execution">""",
        lt: String = """<input name="lt" value="LT-1">""",
    ): String = """<html><body>$salt<form>$execution$lt</form></body></html>"""

    private fun response(
        status: Int = 200,
        url: String = "http://localhost/authserver/login",
        body: String = "",
    ) = AcademicResponse(status, url, body, emptyMap())

    @Test
    fun `正常登录页提取 salt execution 与 lt`() {
        val parsed = CasLogin.parseLoginPage(page())

        assertThat(parsed.salt).isEqualTo("0123456789abcdef")
        assertThat(parsed.execution).isEqualTo("e1s1")
        assertThat(parsed.lt).isEqualTo("LT-1")
    }

    @Test
    fun `属性顺序、单引号与无引号属性都能解析`() {
        val html = page(
            salt = """<input id='pwdDefaultEncryptSalt' type=hidden value='0123&amp;456789abcdef'>""",
            execution = """<input type=hidden value=e1s1 name=execution>""",
            lt = """<input value = 'LT-2' name='lt' >""",
        )

        val parsed = CasLogin.parseLoginPage(html)

        assertThat(parsed.salt).isEqualTo("0123&456789abcdef")
        assertThat(parsed.execution).isEqualTo("e1s1")
        assertThat(parsed.lt).isEqualTo("LT-2")
    }

    @Test
    fun `HTML 实体只解码一次`() {
        val html = page(
            salt = """<input id="pwdDefaultEncryptSalt" value="A&amp;lt;B">""",
            execution = """<input name="execution" value="A&amp;lt;B">""",
            lt = """<input name="lt" value="A&amp;lt;B">""",
        )

        val parsed = CasLogin.parseLoginPage(html)

        assertThat(parsed.salt).isEqualTo("A&lt;B")
        assertThat(parsed.execution).isEqualTo("A&lt;B")
        assertThat(parsed.lt).isEqualTo("A&lt;B")
    }

    @Test
    fun `JS 赋值中的 HTML 实体也只解码一次`() {
        val html = page(salt = """var pwdDefaultEncryptSalt = "A&amp;lt;B";""")

        assertThat(CasLogin.parseLoginPage(html).salt).isEqualTo("A&lt;B")
    }

    @Test
    fun `lt 缺失或为空都按空串处理`() {
        assertThat(CasLogin.parseLoginPage(page(lt = "")).lt).isEmpty()

        val html = """<html><script>var pwdDefaultEncryptSalt = "0123456789abcdef";</script>
            <input name="execution" value="e1s1"></html>"""
        assertThat(CasLogin.parseLoginPage(html).lt).isEmpty()
    }

    @Test
    fun `缺少 salt 报协议异常`() {
        val html = """<input name="execution" value="e1s1"><input name="lt" value="LT-1">"""

        val failure = runCatching { CasLogin.parseLoginPage(html) }.exceptionOrNull()

        assertThat(failure).isInstanceOf(CasLoginProtocolException::class.java)
        assertThat(failure?.message).doesNotContain("LT-1")
    }

    @Test
    fun `缺少 execution 报协议异常`() {
        val html = page(execution = "")

        val failure = runCatching { CasLogin.parseLoginPage(html) }.exceptionOrNull()

        assertThat(failure).isInstanceOf(CasLoginProtocolException::class.java)
    }

    @Test
    fun `表单字段与旧版协议完全一致`() {
        val form = CasLogin.buildLoginForm(
            page = CasLoginPage("salt", "execution-1", "LT-9"),
            username = "20230000",
            encryptedPassword = "ENCRYPTED",
        )

        assertThat(form.keys).containsExactly(
            "username", "password", "lt", "dllt", "execution", "_eventId", "rmShown", "captchaResponse",
        )
        assertThat(form["username"]).isEqualTo("20230000")
        assertThat(form["password"]).isEqualTo("ENCRYPTED")
        assertThat(form["lt"]).isEqualTo("LT-9")
        assertThat(form["dllt"]).isEqualTo("userNamePasswordLogin")
        assertThat(form["execution"]).isEqualTo("execution-1")
        assertThat(form["_eventId"]).isEqualTo("submit")
        assertThat(form["rmShown"]).isEqualTo("1")
        assertThat(form["captchaResponse"]).isEmpty()
    }

    @Test
    fun `登录成功只在 EAMS 根路径落地时成立`() {
        val outcome = CasLogin.classifyLogin(
            response(status = 200, url = "http://localhost/eams/", body = "<html>home</html>"),
            eamsRoot,
        )

        assertThat(outcome).isEqualTo(LoginOutcome.Success)
    }

    @Test
    fun `最终落回登录页判定为凭据错误`() {
        val outcome = CasLogin.classifyLogin(
            response(status = 200, url = "http://localhost/authserver/login", body = page()),
            eamsRoot,
        )

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.BAD_CREDENTIALS))
    }

    @Test
    fun `验证码提示优先于凭据错误`() {
        val html = page() + "<div>验证码不正确</div>"
        val outcome = CasLogin.classifyLogin(
            response(status = 200, url = "http://localhost/authserver/login", body = html),
            eamsRoot,
        )

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.CAPTCHA_REQUIRED))
    }

    @Test
    fun `限流提示优先于凭据错误`() {
        val html = "<html>请不要过快点击</html>"
        val outcome = CasLogin.classifyLogin(
            response(status = 200, url = "http://localhost/authserver/login", body = html),
            eamsRoot,
        )

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.RATE_LIMITED))
    }

    @Test
    fun `非 EAMS 落点不报告成功`() {
        val outcome = CasLogin.classifyLogin(
            response(status = 200, url = "http://localhost/other/", body = "<html>ok</html>"),
            eamsRoot,
        )

        assertThat(outcome).isEqualTo(LoginOutcome.Failure(LoginFailureKind.PROTOCOL_CHANGED))
    }

    @Test
    fun `EAMS 登录路径与空白正文都不报告成功`() {
        val loginPath = CasLogin.classifyLogin(
            response(status = 200, url = "http://localhost/eams/login.action", body = "<html>login</html>"),
            eamsRoot,
        )
        val blankBody = CasLogin.classifyLogin(
            response(status = 200, url = "http://localhost/eams/", body = "   "),
            eamsRoot,
        )

        assertThat(loginPath).isEqualTo(LoginOutcome.Failure(LoginFailureKind.PROTOCOL_CHANGED))
        assertThat(blankBody).isEqualTo(LoginOutcome.Failure(LoginFailureKind.PROTOCOL_CHANGED))
    }

    @Test
    fun `会话探测有效要求非登录页且正文超过 200`() {
        val body = "<html>" + "x".repeat(220) + "</html>"
        val state = CasLogin.classifyProbe(
            response(status = 200, url = "http://localhost/eams/homeExt.action", body = body),
        )

        assertThat(state).isEqualTo(SessionState.Valid)
    }

    @Test
    fun `会话探测落到登录页判定过期`() {
        val state = CasLogin.classifyProbe(
            response(status = 200, url = "http://localhost/authserver/login", body = page()),
        )

        assertThat(state).isEqualTo(SessionState.Expired)
    }

    @Test
    fun `会话探测 403 无登录特征归类为不可用`() {
        val state = CasLogin.classifyProbe(
            response(status = 403, url = "http://localhost/eams/homeExt.action", body = "forbidden"),
        )

        assertThat(state).isEqualTo(SessionState.Unavailable(SessionUnavailableReason.UNEXPECTED_RESPONSE))
    }

    @Test
    fun `会话探测 403 明确返回登录页仍判定过期`() {
        val byUrl = CasLogin.classifyProbe(
            response(status = 403, url = "http://localhost/authserver/login", body = "forbidden"),
        )
        val byBody = CasLogin.classifyProbe(
            response(status = 403, url = "http://localhost/eams/homeExt.action", body = page()),
        )

        assertThat(byUrl).isEqualTo(SessionState.Expired)
        assertThat(byBody).isEqualTo(SessionState.Expired)
    }

    @Test
    fun `会话探测短正文不猜测为过期`() {
        val state = CasLogin.classifyProbe(
            response(status = 200, url = "http://localhost/eams/homeExt.action", body = "short"),
        )

        assertThat(state).isEqualTo(SessionState.Unavailable(SessionUnavailableReason.UNEXPECTED_RESPONSE))
    }

    @Test
    fun `会话探测限流归类为不可用`() {
        val state = CasLogin.classifyProbe(
            response(status = 200, url = "http://localhost/eams/homeExt.action", body = "请不要过快点击"),
        )

        assertThat(state).isEqualTo(SessionState.Unavailable(SessionUnavailableReason.RATE_LIMITED))
    }
}

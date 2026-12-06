package com.neuq.tt.core.network

import com.neuq.tt.domain.model.LoginFailureKind
import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.model.SessionState
import com.neuq.tt.domain.model.SessionUnavailableReason
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * CAS 认证门面：登录一次、探测会话、维护内存态。
 *
 * 复用 [AcademicClient] 的重定向与 Cookie 策略、[CasCrypto] 的密码加密；
 * 不读取已存密码、不静默重登、不持久化登录结果。首启流程与登录 UI 分别由 3b 与后续轮次负责。
 *
 * 日志只记录阶段名；账号、密码、密文、Cookie、页面正文一律不进入日志或异常文本。
 */
class AuthManager(
    private val client: AcademicClient,
    private val crypto: CasCrypto = CasCrypto(),
    private val casLoginUrl: String = DEFAULT_CAS_LOGIN_URL,
    eamsRoot: String = DEFAULT_EAMS_ROOT,
    private val logger: (String) -> Unit = {},
) {

    private val eamsRootUrl: HttpUrl =
        eamsRoot.toHttpUrlOrNull() ?: error("invalid EAMS root")

    @Volatile
    private var session: SessionState = SessionState.Expired

    /** 仅内存、仅一次：探活成功时的首页响应，供同一轮初始化复用。 */
    @Volatile
    private var probedHome: AcademicResponse? = null

    fun currentSession(): SessionState = session

    /**
     * 获取登录页 → 加密密码 → 提交表单 → 分类结果。
     *
     * 任何一步失败都不会把本次 Cookie 当作已登录：Cookie 落盘失败会直接终止；
     * 最终落点不是 EAMS 时返回 [LoginFailureKind.PROTOCOL_CHANGED]，不猜测成功。
     */
    fun login(studentId: String, password: String): LoginOutcome {
        val account = studentId.trim()
        if (account.isEmpty() || password.isEmpty()) {
            session = SessionState.Expired
            return LoginOutcome.Failure(LoginFailureKind.BAD_CREDENTIALS)
        }

        logger("auth.cas.page")
        val pageResponse = try {
            client.get(casLoginUrl)
        } catch (failure: CookieStorageException) {
            session = SessionState.Unavailable(SessionUnavailableReason.STORAGE)
            return LoginOutcome.Failure(LoginFailureKind.STORAGE)
        } catch (failure: NetworkException) {
            session = SessionState.Unavailable(SessionUnavailableReason.NETWORK)
            return LoginOutcome.Failure(LoginFailureKind.NETWORK)
        }

        if (pageResponse.status == 429 || CasLogin.isRateLimited(pageResponse.body)) {
            session = SessionState.Unavailable(SessionUnavailableReason.RATE_LIMITED)
            return LoginOutcome.Failure(LoginFailureKind.RATE_LIMITED)
        }
        /* 已有会话时 CAS 可能直接跳回 EAMS：按成功处理，不再解析 salt，也不提交密码。 */
        if (CasLogin.isExistingSession(pageResponse, eamsRootUrl)) {
            session = SessionState.Valid
            logger("auth.login.existing")
            return LoginOutcome.Success
        }
        if (pageResponse.status !in 200..299) {
            return failFromStatus(pageResponse.status)
        }

        val page = try {
            CasLogin.parseLoginPage(pageResponse.body)
        } catch (failure: CasLoginProtocolException) {
            session = SessionState.Unavailable(SessionUnavailableReason.PROTOCOL_CHANGED)
            return LoginOutcome.Failure(LoginFailureKind.PROTOCOL_CHANGED)
        }

        val encrypted = try {
            crypto.encrypt(password, page.salt)
        } catch (failure: CasCryptoException) {
            session = SessionState.Unavailable(SessionUnavailableReason.PROTOCOL_CHANGED)
            return LoginOutcome.Failure(LoginFailureKind.PROTOCOL_CHANGED)
        }

        logger("auth.cas.submit")
        val form = CasLogin.buildLoginForm(page, account, encrypted)
        val loginResponse = try {
            client.postForm(pageResponse.url, form)
        } catch (failure: CookieStorageException) {
            session = SessionState.Unavailable(SessionUnavailableReason.STORAGE)
            return LoginOutcome.Failure(LoginFailureKind.STORAGE)
        } catch (failure: NetworkException) {
            session = SessionState.Unavailable(SessionUnavailableReason.NETWORK)
            return LoginOutcome.Failure(LoginFailureKind.NETWORK)
        }

        val outcome = CasLogin.classifyLogin(loginResponse, eamsRootUrl)
        session = sessionFor(outcome)
        logger(
            when (outcome) {
                LoginOutcome.Success -> "auth.login.success"
                is LoginOutcome.Failure -> "auth.login.${outcome.kind.name.lowercase()}"
            },
        )
        return outcome
    }

    /**
     * `homeExt.action` 会话探测。
     *
     * 网络 / 存储 / 限流导致「无法判断」时返回 [SessionState.Unavailable]，不能当成密码错误，
     * 也不能据此清掉已成功的业务数据。
     */
    fun probe(): SessionState {
        logger("auth.probe")
        probedHome = null
        val response = try {
            client.get(eamsRootUrl.resolve(PROBE_PATH).toString())
        } catch (failure: CookieStorageException) {
            val state = SessionState.Unavailable(SessionUnavailableReason.STORAGE)
            session = state
            return state
        } catch (failure: NetworkException) {
            val state = SessionState.Unavailable(SessionUnavailableReason.NETWORK)
            session = state
            return state
        }

        val state = CasLogin.classifyProbe(response)
        session = state
        /* 探活拿到的首页正文保留给紧接着的初始化复用，避免对同一地址连发两次被 EAMS 限流。 */
        if (state == SessionState.Valid) probedHome = response
        logger(
            when (state) {
                SessionState.Valid -> "auth.probe.valid"
                SessionState.Expired -> "auth.probe.expired"
                is SessionState.Unavailable -> "auth.probe.unavailable.${state.reason.name.lowercase()}"
            },
        )
        return state
    }

    /** 取走探活时缓存的首页响应；只可用一次，之后由调用方自己请求。 */
    fun takeProbedHome(): AcademicResponse? {
        val cached = probedHome
        probedHome = null
        return cached
    }

    private fun failFromStatus(status: Int): LoginOutcome {
        val kind = if (status in 500..599) LoginFailureKind.NETWORK else LoginFailureKind.PROTOCOL_CHANGED
        session = SessionState.Unavailable(
            if (kind == LoginFailureKind.NETWORK) {
                SessionUnavailableReason.NETWORK
            } else {
                SessionUnavailableReason.PROTOCOL_CHANGED
            },
        )
        return LoginOutcome.Failure(kind)
    }

    private fun sessionFor(outcome: LoginOutcome): SessionState = when (outcome) {
        LoginOutcome.Success -> SessionState.Valid
        is LoginOutcome.Failure -> when (outcome.kind) {
            LoginFailureKind.NETWORK ->
                SessionState.Unavailable(SessionUnavailableReason.NETWORK)
            LoginFailureKind.STORAGE ->
                SessionState.Unavailable(SessionUnavailableReason.STORAGE)
            LoginFailureKind.RATE_LIMITED ->
                SessionState.Unavailable(SessionUnavailableReason.RATE_LIMITED)
            LoginFailureKind.PROTOCOL_CHANGED ->
                SessionState.Unavailable(SessionUnavailableReason.PROTOCOL_CHANGED)
            LoginFailureKind.BAD_CREDENTIALS,
            LoginFailureKind.CAPTCHA_REQUIRED,
            -> SessionState.Expired
        }
    }

    companion object {
        const val DEFAULT_CAS_LOGIN_URL =
            "http://ids.neuq.edu.cn/authserver/login?service=http%3A%2F%2Fjwxt.neuq.edu.cn%2Feams%2F"
        const val DEFAULT_EAMS_ROOT = "http://jwxt.neuq.edu.cn/eams/"
        const val PROBE_PATH = "homeExt.action"
    }
}

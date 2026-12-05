package com.neuq.tt.domain.model

/**
 * 一次 CAS 登录尝试的结果。
 *
 * 失败必须分类到稳定原因，不能把网络异常、验证码、限流都映射成「密码错误」；
 * UI 只按 [LoginFailureKind] 取文案，不解析异常文本。
 */
sealed interface LoginOutcome {
    data object Success : LoginOutcome

    data class Failure(val kind: LoginFailureKind) : LoginOutcome
}

enum class LoginFailureKind {
    /** CAS 明确退回登录页，账号或密码不正确。 */
    BAD_CREDENTIALS,

    /** 服务端要求验证码；纯原生流程无法继续。 */
    CAPTCHA_REQUIRED,

    /** 服务端限流（例如「请不要过快点击」或 HTTP 429）。 */
    RATE_LIMITED,

    /** 登录页字段缺失、加密参数失效，或最终落点不符合 CAS 协议。 */
    PROTOCOL_CHANGED,

    /** 连接、读取或 HTTP 服务端错误。 */
    NETWORK,

    /** 本地加密存储写入失败，Cookie 未被持久化。 */
    STORAGE,
}

/**
 * 当前教务会话的探测结果。
 *
 * 只有 [Valid] 可以继续发业务请求；[Expired] 表示需要显式登录；
 * [Unavailable] 表示无法判断（网络 / 存储 / 限流 / 响应异常），不能当作密码错误。
 */
sealed interface SessionState {
    data object Valid : SessionState
    data object Expired : SessionState
    data class Unavailable(val reason: SessionUnavailableReason) : SessionState
}

enum class SessionUnavailableReason {
    NETWORK,
    STORAGE,
    RATE_LIMITED,
    PROTOCOL_CHANGED,
    UNEXPECTED_RESPONSE,
}

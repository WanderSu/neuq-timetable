package com.neuq.tt.data.remote

/** 解析失败的类型。调用方据此决定重试、重新登录或报结构变更，不把异常吞成空数据。 */
enum class ParseErrorKind {
    /** 最终页面仍是 CAS 登录页，需要重新认证。 */
    LOGIN_PAGE,

    /** 教务限流文案，稍后重试。 */
    RATE_LIMITED,

    /** 页面缺少约定结构或必要字段，视为页面结构变化。 */
    PROTOCOL_CHANGED,
}

/** 解析异常只描述失败类型与字段，不携带响应正文，避免把 Cookie/学号等内容写进日志。 */
class AcademicParseException(
    val kind: ParseErrorKind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

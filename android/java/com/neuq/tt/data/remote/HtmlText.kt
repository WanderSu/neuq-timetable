package com.neuq.tt.data.remote

/**
 * 旧版 `parse.js` 的 HTML 文本工具，逐条保留原有替换顺序。
 *
 * `decodeEnt` 的链式替换有顺序：`&amp;lt;` 会先变成 `&lt;` 再变成 `<`。
 * 这是旧页面解析的实际行为，本阶段以兼容为准，不在解析器里另造一套实体规则。
 */
internal object HtmlText {

    private val NBSP = Regex("&nbsp;")
    private val LINE_BREAK = Regex("&#10;|&#xA;|&lt;br&gt;", RegexOption.IGNORE_CASE)
    private val AMP = Regex("&amp;")
    private val LT = Regex("&lt;")
    private val GT = Regex("&gt;")
    private val QUOT = Regex("&quot;")
    private val APOS = Regex("&#39;")
    private val TAGS = Regex("<[^>]*>")
    private val GRADE_TAGS = Regex("<[^>]+>")
    private val WHITESPACE = Regex("\\s+")

    fun decodeEnt(value: String?): String = (value ?: "")
        .replace(NBSP, " ")
        .replace(LINE_BREAK, "\n")
        .replace(AMP, "&")
        .replace(LT, "<")
        .replace(GT, ">")
        .replace(QUOT, "\"")
        .replace(APOS, "'")

    fun stripHtml(value: String?): String = decodeEnt(
        (value ?: "").replace(TAGS, " "),
    ).replace(WHITESPACE, " ").trim()

    /** 成绩单元格的旧清洗方式：标签直接删掉、只把 `&nbsp;` 转空格，不展开其他实体。 */
    fun gradeCell(value: String?): String = (value ?: "")
        .replace(GRADE_TAGS, "")
        .replace(NBSP, " ")
        .trim()

    fun isLoginPage(body: String, url: String = ""): Boolean =
        body.contains("pwdDefaultEncryptSalt") ||
            url.contains("authserver/login", ignoreCase = true)

    /** 所有接收 HTML 的解析入口在解析前统一调用，避免把登录页当成正常空数据。 */
    fun rejectLoginPage(body: String, url: String = "") {
        if (isLoginPage(body, url)) {
            throw AcademicParseException(ParseErrorKind.LOGIN_PAGE, "教务返回 CAS 登录页")
        }
    }

    fun rejectRateLimit(body: String) {
        if (body.contains("请不要过快点击")) {
            throw AcademicParseException(ParseErrorKind.RATE_LIMITED, "教务返回限流提示")
        }
    }
}

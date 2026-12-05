package com.neuq.tt.data.remote

import com.neuq.tt.domain.model.HomeInfo

/**
 * 首页 `homeExt.action` 解析。
 *
 * 旧版先取 `id="teach-week"` 到最近 `</h6>` 的 140 字符块，再从块内取学期与教学周；
 * 块内取不到时退回全局。学期名是后续匹配 `semester.id` 的必要字段，教学周用于算第 1 周，
 * 两者任一缺失都视为页面结构变化，不返回 0 / 空字符串冒充成功。
 */
object HomeParser {

    private val TEACH_WEEK_BLOCK = Regex(
        """id\s*=\s*(?:"teach-week"|'teach-week'|teach-week)[^>]*>([\s\S]{0,140}?)</h6>""",
        RegexOption.IGNORE_CASE,
    )
    private val TEACH_WEEK_MARK = Regex(
        """id\s*=\s*(?:"teach-week"|'teach-week'|teach-week)""",
        RegexOption.IGNORE_CASE,
    )
    private val TERM = Regex("""\d{4}-\d{4}[^<]{0,12}学期""")
    private val WEEK_IN_BLOCK = Regex(""">\s*(\d{1,2})\s*<""")
    private val WEEK_GLOBAL = Regex("""(\d{1,2})\s*教学周""")
    private val PERSON = Regex("""([\u4e00-\u9fa5]{2,4})\s*\(\s*(\d{8,})\s*\)""")

    fun parse(body: String, url: String = ""): HomeInfo {
        if (HtmlText.isLoginPage(body, url)) {
            throw AcademicParseException(ParseErrorKind.LOGIN_PAGE, "首页仍是 CAS 登录页")
        }

        val block = TEACH_WEEK_BLOCK.find(body)?.groupValues?.get(1)
        var termName = block?.let { TERM.find(it)?.value }.orEmpty()
        var week = block?.let { WEEK_IN_BLOCK.find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0

        if (termName.isBlank()) {
            termName = TERM.find(body)?.value.orEmpty()
        }
        if (week == 0) {
            week = WEEK_GLOBAL.find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }

        termName = termName.replace(Regex("\\s+"), "")
        if (termName.isBlank()) {
            throw AcademicParseException(ParseErrorKind.PROTOCOL_CHANGED, "首页缺少学期名称")
        }
        if (week !in 1..30) {
            throw AcademicParseException(ParseErrorKind.PROTOCOL_CHANGED, "首页教学周不在 1..30")
        }
        if (block == null && !TEACH_WEEK_MARK.containsMatchIn(body)) {
            // 学期与周次都靠全局兜底才能取到时，仍要求页面有 teach-week 标记，
            // 否则无法确认这是首页而不是任意带“教学周”字样的页面。
            throw AcademicParseException(ParseErrorKind.PROTOCOL_CHANGED, "首页缺少 teach-week 标记")
        }

        val person = PERSON.find(body)
        return HomeInfo(
            termName = termName,
            week = week,
            studentName = person?.groupValues?.get(1).orEmpty(),
            studentId = person?.groupValues?.get(2).orEmpty(),
        )
    }
}

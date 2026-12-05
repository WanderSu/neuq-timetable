package com.neuq.tt.data.remote

import com.neuq.tt.domain.model.Semester

/**
 * 学期下拉 `dataQuery.action?dataType=semester` 解析。
 *
 * 旧版只保留文本形如 `YYYY-YYYY...秋/春` 的选项；匹配当前学期时把双方都归一成
 * 「学年 + 秋/春」再精确比较，不做模糊猜测。
 */
object SemesterParser {

    private val OPTION = Regex(
        """<\s*option\b([^>]*)>([\s\S]*?)<\s*/\s*option\s*>""",
        RegexOption.IGNORE_CASE,
    )
    private val VALUE = Regex("""\bvalue\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
    private val VALID_NAME = Regex("""^\d{4}-\d{4}[\s\S]*(秋|春)""")
    private val YEAR = Regex("""(\d{4}-\d{4})""")
    private val ANY_SELECT_OR_OPTION = Regex("""<\s*(?:select|option)\b""", RegexOption.IGNORE_CASE)

    fun parse(body: String): List<Semester> {
        HtmlText.rejectLoginPage(body)
        HtmlText.rejectRateLimit(body)
        if (!ANY_SELECT_OR_OPTION.containsMatchIn(body)) {
            throw AcademicParseException(ParseErrorKind.PROTOCOL_CHANGED, "学期页缺少下拉选项")
        }

        val out = mutableListOf<Semester>()
        OPTION.findAll(body).forEach { match ->
            val attrs = match.groupValues[1]
            val valueMatch = VALUE.find(attrs) ?: return@forEach
            val id = valueMatch.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: return@forEach
            if (!id.all(Char::isDigit)) return@forEach
            val name = HtmlText.stripHtml(match.groupValues[2])
            if (VALID_NAME.containsMatchIn(name)) {
                out += Semester(id = id, name = name)
            }
        }
        return out
    }

    /** 旧版 `normTerm`：只保留 `YYYY-YYYY` 与秋/春，秋优先。 */
    fun normalizeTerm(name: String): String {
        val year = YEAR.find(name)?.groupValues?.get(1).orEmpty()
        val season = when {
            name.contains("秋") -> "秋"
            name.contains("春") -> "春"
            else -> ""
        }
        return year + season
    }

    /** 旧版 `pickSemId` 的对象版本；没有精确匹配时返回 null，不返回第一个学期。 */
    fun pickCurrent(semesters: List<Semester>, termName: String): Semester? {
        if (semesters.isEmpty()) return null
        val wanted = normalizeTerm(termName)
        if (wanted.isEmpty()) return null
        return semesters.firstOrNull { normalizeTerm(it.name) == wanted }
    }
}

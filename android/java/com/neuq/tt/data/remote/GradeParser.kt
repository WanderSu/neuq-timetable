package com.neuq.tt.data.remote

import com.neuq.tt.domain.model.GradeRow

/**
 * 成绩页 `teach/grade/course/person!historyCourseGrade.action` 解析。
 *
 * 旧版列序固定：学期/代码/课程名/类别/学分/分数/最终分/绩点/状态，
 * 行条件是最少 11 个 td 且第 2 列含 `YYYY-YYYY`。`score/finalScore/officialGp`
 * 保留原文，是否计入绩点交给 `GradeCalculator`。
 */
object GradeParser {

    private val TR = Regex("""<tr\b[^>]*>([\s\S]*?)</\s*tr\s*>""", RegexOption.IGNORE_CASE)
    private val TD = Regex("""<td\b[^>]*>([\s\S]*?)</\s*td\s*>""", RegexOption.IGNORE_CASE)
    private val TERM = Regex("""\d{4}-\d{4}""")
    private val TABLE = Regex("""<\s*table\b""", RegexOption.IGNORE_CASE)

    fun parse(body: String): List<GradeRow> {
        HtmlText.rejectLoginPage(body)
        HtmlText.rejectRateLimit(body)
        if (body.isBlank()) {
            throw AcademicParseException(ParseErrorKind.PROTOCOL_CHANGED, "成绩页为空")
        }

        val rows = mutableListOf<GradeRow>()
        TR.findAll(body).forEach { tr ->
            val cells = TD.findAll(tr.groupValues[1])
                .map { HtmlText.gradeCell(it.groupValues[1]) }
                .toList()
            if (cells.size >= 11 && TERM.containsMatchIn(cells[1])) {
                rows += GradeRow(
                    termName = cells[1],
                    code = cells[2],
                    name = cells[4],
                    category = cells[5],
                    creditRaw = cells[7],
                    score = cells[8],
                    finalScore = cells[9],
                    officialGp = cells[10],
                    status = cells.getOrElse(11) { "" },
                )
            }
        }

        if (rows.isEmpty() && !TABLE.containsMatchIn(body)) {
            throw AcademicParseException(ParseErrorKind.PROTOCOL_CHANGED, "成绩页缺少表格")
        }
        return rows
    }
}

package com.neuq.tt.data.remote

import com.neuq.tt.domain.model.Exam

/** 考试批次下拉项；批次选择仍由调用方决定，解析器不发起请求。 */
data class ExamBatch(
    val id: String,
    val name: String,
)

/**
 * 考试页解析。
 *
 * 旧版只找第一张同时含“考试日期”“课程名称”的表，行至少 8 个 td；
 * 日期在第 4 列、时段在第 5 列，教室或座位为“地点未安排”时置空。
 * 批次选择与表格解析分开：`parseBatches` / `pickBatch` 只做纯函数选择。
 */
object ExamParser {

    private val TABLE = Regex("""<table\b[^>]*>[\s\S]*?</\s*table\s*>""", RegexOption.IGNORE_CASE)
    private val TBODY = Regex("""<tbody\b[^>]*>([\s\S]*?)</\s*tbody\s*>""", RegexOption.IGNORE_CASE)
    private val TR = Regex("""<tr\b[^>]*>([\s\S]*?)</\s*tr\s*>""", RegexOption.IGNORE_CASE)
    private val TD = Regex("""<td\b[^>]*>([\s\S]*?)</\s*td\s*>""", RegexOption.IGNORE_CASE)
    private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")
    private val TIME = Regex("""(\d{1,2}:\d{2})\s*[~\-–至]\s*(\d{1,2}:\d{2})""")
    private val HEADER_DATE = Regex("""考试日期""")
    private val HEADER_NAME = Regex("""课程名称""")

    private val SELECT = Regex(
        """<select\b[^>]*\bname\s*=\s*["']examBatch\.id["'][^>]*>([\s\S]*?)</select\s*>""",
        RegexOption.IGNORE_CASE,
    )
    private val OPTION = Regex("""<\s*option\b([^>]*)>([\s\S]*?)<\s*/\s*option\s*>""", RegexOption.IGNORE_CASE)
    private val VALUE = Regex("""\bvalue\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
    private val FINAL = Regex("""期末""")
    private val YEAR = Regex("""(\d{4})""")

    fun parseTable(body: String, termId: String): List<Exam> {
        HtmlText.rejectLoginPage(body)
        HtmlText.rejectRateLimit(body)
        val tables = TABLE.findAll(body).map { it.value }.toList()
        val table = tables.firstOrNull { HEADER_DATE.containsMatchIn(it) && HEADER_NAME.containsMatchIn(it) }
            ?: run {
                if (HEADER_DATE.containsMatchIn(body) && HEADER_NAME.containsMatchIn(body)) {
                    throw AcademicParseException(ParseErrorKind.PROTOCOL_CHANGED, "考试页缺少考试表")
                }
                return emptyList()
            }

        val tbody = TBODY.find(table)?.groupValues?.get(1)
        if (tbody == null) {
            if (TR.containsMatchIn(table)) {
                throw AcademicParseException(ParseErrorKind.PROTOCOL_CHANGED, "考试表缺少 tbody")
            }
            return emptyList()
        }

        var candidates = 0
        val exams = mutableListOf<Exam>()
        TR.findAll(tbody).forEach { row ->
            val cells = TD.findAll(row.groupValues[1])
                .map { HtmlText.stripHtml(it.groupValues[1]) }
                .toList()
            if (cells.size < 8) return@forEach
            candidates++

            val code = cells[0]
            val name = cells[1]
            val kind = cells[2]
            val date = DATE.find(cells[3])?.value
            val time = TIME.find(cells[4].replace("：", ":"))
            if (name.isBlank() || date == null || time == null) return@forEach

            val start = padTime(time.groupValues[1])
            val end = padTime(time.groupValues[2])
            val room = if (cells[5] == "地点未安排") "" else cells[5]
            val seat = if (cells[6] == "地点未安排") "" else cells[6]
            val status = cells[7]
            val note = listOf(
                cells.getOrElse(8) { "" },
                if (room.isEmpty()) "地点未安排" else "",
                if (status.isNotEmpty() && status != "正常") status else "",
                if (seat.isNotEmpty()) "座位 $seat" else "",
            ).filter { it.isNotEmpty() }.joinToString("；")

            exams += Exam(
                id = "jw-$code-$date-$start",
                termId = termId,
                name = name,
                type = if (FINAL.containsMatchIn(kind)) "期末" else kind.ifBlank { "考试" },
                date = date,
                start = start,
                end = end,
                room = room,
                note = note,
                src = "jw",
            )
        }

        if (candidates > 0 && exams.isEmpty()) {
            throw AcademicParseException(ParseErrorKind.PROTOCOL_CHANGED, "考试行均无法解析")
        }
        return exams
    }

    fun parseBatches(body: String): List<ExamBatch> {
        HtmlText.rejectLoginPage(body)
        HtmlText.rejectRateLimit(body)
        val block = SELECT.find(body)?.groupValues?.get(1) ?: return emptyList()
        return OPTION.findAll(block).mapNotNull { match ->
            val value = VALUE.find(match.groupValues[1]) ?: return@mapNotNull null
            val id = value.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: return@mapNotNull null
            ExamBatch(id = id, name = HtmlText.stripHtml(match.groupValues[2]))
        }.toList()
    }

    /** 旧版 `pickExamBatch`：期末 + 当前学年 + 当前季节 → 任意期末 → 第一个。 */
    fun pickBatch(batches: List<ExamBatch>, termName: String): ExamBatch? {
        if (batches.isEmpty()) return null
        val year = YEAR.find(termName)?.groupValues?.get(1).orEmpty()
        val season = if (termName.contains("春")) "春" else "秋"
        return batches.firstOrNull {
            FINAL.containsMatchIn(it.name) &&
                (year.isEmpty() || it.name.contains(year)) &&
                it.name.contains(season)
        } ?: batches.firstOrNull { FINAL.containsMatchIn(it.name) }
            ?: batches.first()
    }

    private fun padTime(value: String): String = if (value.length == 4) "0$value" else value
}

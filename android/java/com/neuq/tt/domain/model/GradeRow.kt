package com.neuq.tt.domain.model

/**
 * 成绩页的一行原始数据。
 *
 * `termName` 是教务原文，用于后续映射到 `Term`；`score/finalScore/officialGp` 保留原始文本，
 * 解析器不判断缓考、通识选修等是否计入绩点，也不自行改 `GradeCalculator` 规则。
 */
data class GradeRow(
    val termName: String,
    val code: String,
    val name: String,
    val category: String,
    val creditRaw: String,
    val score: String,
    val finalScore: String,
    val officialGp: String,
    val status: String,
) {
    /** 与旧版 `r.final || r.score` 一致：最终分有值优先，否则用原始分。 */
    val raw: String
        get() = finalScore.trim().ifBlank { score.trim() }

    /** 与旧版 `parseFloat(r.credit) || 0` 一致，只取开头的数字。 */
    val credit: Double
        get() = LEADING_NUMBER.find(creditRaw.trim())?.value?.toDoubleOrNull() ?: 0.0

    fun toGrade(termId: String): Grade = Grade(
        id = 0,
        termId = termId,
        name = name,
        credit = credit,
        raw = raw,
        cat = category,
        status = status,
        gpRounded = officialGp.trim().toDoubleOrNull(),
    )

    private companion object {
        val LEADING_NUMBER = Regex("^[-+]?[0-9]+(?:\\.[0-9]+)?")
    }
}

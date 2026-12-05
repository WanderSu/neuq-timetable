package com.neuq.tt.domain.model

/**
 * 一门成绩。`raw` 是教务原文（`85`、「优秀」、「合格」都可能），
 * 是否计入 GPA、绩点多少由 `GradeCalculator` 按入学年份的规则算，不在实体里存死，
 * 只额外保留 `gpRounded` 供迁移对账（旧库已按规则取整）。
 */
data class Grade(
    val id: Long = 0,
    val termId: String,
    val name: String,
    val credit: Double,
    val raw: String,
    val cat: String = "",
    val status: String = "",
    val gpRounded: Double? = null,
)

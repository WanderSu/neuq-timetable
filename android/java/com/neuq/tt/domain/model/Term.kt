package com.neuq.tt.domain.model

/** 学期。`week1` 是第 1 周的周一日期（`yyyy-MM-dd`），与旧版 `DB.base.week1` 对齐。 */
data class Term(
    val id: String,
    val name: String,
    val week1: String,
    val totalWeeks: Int,
)

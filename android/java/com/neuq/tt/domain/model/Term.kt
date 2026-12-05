package com.neuq.tt.domain.model

/**
 * 学期。`week1` 是第 1 周的周一（`YYYY-MM-DD`），与旧版 `DB.base.week1` 对齐；
 * `lastWeek` 是上次停留的周次（旧库 `base.curWeek`），`active` 表示当前激活学期（全库唯一）。
 */
data class Term(
    val id: String,
    val name: String,
    val week1: String,
    val totalWeeks: Int = 18,
    val lastWeek: Int = 1,
    val active: Boolean = false,
)

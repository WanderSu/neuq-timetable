package com.neuq.tt.domain.model

/**
 * 一节课程在周课表里的位置。
 *
 * 字段与旧版 `DB.std[]` / `DB.manual[]` 一一对应（`place` 即旧库 `place`，
 * `code` / `campus` 供连堂合并与提醒文案用），不额外造字段。
 * `weeks` 用集合表达单双周与跳跃周，加载时由 `domain.calculator.Weeks` 从原串展开。
 */
data class Course(
    val id: Long = 0,
    val name: String,
    val code: String = "",
    val teacher: String = "",
    val place: String = "",
    val campus: String = "",
    val day: Int,
    val startSlot: Int,
    val span: Int = 1,
    val weeks: Set<Int> = emptySet(),
    val cancelled: Boolean = false,
    val manual: Boolean = false,
    val colorIndex: Int = 0,
) {
    init {
        require(day in 1..7) { "day 必须落在 1..7（周一=1）：$day" }
        require(startSlot >= 1) { "startSlot 从 1 起：$startSlot" }
        require(span >= 1) { "span 至少 1 节：$span" }
    }

    /** 结束节次（含）。旧库也是 `start + span - 1`，所以不单独存一列。 */
    val endSlot: Int get() = startSlot + span - 1

    fun occursIn(week: Int): Boolean = weeks.contains(week)
}

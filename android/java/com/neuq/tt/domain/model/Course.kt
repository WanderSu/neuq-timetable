package com.neuq.tt.domain.model

/**
 * 一节课程在周课表里的位置。
 *
 * 纯数据，不引用任何平台类型：可以在 JVM 单测里直接构造与断言。
 * `weeks` 用「周次集合」表达单双周与跳跃周（与旧版 `DB.byTerm[].courses` 的语义一致）。
 */
data class Course(
    val id: Long,
    val name: String,
    val place: String,
    val teacher: String,
    val day: Int,
    val startSlot: Int,
    val endSlot: Int,
    val weeks: Set<Int>,
    val colorIndex: Int = 0,
) {
    init {
        require(day in 1..7) { "day 必须落在 1..7：$day" }
        require(startSlot >= 1) { "startSlot 从 1 起：$startSlot" }
        require(endSlot >= startSlot) { "endSlot 不能早于 startSlot" }
    }

    /** 该课程是否在 [week] 周上课。 */
    fun occursIn(week: Int): Boolean = weeks.contains(week)

    val span: Int get() = endSlot - startSlot + 1
}

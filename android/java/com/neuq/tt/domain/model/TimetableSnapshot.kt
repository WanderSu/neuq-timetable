package com.neuq.tt.domain.model

/**
 * 课表仓储对外的只读快照。
 *
 * 阶段 1 只承载「学期 + 当前周 + 课程」，成绩 / 考试在阶段 2 一并加进来；
 * 结构刻意做成不可变，方便 `combine` 与 `map` 编排。
 */
data class TimetableSnapshot(
    val term: Term?,
    val currentWeek: Int,
    val courses: List<Course>,
) {
    val totalWeeks: Int get() = term?.totalWeeks ?: 20

    companion object {
        val EMPTY = TimetableSnapshot(term = null, currentWeek = 1, courses = emptyList())
    }
}

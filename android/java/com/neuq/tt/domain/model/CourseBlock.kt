package com.neuq.tt.domain.model

/**
 * 连堂合并后的课块（`mergeBlocks` 的产物）。
 *
 * 合并键：课程名 + 课程号 + 教师 + 星期 + 教室（+ 是否停课），条件是节次首尾相接
 * 且周次完全一致——单双周拆开的课看起来连着，实际只上一半周次，合并后一条提醒会
 * 覆盖到没课的那一周。
 */
data class CourseBlock(
    val name: String,
    val code: String = "",
    val teacher: String = "",
    val place: String = "",
    val campus: String = "",
    val day: Int,
    val start: Int,
    val end: Int,
    val weeks: Set<Int>,
    val cancelled: Boolean = false,
    val manual: Boolean = false,
    val parts: List<Course> = emptyList(),
) {
    val span: Int get() = end - start + 1
}

package com.neuq.tt.domain.calculator

import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.TimetableSnapshot

/**
 * 周课表的纯计算：周次裁剪、按天取课、节次标签。
 *
 * 这些逻辑以后会和 `assets/js/schedule.js` 对拍（阶段 2），所以这里只写纯函数，
 * 不碰 Android、不读时间、不持状态。
 */
object ScheduleCalculator {

    /** 每周最多排 12 节（旧版课表网格也是 12 行）。 */
    const val SLOTS_PER_DAY = 12

    const val DAYS_PER_WEEK = 7

    /** 把任意周次夹到 `1..totalWeeks`，避免同步到脏数据时把网格画空。 */
    fun clampWeek(week: Int, totalWeeks: Int): Int {
        val total = if (totalWeeks > 0) totalWeeks else 1
        return week.coerceIn(1, total)
    }

    /** 某天在某周上的课，按开始节次排序。 */
    fun coursesOn(snapshot: TimetableSnapshot, week: Int, day: Int): List<Course> =
        snapshot.courses
            .filter { it.day == day && it.occursIn(week) }
            .sortedWith(compareBy({ it.startSlot }, { it.endSlot }))

    /** 一整周的网格：`grid[节次-1][天-1]` 表示该格起始的课程（无课为空）。 */
    fun weekGrid(snapshot: TimetableSnapshot, week: Int): List<List<Course?>> {
        val grid = MutableList(SLOTS_PER_DAY) { MutableList<Course?>(DAYS_PER_WEEK) { null } }
        snapshot.courses.forEach { course ->
            if (!course.occursIn(week)) return@forEach
            val row = course.startSlot - 1
            val col = course.day - 1
            if (row in 0 until SLOTS_PER_DAY && col in 0 until DAYS_PER_WEEK && grid[row][col] == null) {
                grid[row][col] = course
            }
        }
        return grid
    }

    /** 当天同名的连续课程合并显示（连堂课只画一块），返回每块覆盖的行数。 */
    fun blockSpan(courses: List<Course>, index: Int): Int {
        val head = courses.getOrNull(index) ?: return 1
        var span = head.span
        var next = index + 1
        while (next < courses.size) {
            val c = courses[next]
            if (c.name == head.name && c.startSlot == head.startSlot + span) {
                span += c.span
                next++
            } else {
                break
            }
        }
        return span.coerceAtMost(SLOTS_PER_DAY)
    }

    /** 节次显示标签：`1-2`、`3`、`5-8`。 */
    fun slotLabel(startSlot: Int, endSlot: Int): String =
        if (endSlot <= startSlot) startSlot.toString() else "$startSlot-$endSlot"
}

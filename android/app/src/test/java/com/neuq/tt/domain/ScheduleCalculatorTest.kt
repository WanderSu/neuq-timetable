package com.neuq.tt.domain

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.calculator.ScheduleCalculator
import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.Term
import com.neuq.tt.domain.model.TimetableSnapshot
import org.junit.Test

/**
 * 课表网格的纯计算：不碰 Android、不需要 Robolectric。
 * 断言与 `assets/js/schedule.js` 的语义一致，阶段 2 起作为 Kotlin 侧的对照基线。
 */
class ScheduleCalculatorTest {

    private fun course(
        id: Long,
        name: String,
        day: Int,
        start: Int,
        span: Int = 1,
        weeks: Set<Int> = (1..20).toSet(),
        place: String = "教一楼",
        teacher: String = "李",
    ) = Course(
        id = id, name = name, teacher = teacher, place = place,
        day = day, startSlot = start, span = span, weeks = weeks,
    )

    private val snapshot = TimetableSnapshot(
        term = Term(id = "t", name = "测试学期", week1 = "2026-09-07", totalWeeks = 20),
        currentWeek = 3,
        courses = listOf(
            course(1, "高等数学", day = 1, start = 1, span = 2, weeks = setOf(1, 2, 3)),
            course(2, "工程力学", day = 3, start = 3, span = 2, weeks = setOf(1, 3, 5)),
            course(3, "体育", day = 1, start = 5, span = 2),
        ),
    )

    @Test
    fun `clampWeek 把越界周次夹到有效区间`() {
        assertThat(ScheduleCalculator.clampWeek(0, 20)).isEqualTo(1)
        assertThat(ScheduleCalculator.clampWeek(21, 20)).isEqualTo(20)
        assertThat(ScheduleCalculator.clampWeek(7, 20)).isEqualTo(7)
    }

    @Test
    fun `coursesOn 只返回该周该天的课并按开始节次排序`() {
        val monday = ScheduleCalculator.coursesOn(snapshot, week = 3, day = 1)
        assertThat(monday.map { it.name }).containsExactly("高等数学", "体育").inOrder()

        val wednesday = ScheduleCalculator.coursesOn(snapshot, week = 3, day = 3)
        assertThat(wednesday.map { it.name }).containsExactly("工程力学")

        assertThat(ScheduleCalculator.coursesOn(snapshot, week = 4, day = 3)).isEmpty()
    }

    @Test
    fun `weekGrid 把课程放在开始节次那一格其余留空`() {
        val grid = ScheduleCalculator.weekGrid(snapshot, week = 3)
        assertThat(grid.size).isEqualTo(ScheduleCalculator.SLOTS_PER_DAY)
        assertThat(grid[0][0]?.name).isEqualTo("高等数学")
        assertThat(grid[1][0]).isNull()
        assertThat(grid[2][2]?.name).isEqualTo("工程力学")
        assertThat(grid[6].all { it == null }).isTrue()
    }

    @Test
    fun `slotLabel 单节不带连字符 多节显示区间`() {
        assertThat(ScheduleCalculator.slotLabel(3, 3)).isEqualTo("3")
        assertThat(ScheduleCalculator.slotLabel(5, 8)).isEqualTo("5-8")
    }

    @Test
    fun `blockSpan 合并同名的连堂课`() {
        val consecutive = listOf(
            course(1, "物理实验", day = 3, start = 7, weeks = setOf(3)),
            course(2, "物理实验", day = 3, start = 8, weeks = setOf(3)),
        )
        assertThat(ScheduleCalculator.blockSpan(consecutive, 0)).isEqualTo(2)
    }
}

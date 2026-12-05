package com.neuq.tt.domain

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.calculator.ScheduleCalculator
import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.Term
import com.neuq.tt.domain.model.TimetableSnapshot
import org.junit.Test

/**
 * domain 的纯计算用例：不碰 Android、不需要 Robolectric。
 * 这些断言以后会和 `assets/js/schedule.js` 对拍（阶段 2），先在这里钉住语义。
 */
class ScheduleCalculatorTest {

    private val snapshot = TimetableSnapshot(
        term = Term(id = "t", name = "测试学期", week1 = "2026-09-07", totalWeeks = 20),
        currentWeek = 3,
        courses = listOf(
            Course(1, "高等数学", "教一楼", "李", day = 1, startSlot = 1, endSlot = 2, weeks = setOf(1, 2, 3)),
            Course(2, "工程力学", "力学楼", "陈", day = 3, startSlot = 3, endSlot = 4, weeks = setOf(1, 3, 5)),
            Course(3, "体育", "操场", "吴", day = 1, startSlot = 5, endSlot = 6, weeks = (1..20).toSet()),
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

        val wednesdayWeek4 = ScheduleCalculator.coursesOn(snapshot, week = 4, day = 3)
        assertThat(wednesdayWeek4).isEmpty()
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
            Course(1, "物理实验", "实验中心", "孙", day = 3, startSlot = 7, endSlot = 7, weeks = setOf(3)),
            Course(2, "物理实验", "实验中心", "孙", day = 3, startSlot = 8, endSlot = 8, weeks = setOf(3)),
        )
        assertThat(ScheduleCalculator.blockSpan(consecutive, 0)).isEqualTo(2)
    }
}

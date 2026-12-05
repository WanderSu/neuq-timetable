package com.neuq.tt.domain

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.calculator.ScheduleMath
import com.neuq.tt.domain.model.Conflict
import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.Exam
import com.neuq.tt.domain.model.Periods
import org.junit.Test

/**
 * 连堂合并 / 周次换算 / 冲突判定 / 考试裁切。
 * 用例逐条对照 `tools/test/core.test.js` 与 `tools/test/schedule.test.js`，保持行为一致。
 */
class ScheduleMathTest {

    private fun course(
        name: String,
        day: Int = 1,
        start: Int,
        span: Int = 1,
        weeks: Set<Int> = (1..18).toSet(),
        place: String = "教一楼",
        code: String = "M001",
        teacher: String = "李",
        cancelled: Boolean = false,
    ) = Course(
        name = name, code = code, teacher = teacher, place = place,
        day = day, startSlot = start, span = span, weeks = weeks, cancelled = cancelled,
    )

    /* ---------- 连堂合并 ---------- */

    @Test
    fun `连续两节同一门课合并成一块`() {
        val blocks = ScheduleMath.mergeBlocks(
            listOf(course("高等数学", start = 1), course("高等数学", start = 2))
        )
        assertThat(blocks).hasSize(1)
        assertThat(blocks[0].start).isEqualTo(1)
        assertThat(blocks[0].end).isEqualTo(2)
        assertThat(blocks[0].parts).hasSize(2)
    }

    @Test
    fun `同一门课不连续不合并`() {
        val blocks = ScheduleMath.mergeBlocks(
            listOf(course("高等数学", start = 1), course("高等数学", start = 3))
        )
        assertThat(blocks).hasSize(2)
    }

    @Test
    fun `跨天不合并`() {
        val blocks = ScheduleMath.mergeBlocks(
            listOf(course("高等数学", day = 1, start = 2), course("高等数学", day = 2, start = 3))
        )
        assertThat(blocks).hasSize(2)
    }

    @Test
    fun `周次不同不合并（单双周拆课）`() {
        val blocks = ScheduleMath.mergeBlocks(
            listOf(
                course("工程力学", start = 3, weeks = (1..18 step 2).toSet()),
                course("工程力学", start = 4, weeks = (2..18 step 2).toSet()),
            )
        )
        assertThat(blocks).hasSize(2)
    }

    @Test
    fun `已停课的相邻课不并入正常课`() {
        val blocks = ScheduleMath.mergeBlocks(
            listOf(course("体育", start = 5), course("体育", start = 6, cancelled = true))
        )
        assertThat(blocks).hasSize(2)
    }

    @Test
    fun `教室不同不合并`() {
        val blocks = ScheduleMath.mergeBlocks(
            listOf(course("物理实验", start = 7, place = "实验中心"), course("物理实验", start = 8, place = "实验中心 B12"))
        )
        assertThat(blocks).hasSize(2)
    }

    @Test
    fun `span 大于 1 的块与下一节首尾相接时继续合并`() {
        val blocks = ScheduleMath.mergeBlocks(
            listOf(course("材料成型", start = 1, span = 2), course("材料成型", start = 3))
        )
        assertThat(blocks).hasSize(1)
        assertThat(blocks[0].end).isEqualTo(3)
    }

    @Test
    fun `空课表返回空列表`() {
        assertThat(ScheduleMath.mergeBlocks(emptyList())).isEmpty()
    }

    /* ---------- 周次与节次 ---------- */

    @Test
    fun `weekOfDate 以 week1 所在周的周一为第 1 周`() {
        assertThat(ScheduleMath.weekOfDate("2026-09-07", "2026-09-07")).isEqualTo(1)
        assertThat(ScheduleMath.weekOfDate("2026-09-13", "2026-09-07")).isEqualTo(1)
        assertThat(ScheduleMath.weekOfDate("2026-09-14", "2026-09-07")).isEqualTo(2)
        assertThat(ScheduleMath.weekOfDate("2026-12-21", "2026-09-07")).isEqualTo(16)
    }

    @Test
    fun `开学前的日期算第 0 周（与旧版 Math floor 一致）`() {
        assertThat(ScheduleMath.weekOfDate("2026-09-06", "2026-09-07")).isEqualTo(0)
        assertThat(ScheduleMath.weekOfDate("2026-08-31", "2026-09-07")).isEqualTo(0)
        assertThat(ScheduleMath.weekOfDate("2026-08-24", "2026-09-07")).isEqualTo(-1)
    }

    @Test
    fun `weekOfDate 对非法日期返回 0`() {
        assertThat(ScheduleMath.weekOfDate("2026-13-01", "2026-09-07")).isEqualTo(0)
        assertThat(ScheduleMath.weekOfDate("", "2026-09-07")).isEqualTo(0)
    }

    @Test
    fun `slotOfMin 落在课间时归上一节 早于第一节归第一节`() {
        val first = ScheduleMath.toMinutes(Periods.start(1))!!
        val between = ScheduleMath.toMinutes(Periods.end(2))!!   // 09:35，2–3 节之间休息
        assertThat(ScheduleMath.slotOfMin(first)).isEqualTo(1)
        assertThat(ScheduleMath.slotOfMin(between)).isEqualTo(2)
        assertThat(ScheduleMath.slotOfMin(0)).isEqualTo(1)
        assertThat(ScheduleMath.slotOfMin(null)).isEqualTo(1)
    }

    @Test
    fun `periodRange 输出起止时间 越界按课表末端截断`() {
        assertThat(ScheduleMath.periodRange(1, 2)).isEqualTo("08:00-09:35")
        assertThat(ScheduleMath.periodRange(12, 3)).isEqualTo("21:15-22:00")
    }

    /* ---------- 冲突 ---------- */

    private val week1 = "2026-09-07"

    @Test
    fun `考试与课程时间重叠才算冲突 首尾相接不算`() {
        val exam = Exam(id = "e1", termId = "t", name = "材料科学基础", date = "2026-09-07", start = "08:00", end = "09:35")
        val hit = ScheduleMath.conflicts(
            listOf(exam),
            listOf(course("高等数学", day = 1, start = 1, span = 2)),
            week1,
        )
        assertThat(hit).hasSize(1)
        assertThat(hit[0].kind).isEqualTo(Conflict.Kind.COURSE)

        val touch = ScheduleMath.conflicts(
            listOf(Exam(id = "e2", termId = "t", name = "工程力学", date = "2026-09-07", start = "09:35", end = "11:40")),
            listOf(course("高等数学", day = 1, start = 1, span = 2)),
            week1,
        )
        assertThat(touch).isEmpty()
    }

    @Test
    fun `两场考试同一天时间重叠算冲突`() {
        val out = ScheduleMath.conflicts(
            listOf(
                Exam(id = "a", termId = "t", name = "线代", date = "2026-09-08", start = "09:00", end = "11:00"),
                Exam(id = "b", termId = "t", name = "英语", date = "2026-09-08", start = "10:00", end = "12:00"),
            ),
            emptyList(),
            week1,
        )
        assertThat(out).hasSize(1)
        assertThat(out[0].kind).isEqualTo(Conflict.Kind.EXAM)
    }

    @Test
    fun `没有 week1 时不判冲突`() {
        val out = ScheduleMath.conflicts(
            listOf(Exam(id = "a", termId = "t", name = "线代", date = "2026-09-08", start = "09:00", end = "11:00")),
            listOf(course("高等数学", day = 2, start = 1)),
            null,
        )
        assertThat(out).isEmpty()
    }

    @Test
    fun `trimToExams 被完全覆盖的课块丢弃 部分覆盖裁到剩余节次`() {
        val blocks = ScheduleMath.mergeBlocks(listOf(course("高等数学", day = 1, start = 1, span = 4)))
        val trimmed = ScheduleMath.trimToExams(blocks, listOf(Triple(1, 2, 3)))
        assertThat(trimmed).hasSize(1)
        assertThat(trimmed[0].gs).isEqualTo(1)
        assertThat(trimmed[0].ge).isEqualTo(1)

        val killed = ScheduleMath.trimToExams(blocks, listOf(Triple(1, 1, 4)))
        assertThat(killed).isEmpty()
    }
}

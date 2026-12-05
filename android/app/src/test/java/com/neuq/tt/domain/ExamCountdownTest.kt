package com.neuq.tt.domain

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.calculator.ExamCountdown
import com.neuq.tt.domain.model.Exam
import org.junit.Test
import java.time.LocalDateTime

/** 考试倒计时：与旧版 `examCountdown` 一致，一小时外按自然日算。 */
class ExamCountdownTest {

    private fun exam(date: String, start: String, end: String = "") =
        Exam(id = "e", termId = "t", name = "材料科学基础", date = date, start = start, end = end)

    @Test
    fun `跨天数按自然日 12月1日20点看12月4日19点是三天后`() {
        val now = LocalDateTime.of(2026, 12, 1, 20, 0)
        assertThat(ExamCountdown.text(exam("2026-12-04", "19:00"), now)).isEqualTo("3 天后 19:00")
    }

    @Test
    fun `今天明天后天用中文说法`() {
        val now = LocalDateTime.of(2026, 12, 1, 8, 0)
        assertThat(ExamCountdown.text(exam("2026-12-01", "19:00"), now)).isEqualTo("今天 19:00")
        assertThat(ExamCountdown.text(exam("2026-12-02", "19:00"), now)).isEqualTo("明天 19:00")
        assertThat(ExamCountdown.text(exam("2026-12-03", "19:00"), now)).isEqualTo("后天 19:00")
    }

    @Test
    fun `一小时内按分钟显示`() {
        val now = LocalDateTime.of(2026, 12, 1, 18, 30)
        assertThat(ExamCountdown.text(exam("2026-12-01", "19:00"), now)).isEqualTo("还剩 30 分钟")
    }

    @Test
    fun `开考后到结束前是进行中 结束后是已结束`() {
        val inProgress = LocalDateTime.of(2026, 12, 1, 19, 30)
        assertThat(ExamCountdown.text(exam("2026-12-01", "19:00", "21:00"), inProgress)).isEqualTo("进行中")

        val done = LocalDateTime.of(2026, 12, 1, 21, 30)
        assertThat(ExamCountdown.text(exam("2026-12-01", "19:00", "21:00"), done)).isEqualTo("已结束")
    }

    @Test
    fun `没有开始时间的考试不产出文案`() {
        val now = LocalDateTime.of(2026, 12, 1, 8, 0)
        assertThat(ExamCountdown.text(exam("2026-12-04", ""), now)).isEmpty()
    }
}

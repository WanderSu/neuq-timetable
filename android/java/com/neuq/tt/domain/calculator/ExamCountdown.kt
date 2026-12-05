package com.neuq.tt.domain.calculator

import com.neuq.tt.domain.model.Exam
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * 考试倒计时文案。
 *
 * 与旧版 `examCountdown` 一致：一小时内按分钟；超过一小时按**自然日**差，
 * 12/1 20:00 看 12/4 19:00 是「3 天后」而不是按毫秒整除得到的 2 天。
 */
object ExamCountdown {

    fun startAt(exam: Exam, date: String = exam.date, time: String = exam.start): LocalDateTime? {
        val d = parseDate(date) ?: return null
        val t = parseTime(time) ?: return null
        return LocalDateTime.of(d, t)
    }

    fun text(exam: Exam, now: LocalDateTime): String {
        val at = startAt(exam) ?: return ""
        val tail = if (exam.start.isBlank()) "" else " " + exam.start
        if (!at.isAfter(now)) {
            val endAt = startAt(exam, exam.date, exam.end)
            return if (endAt != null && now.isBefore(endAt)) "进行中" else "已结束"
        }
        val minutes = ChronoUnit.MINUTES.between(now, at)
        if (minutes < 60) return "还剩 " + maxOf(1L, minutes) + " 分钟"
        val days = calendarDays(now.toLocalDate(), at.toLocalDate())
        return when {
            days <= 0L -> "今天" + tail
            days == 1L -> "明天" + tail
            days == 2L -> "后天" + tail
            else -> days.toString() + " 天后" + tail
        }
    }

    fun calendarDays(from: LocalDate, to: LocalDate): Long = ChronoUnit.DAYS.between(from, to)

    private fun parseDate(s: String?): LocalDate? = runCatching {
        val p = (s ?: "").split('-')
        if (p.size != 3) return null
        LocalDate.of(p[0].toInt(), p[1].toInt(), p[2].toInt())
    }.getOrNull()

    private fun parseTime(s: String?): LocalTime? {
        val m = Regex("^([0-9]{1,2}):([0-9]{2})$").find((s ?: "").trim()) ?: return null
        val h = m.groupValues[1].toInt()
        val mi = m.groupValues[2].toInt()
        if (h > 23 || mi > 59) return null
        return LocalTime.of(h, mi)
    }
}

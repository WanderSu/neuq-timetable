package com.neuq.tt.domain.calculator

import com.neuq.tt.domain.model.Conflict
import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.CourseBlock
import com.neuq.tt.domain.model.Exam
import com.neuq.tt.domain.model.Periods
import com.neuq.tt.domain.model.TrimmedBlock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * 课表与考试换算到同一套网格坐标的纯函数。
 *
 * 全部对照 `assets/js/schedule.js` 与 `assets/js/core.js` 实现，边界行为保持一致：
 * 半开区间判重（首尾相接不算冲突）、连堂合并要求周次完全一致、周次按「week1 所在周的周一」起算。
 */
object ScheduleMath {

    private fun parseDate(ymd: String?): LocalDate? = runCatching {
        val parts = (ymd ?: "").split('-')
        if (parts.size != 3) return null
        LocalDate.of(parts[0].toInt(), parts[1].toInt(), parts[2].toInt())
    }.getOrNull()

    fun monday(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** 某天属于第几教学周（week1 是第 1 周的周一）；日期不合法返回 0。 */
    fun weekOfDate(dateYmd: String?, week1Ymd: String?): Int {
        val d = parseDate(dateYmd) ?: return 0
        val w1 = parseDate(week1Ymd) ?: return 0
        val days = java.time.temporal.ChronoUnit.DAYS.between(monday(w1), monday(d))
        /* 用 floorDiv：开学前（负数天）也要向下取整，与 JS 的 Math.floor 一致，
           否则 -1 天会算成 0 周而不是 -1 + 1 = 0 周。 */
        return Math.floorDiv(days, 7L).toInt() + 1
    }

    /** "08:00" → 分钟；格式不对返回 null（宁可判不出冲突，也不误报）。 */
    fun toMinutes(hhmm: String?): Int? {
        val m = Regex("^([0-9]{1,2}):([0-9]{2})$").find((hhmm ?: "").trim()) ?: return null
        val h = m.groupValues[1].toInt()
        val mi = m.groupValues[2].toInt()
        if (h > 24 || mi > 59) return null
        return h * 60 + mi
    }

    /** 半开区间判重：首尾相接（a.e == b.s）不算冲突。 */
    fun overlaps(aStart: Int?, aEnd: Int?, bStart: Int?, bEnd: Int?): Boolean {
        if (aStart == null || aEnd == null || bStart == null || bEnd == null) return false
        return aStart < bEnd && bStart < aEnd
    }

    /** 分钟 → 第几节；落在课间时归上一节。 */
    fun slotOfMin(minute: Int?, periods: List<Pair<String, String>> = Periods.slots): Int {
        if (minute == null || periods.isEmpty()) return 1
        periods.forEachIndexed { index, (rawStart, rawEnd) ->
            val s = toMinutes(rawStart) ?: return@forEachIndexed
            val e = toMinutes(rawEnd) ?: return@forEachIndexed
            if (minute >= s && minute < e) return index + 1
        }
        var result = 1
        periods.forEachIndexed { index, (rawStart, _) ->
            val s = toMinutes(rawStart) ?: return@forEachIndexed
            if (minute >= s) result = index + 1
        }
        return result
    }

    /** "08:00-09:35"：一节（或连堂）课的起止时间。 */
    fun periodRange(start: Int, span: Int, periods: List<Pair<String, String>> = Periods.slots): String {
        if (periods.isEmpty()) return ""
        val first = start.coerceIn(1, periods.size)
        val last = (start + maxOf(1, span) - 1).coerceIn(1, periods.size)
        return periods[first - 1].first + "-" + periods[last - 1].second
    }

    /**
     * 连堂合并。分组键 = 课程名 + 课程号 + 教师 + 星期 + 教室（+ 是否停课），
     * 合并条件 = 节次首尾相接且周次完全一致。
     */
    fun mergeBlocks(courses: List<Course>): List<CourseBlock> {
        val grouped = LinkedHashMap<String, MutableList<Course>>()
        courses.forEach { c ->
            val key = listOf(c.name, c.code, c.teacher, c.day.toString(), c.place).joinToString("|") +
                if (c.cancelled) "|C" else ""
            grouped.getOrPut(key) { mutableListOf() }.add(c)
        }
        val out = mutableListOf<CourseBlock>()
        grouped.values.forEach { group ->
            val groupStart = out.size
            group.sortedBy { it.startSlot }.forEach { c ->
                val index = out.lastIndex
                val last = if (index >= groupStart) out[index] else null
                if (last != null && c.startSlot <= last.end + 1 && last.weeks == c.weeks) {
                    /* 同一分组内首尾相接且周次一致：就地换成合并后的块（out 里那份必须一起改） */
                    out[index] = last.copy(
                        end = maxOf(last.end, c.endSlot),
                        parts = last.parts + c,
                        manual = last.manual || c.manual,
                        cancelled = last.cancelled || c.cancelled,
                    )
                } else {
                    out.add(
                        CourseBlock(
                            name = c.name, code = c.code, teacher = c.teacher, place = c.place,
                            campus = c.campus, day = c.day, start = c.startSlot, end = c.endSlot,
                            weeks = c.weeks, cancelled = c.cancelled, manual = c.manual,
                            parts = listOf(c),
                        )
                    )
                }
            }
        }
        return out
    }

    /**
     * 时间冲突：考试 vs 课程、考试 vs 考试。只判断时间是否重叠，是否提示由页面决定。
     */
    fun conflicts(
        exams: List<Exam>,
        courses: List<Course>,
        week1: String?,
        periods: List<Pair<String, String>> = Periods.slots,
    ): List<Conflict> {
        val out = mutableListOf<Conflict>()
        if (week1.isNullOrBlank() || periods.isEmpty()) return out
        exams.forEach { e ->
            val date = parseDate(e.date) ?: return@forEach
            val es = toMinutes(e.start) ?: return@forEach
            val ee = maxOf(toMinutes(e.end) ?: 0, es + 1)
            val week = weekOfDate(e.date, week1)
            val dow = date.dayOfWeek.value
            courses.forEach { a ->
                if (a.day != dow || !a.occursIn(week)) return@forEach
                val cs = toMinutes(periods.getOrNull(a.startSlot - 1)?.first) ?: return@forEach
                val last = minOf(a.startSlot + a.span - 1, periods.size)
                val ce = toMinutes(periods.getOrNull(last - 1)?.second) ?: return@forEach
                if (overlaps(es, ee, cs, ce)) {
                    out.add(
                        Conflict(
                            kind = Conflict.Kind.COURSE, id = e.id, name = e.name, date = e.date,
                            mine = e.start + "-" + e.end,
                            other = a.name + "（" + periodRange(a.startSlot, a.span, periods) + "）",
                        )
                    )
                }
            }
        }
        for (i in exams.indices) {
            for (j in i + 1 until exams.size) {
                val a = exams[i]
                val b = exams[j]
                if (a.date != b.date) continue
                val as0 = toMinutes(a.start) ?: continue
                val bs0 = toMinutes(b.start) ?: continue
                val ae = maxOf(toMinutes(a.end) ?: 0, as0 + 1)
                val be = maxOf(toMinutes(b.end) ?: 0, bs0 + 1)
                if (overlaps(as0, ae, bs0, be)) {
                    out.add(
                        Conflict(
                            kind = Conflict.Kind.EXAM, id = a.id, name = a.name, date = a.date,
                            mine = a.start + "-" + a.end, other = b.name,
                        )
                    )
                }
            }
        }
        return out
    }

    /**
     * 课表里考试优先：与考试同节次的课块裁到不重叠的那一段，被完全覆盖的丢弃。
     * `ranges` 是 `Triple(day, startSlot, endSlot)`。
     */
    fun trimToExams(blocks: List<CourseBlock>, ranges: List<Triple<Int, Int, Int>>): List<TrimmedBlock> {
        val out = mutableListOf<TrimmedBlock>()
        blocks.forEach { b ->
            var gs = b.start
            var ge = b.end
            var skip = false
            ranges.forEach { (day, s, e) ->
                if (skip || day != b.day || b.end < s || e < b.start) return@forEach
                if (b.start >= s && b.end <= e) {
                    skip = true
                    return@forEach
                }
                if (b.start < s) ge = minOf(ge, s - 1) else if (b.end > e) gs = maxOf(gs, e + 1)
            }
            if (!skip && gs <= ge) out.add(TrimmedBlock(b, gs, ge))
        }
        return out
    }

    /** 考试在课表上的位置：星期几 + 起止分钟。 */
    fun examSlot(exam: Exam, week: Int, week1: String?): Triple<Int, Int, Int>? {
        if (week1.isNullOrBlank()) return null
        if (weekOfDate(exam.date, week1) != week) return null
        val date = parseDate(exam.date) ?: return null
        val s = toMinutes(exam.start) ?: return null
        val e = maxOf(toMinutes(exam.end) ?: 0, s + 1)
        return Triple(date.dayOfWeek.value, s, e)
    }
}

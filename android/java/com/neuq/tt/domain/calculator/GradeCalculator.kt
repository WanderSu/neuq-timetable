package com.neuq.tt.domain.calculator

import com.neuq.tt.domain.model.Grade

/**
 * 绩点规则，按入学年份区分（学号前四位）：
 * - 2025 级起：东秦教〔2025〕17 号，两级分制不纳入，绩点保留 4 位小数
 * - 2019–2024 级：东秦教〔2019〕16 号，两级分制合格=3、不合格=0，保留 2 位小数
 *
 * 规则来自 `assets/index.html` 的 `gradeRule / gradeNum / twoLevel / gradeExcluded / courseGp`，
 * 这里逐条对齐，不改算法。
 */
object GradeCalculator {

    enum class Rule { NEW_2025, OLD_2019 }

    enum class TwoLevel { PASS, FAIL }

    const val SCALE = 5.0

    private val LEADING_NUMBER = Regex("^[-+]?[0-9]+(?:\\.[0-9]+)?")

    fun ruleFor(sid: String): Rule {
        val year = sid.take(4).toIntOrNull() ?: 0
        return if (year >= 2025) Rule.NEW_2025 else Rule.OLD_2019
    }

    /**
     * 百分制 / 五级制折算成数值；两级分制与无法解析返回 null。
     *
     * 数值按「开头的数字」解析，与旧版 `parseFloat` 一致：`"85分"` 也算 85，
     * 否则一条带单位的原文就会被判成「不参与计算」。
     */
    fun number(raw: String?): Double? {
        val s = (raw ?: "").trim()
        if (s.isEmpty()) return null
        LEADING_NUMBER.find(s)?.let { return it.value.toDoubleOrNull() }
        return when (s) {
            "优秀" -> 95.0
            "良好" -> 85.0
            "中等" -> 75.0
            "及格" -> 65.0
            "不及格" -> 0.0
            else -> null
        }
    }

    fun twoLevel(raw: String?): TwoLevel? {
        val s = (raw ?: "").trim()
        return when {
            Regex("^(合格|通过)$").containsMatchIn(s) -> TwoLevel.PASS
            Regex("^(不合格|不通过)$").containsMatchIn(s) -> TwoLevel.FAIL
            else -> null
        }
    }

    /** 是否剔除：缓考永远剔除；通识选修 / 辅修 / 微专业 / 双学位按规则剔除。 */
    fun excluded(grade: Grade, rule: Rule): Boolean {
        val cat = grade.cat
        val status = grade.status
        if (status.contains("缓考")) return true
        return if (rule == Rule.NEW_2025) {
            if (Regex("通识选修|辅修|微专业|双学位").containsMatchIn(cat)) return true
            if (twoLevel(grade.raw) != null) return true
            number(grade.raw) == null
        } else {
            if (Regex("文化素质|通识|课外实践|辅修|微专业|双学位").containsMatchIn(cat)) return true
            number(grade.raw) == null && twoLevel(grade.raw) == null
        }
    }

    /** 单门绩点：新规则 `X/10-5` 保留 4 位；旧规则两级分制 合格=3/不合格=0，保留 2 位。 */
    fun gp(grade: Grade, rule: Rule): Double? {
        val two = twoLevel(grade.raw)
        val x = number(grade.raw)
        return when (rule) {
            Rule.NEW_2025 -> {
                if (x == null) null
                else round((if (x >= 60) x / 10 - 5 else 0.0), 4)
            }
            Rule.OLD_2019 -> {
                if (two != null) {
                    if (two == TwoLevel.PASS) 3.0 else 0.0
                } else if (x == null) null
                else round((if (x >= 60) x / 10 - 5 else 0.0), 2)
            }
        }
    }

    /**
     * 学分加权汇总。与旧版口径一致：
     * - GPA 只算「未被剔除且有绩点」的课程，按学分加权
     * - 加权平均分只算「有数值分」的课程（两级分制不计入分母）
     */
    fun summary(grades: List<Grade>, rule: Rule): GpaSummary {
        var credits = 0.0
        var gpCredits = 0.0
        var points = 0.0
        var scoreCredits = 0.0
        var scorePoints = 0.0
        var graded = 0
        var excluded = 0
        grades.forEach { g ->
            if (excluded(g, rule)) {
                excluded++
                return@forEach
            }
            val gp = gp(g, rule)
            val num = number(g.raw)
            if (gp == null && num == null) {
                excluded++
                return@forEach
            }
            graded++
            credits += g.credit
            if (gp != null && g.credit > 0) {
                points += g.credit * gp
                gpCredits += g.credit
            }
            if (num != null && g.credit > 0) {
                scorePoints += g.credit * num
                scoreCredits += g.credit
            }
        }
        return GpaSummary(
            credits = round(credits, 1),
            gpa = if (gpCredits > 0) round(points / gpCredits, 2) else null,
            weightedAverage = if (scoreCredits > 0) round(scorePoints / scoreCredits, 1) else null,
            gradedCount = graded,
            excludedCount = excluded,
            scale = SCALE,
        )
    }

    private fun round(value: Double, digits: Int): Double {
        var factor = 1.0
        repeat(digits) { factor *= 10 }
        return Math.round(value * factor) / factor
    }
}

/** GPA 汇总结果；`null` 表示没有可计算的数据。 */
data class GpaSummary(
    val credits: Double,
    val gpa: Double?,
    val weightedAverage: Double?,
    val gradedCount: Int,
    val excludedCount: Int,
    val scale: Double,
)

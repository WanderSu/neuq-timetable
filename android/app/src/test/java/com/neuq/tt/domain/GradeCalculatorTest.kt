package com.neuq.tt.domain

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.calculator.GradeCalculator
import com.neuq.tt.domain.calculator.GradeCalculator.Rule
import com.neuq.tt.domain.calculator.GradeCalculator.TwoLevel
import com.neuq.tt.domain.model.Grade
import org.junit.Test

/**
 * 绩点规则。数值全部对照 `assets/index.html` 的 gradeRule / gradeNum / twoLevel /
 * gradeExcluded / courseGp 逐条抄过来——这是学术计算，不允许「顺手优化」。
 */
class GradeCalculatorTest {

    private fun grade(name: String, raw: String, credit: Double = 3.0, cat: String = "", status: String = "") =
        Grade(id = 0, termId = "2026-1", name = name, credit = credit, raw = raw, cat = cat, status = status)

    @Test
    fun `入学年份决定用哪套办法`() {
        assertThat(GradeCalculator.ruleFor("202511376")).isEqualTo(Rule.NEW_2025)
        assertThat(GradeCalculator.ruleFor("202411376")).isEqualTo(Rule.OLD_2019)
        assertThat(GradeCalculator.ruleFor("201911376")).isEqualTo(Rule.OLD_2019)
        assertThat(GradeCalculator.ruleFor("")).isEqualTo(Rule.OLD_2019)
    }

    @Test
    fun `百分制与五级制折算成数值 两级分制不算数值`() {
        assertThat(GradeCalculator.number("85")).isEqualTo(85.0)
        assertThat(GradeCalculator.number("优秀")).isEqualTo(95.0)
        assertThat(GradeCalculator.number("不及格")).isEqualTo(0.0)
        assertThat(GradeCalculator.number("合格")).isNull()
        assertThat(GradeCalculator.number("")).isNull()
        /* 旧版用 parseFloat，带单位的原文也取开头数字 */
        assertThat(GradeCalculator.number("85分")).isEqualTo(85.0)
        assertThat(GradeCalculator.twoLevel("合格")).isEqualTo(TwoLevel.PASS)
        assertThat(GradeCalculator.twoLevel("不合格")).isEqualTo(TwoLevel.FAIL)
        assertThat(GradeCalculator.twoLevel("良好")).isNull()
    }

    @Test
    fun `新办法绩点 X div 10 减 5 保留四位小数`() {
        assertThat(GradeCalculator.gp(grade("a", "85"), Rule.NEW_2025)).isEqualTo(3.5)
        assertThat(GradeCalculator.gp(grade("b", "95"), Rule.NEW_2025)).isEqualTo(4.5)
        assertThat(GradeCalculator.gp(grade("c", "59"), Rule.NEW_2025)).isEqualTo(0.0)
        assertThat(GradeCalculator.gp(grade("d", "合格"), Rule.NEW_2025)).isNull()
    }

    @Test
    fun `旧办法两级分制合格记 3 分 不合格记 0 分`() {
        assertThat(GradeCalculator.gp(grade("a", "合格"), Rule.OLD_2019)).isEqualTo(3.0)
        assertThat(GradeCalculator.gp(grade("b", "不合格"), Rule.OLD_2019)).isEqualTo(0.0)
        assertThat(GradeCalculator.gp(grade("c", "85"), Rule.OLD_2019)).isEqualTo(3.5)
    }

    @Test
    fun `缓考永远剔除 通识选修与两级分制按新办法剔除`() {
        val rule = Rule.NEW_2025
        assertThat(GradeCalculator.excluded(grade("a", "85", status = "缓考"), rule)).isTrue()
        assertThat(GradeCalculator.excluded(grade("b", "85", cat = "通识选修"), rule)).isTrue()
        assertThat(GradeCalculator.excluded(grade("c", "合格"), rule)).isTrue()
        assertThat(GradeCalculator.excluded(grade("d", "85"), rule)).isFalse()
    }

    @Test
    fun `旧办法只剔除文化素质类与辅修双学位 两级分制仍计入`() {
        val rule = Rule.OLD_2019
        assertThat(GradeCalculator.excluded(grade("a", "85", cat = "文化素质选修"), rule)).isTrue()
        assertThat(GradeCalculator.excluded(grade("b", "85", cat = "课外实践"), rule)).isTrue()
        assertThat(GradeCalculator.excluded(grade("c", "85", cat = "学科基础课"), rule)).isFalse()
        assertThat(GradeCalculator.excluded(grade("d", "合格"), rule)).isFalse()
    }

    @Test
    fun `旧办法汇总 两级分制计入 GPA 但不进加权平均分`() {
        val rows = listOf(
            grade("高数", "95", credit = 3.0),
            grade("体育", "合格", credit = 1.0),
            grade("英语", "良好", credit = 4.0),
        )
        val summary = GradeCalculator.summary(rows, Rule.OLD_2019)
        assertThat(summary.credits).isEqualTo(8.0)
        assertThat(summary.gpa).isEqualTo(3.81)          // 30.5 / 8
        assertThat(summary.weightedAverage).isEqualTo(89.3)  // (3*95 + 4*85) / 7
        assertThat(summary.gradedCount).isEqualTo(3)
        assertThat(summary.excludedCount).isEqualTo(0)
    }

    @Test
    fun `新办法汇总 合格被剔除 学分与绩点只算剩下的`() {
        val rows = listOf(
            grade("高数", "95", credit = 3.0),
            grade("体育", "合格", credit = 1.0),
            grade("英语", "良好", credit = 4.0),
        )
        val summary = GradeCalculator.summary(rows, Rule.NEW_2025)
        assertThat(summary.credits).isEqualTo(7.0)
        assertThat(summary.gpa).isEqualTo(3.93)          // 27.5 / 7
        assertThat(summary.gradedCount).isEqualTo(2)
        assertThat(summary.excludedCount).isEqualTo(1)
    }

    @Test
    fun `没有可计算的成绩时 GPA 为空`() {
        val summary = GradeCalculator.summary(listOf(grade("体育", "合格")), Rule.NEW_2025)
        assertThat(summary.gpa).isNull()
        assertThat(summary.weightedAverage).isNull()
        assertThat(summary.gradedCount).isEqualTo(0)
    }
}

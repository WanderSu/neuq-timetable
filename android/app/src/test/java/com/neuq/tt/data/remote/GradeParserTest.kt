package com.neuq.tt.data.remote

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class GradeParserTest {

    private fun row(vararg cells: String): String =
        "<tr>" + cells.joinToString("") { "<td>$it</td>" } + "</tr>"

    private fun table(vararg rows: String): String = "<table><tr><td>成绩</td></tr>${rows.joinToString("")}</table>"

    private val valid = row(
        "1",
        "2024-2025学年 第一学期",
        "MATH101",
        "01",
        "高等数学(上)",
        "必修",
        "考试",
        "4.0",
        "92",
        "93",
        "4.3",
        "正常",
    )

    @Test
    fun `按固定列序解析成绩行`() {
        val grades = GradeParser.parse(table(valid))

        assertThat(grades).hasSize(1)
        val grade = grades.single()
        assertThat(grade.termName).isEqualTo("2024-2025学年 第一学期")
        assertThat(grade.code).isEqualTo("MATH101")
        assertThat(grade.name).isEqualTo("高等数学(上)")
        assertThat(grade.category).isEqualTo("必修")
        assertThat(grade.credit).isEqualTo(4.0)
        assertThat(grade.score).isEqualTo("92")
        assertThat(grade.finalScore).isEqualTo("93")
        assertThat(grade.raw).isEqualTo("93")
        assertThat(grade.officialGp).isEqualTo("4.3")
        assertThat(grade.status).isEqualTo("正常")
    }

    @Test
    fun `最终分为空时原始分作为 raw`() {
        val grade = GradeParser.parse(table(
            row("1", "2024-2025学年 第一学期", "PHYS101", "01", "大学物理", "必修", "", "3.0", "85", "", "", ""),
        )).single()

        assertThat(grade.raw).isEqualTo("85")
        assertThat(grade.status).isEmpty()
    }

    @Test
    fun `标签与 nbsp 清洗保持旧版行为`() {
        val grade = GradeParser.parse(table(
            row("1", "2024-2025学年 第一学期", "C101", "01", "<b>程序设计</b>", "选修", "", "2.0", "&nbsp;", "88", "3.8", "正常"),
        )).single()

        assertThat(grade.name).isEqualTo("程序设计")
        assertThat(grade.credit).isEqualTo(2.0)
        assertThat(grade.raw).isEqualTo("88")
    }

    @Test
    fun `学分为空或非数字按旧版 parseFloat 兜底为零`() {
        val grades = GradeParser.parse(table(
            row("1", "2024-2025学年 第一学期", "A", "01", "课程A", "选修", "", "", "70", "", "", "正常"),
            row("2", "2024-2025学年 第一学期", "B", "01", "课程B", "选修", "", "2.5学分", "80", "", "", "正常"),
        ))

        assertThat(grades[0].credit).isEqualTo(0.0)
        assertThat(grades[1].credit).isEqualTo(2.5)
    }

    @Test
    fun `不足 11 列或学期列不匹配的行跳过`() {
        val html = table(
            row("1", "2024-2025学年 第一学期", "A", "01", "课程A", "必修", "", "2.0", "80", ""),
            row("2", "无学期", "B", "01", "课程B", "必修", "", "2.0", "80", "", "", "正常"),
            valid,
        )

        assertThat(GradeParser.parse(html)).hasSize(1)
    }

    @Test
    fun `空表格返回空列表`() {
        assertThat(GradeParser.parse("<table><tr><td>暂无成绩</td></tr></table>")).isEmpty()
    }

    @Test
    fun `没有表格视为结构异常`() {
        val error = assertThrows(AcademicParseException::class.java) {
            GradeParser.parse("<div>成绩</div>")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.PROTOCOL_CHANGED)
    }

    @Test
    fun `CAS 登录页抛出 LOGIN_PAGE`() {
        val html = table(valid).replace(
            "</table>",
            "</table><input id=\"pwdDefaultEncryptSalt\" value=\"salt\" />",
        )

        val error = assertThrows(AcademicParseException::class.java) {
            GradeParser.parse(html)
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.LOGIN_PAGE)
    }

    @Test
    fun `限流文案抛出 RATE_LIMITED`() {
        val error = assertThrows(AcademicParseException::class.java) {
            GradeParser.parse("<table></table>请不要过快点击")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.RATE_LIMITED)
    }

    @Test
    fun `官方绩点保留原文并可转成 Grade`() {
        val grade = GradeParser.parse(table(valid)).single().toGrade("2024-2025-1")

        assertThat(grade.termId).isEqualTo("2024-2025-1")
        assertThat(grade.raw).isEqualTo("93")
        assertThat(grade.gpRounded).isEqualTo(4.3)
    }
}

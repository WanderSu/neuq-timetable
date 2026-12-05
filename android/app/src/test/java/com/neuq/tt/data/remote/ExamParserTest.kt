package com.neuq.tt.data.remote

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class ExamParserTest {

    private val examHtml = """
        <table><thead><tr><td>课程名称</td><td>考试日期</td><td>考试时间</td></tr></thead><tbody>
        <tr><td>MATH101</td><td>高等数学(上)</td><td>期末考试</td><td>2026-12-15</td>
        <td>09:00~11:00</td><td>A301</td><td>12</td><td>正常</td><td></td></tr>
        <tr><td>PHYS101</td><td>大学物理(上)</td><td>期末考试</td><td>2026-12-18</td>
        <td>14：00-16：00</td><td>地点未安排</td><td></td><td>正常</td><td></td></tr>
        </tbody></table>
    """.trimIndent()

    @Test
    fun `日期时段教室与未安排地点`() {
        val exams = ExamParser.parseTable(examHtml, "2024-2025-1")

        assertThat(exams).hasSize(2)
        assertThat(exams[0].date).isEqualTo("2026-12-15")
        assertThat(exams[0].start).isEqualTo("09:00")
        assertThat(exams[0].end).isEqualTo("11:00")
        assertThat(exams[0].room).isEqualTo("A301")
        assertThat(exams[0].note).contains("座位 12")
        assertThat(exams[1].room).isEmpty()
        assertThat(exams[1].start).isEqualTo("14:00")
        assertThat(exams[1].note).contains("地点未安排")
        assertThat(exams[0].termId).isEqualTo("2024-2025-1")
        assertThat(exams[0].src).isEqualTo("jw")
    }

    @Test
    fun `8 点 5 分补零到 08 点 05 分`() {
        val html = examHtml.replace("09:00~11:00", "8:05~9:30")

        val exam = ExamParser.parseTable(html, "t").first()

        assertThat(exam.start).isEqualTo("08:05")
        assertThat(exam.end).isEqualTo("09:30")
    }

    @Test
    fun `考试批次解析与期末优先选择`() {
        val html = """
            <select name="examBatch.id">
              <option value="b1">2026-2027学年 秋季学期 期末</option>
              <option value="b2">2025-2026学年 秋季学期 期末</option>
            </select>
        """.trimIndent()

        val batches = ExamParser.parseBatches(html)
        val picked = ExamParser.pickBatch(batches, "2025-2026学年 秋季学期")

        assertThat(batches.map { it.id }).containsExactly("b1", "b2")
        assertThat(picked?.id).isEqualTo("b2")
    }

    @Test
    fun `没有当前学年时选任意期末再退第一个`() {
        val batches = listOf(
            ExamBatch("1", "2024-2025学年 补考"),
            ExamBatch("2", "2025-2026学年 期末"),
            ExamBatch("3", "2026-2027学年 期末"),
        )

        assertThat(ExamParser.pickBatch(batches, "2023-2024学年 秋季学期")?.id).isEqualTo("2")
        assertThat(ExamParser.pickBatch(listOf(ExamBatch("1", "补考")), "2024-2025学年 秋季学期")?.id)
            .isEqualTo("1")
        assertThat(ExamParser.pickBatch(emptyList(), "2024-2025学年 秋季学期")).isNull()
    }

    @Test
    fun `解析考试表时 CAS 登录页抛出 LOGIN_PAGE`() {
        val html = examHtml + """<input id="pwdDefaultEncryptSalt" value="salt" />"""

        val error = assertThrows(AcademicParseException::class.java) {
            ExamParser.parseTable(html, "t")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.LOGIN_PAGE)
    }

    @Test
    fun `解析考试批次时 CAS 登录页抛出 LOGIN_PAGE`() {
        val html = """
            <select name="examBatch.id">
              <option value="b1">2025-2026学年 秋季学期 期末</option>
            </select>
            <input id="pwdDefaultEncryptSalt" value="salt" />
        """.trimIndent()

        val error = assertThrows(AcademicParseException::class.java) {
            ExamParser.parseBatches(html)
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.LOGIN_PAGE)
    }

    @Test
    fun `找不到考试表返回空`() {
        assertThat(ExamParser.parseTable("<table><tr><td>成绩</td></tr></table>", "t")).isEmpty()
    }

    @Test
    fun `有考试表头但没有表视为异常`() {
        val error = assertThrows(AcademicParseException::class.java) {
            ExamParser.parseTable("<div>考试日期 课程名称</div>", "t")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.PROTOCOL_CHANGED)
    }

    @Test
    fun `没有 tbody 的考试表视为异常`() {
        val error = assertThrows(AcademicParseException::class.java) {
            ExamParser.parseTable("<table><tr><td>考试日期</td><td>课程名称</td></tr></table>", "t")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.PROTOCOL_CHANGED)
    }

    @Test
    fun `刚好 8 列时不读取不存在的备注列`() {
        val html = """
            <table><thead><tr><td>考试日期</td><td>课程名称</td></tr></thead><tbody>
            <tr><td>C101</td><td>课程</td><td>考试</td><td>2026-12-20</td>
            <td>08:00~09:00</td><td>A101</td><td></td><td>正常</td></tr>
            </tbody></table>
        """.trimIndent()

        val exam = ExamParser.parseTable(html, "t").single()

        assertThat(exam.note).isEmpty()
        assertThat(exam.room).isEqualTo("A101")
    }

    @Test
    fun `个别行缺名称或日期只跳过该行`() {
        val html = examHtml.replace(
            "<tr><td>PHYS101</td><td>大学物理(上)</td><td>期末考试</td><td>2026-12-18</td>",
            "<tr><td>PHYS101</td><td></td><td>期末考试</td><td>2026-12-18</td>",
        )

        assertThat(ExamParser.parseTable(html, "t")).hasSize(1)
    }

    @Test
    fun `所有候选行都无法解析时报结构异常`() {
        val html = examHtml
            .replace("<td>09:00~11:00</td><td>A301</td><td>12</td><td>正常</td><td></td>", "<td>时间待定</td><td>A301</td><td>12</td><td>正常</td><td></td>")
            .replace("<td>14：00-16：00</td><td>地点未安排</td><td></td><td>正常</td><td></td>", "<td></td><td>地点未安排</td><td></td><td>正常</td><td></td>")

        val error = assertThrows(AcademicParseException::class.java) {
            ExamParser.parseTable(html, "t")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.PROTOCOL_CHANGED)
    }

    @Test
    fun `名称中的实体展开`() {
        val html = examHtml.replace("高等数学(上)", "高等数学&amp;上")

        assertThat(ExamParser.parseTable(html, "t").first().name).isEqualTo("高等数学&上")
    }

    @Test
    fun `限流文案抛出 RATE_LIMITED`() {
        val error = assertThrows(AcademicParseException::class.java) {
            ExamParser.parseTable("<div>请不要过快点击</div>", "t")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.RATE_LIMITED)
    }
}

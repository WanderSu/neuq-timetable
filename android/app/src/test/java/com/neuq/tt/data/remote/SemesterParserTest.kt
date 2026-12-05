package com.neuq.tt.data.remote

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.model.Semester
import org.junit.Assert.assertThrows
import org.junit.Test

class SemesterParserTest {

    @Test
    fun `只保留学年加秋春的选项`() {
        val html = """
            <select name="semester.id">
              <option value="202402">2024-2025学年 秋季学期</option>
              <option value="202501">2025-2026学年 春季学期</option>
              <option value="bad">2024-2025学年 第一学期</option>
              <option value="x">请选择</option>
            </select>
        """.trimIndent()

        val list = SemesterParser.parse(html)

        assertThat(list).hasSize(2)
        assertThat(list[0]).isEqualTo(Semester("202402", "2024-2025学年 秋季学期"))
        assertThat(list[1]).isEqualTo(Semester("202501", "2025-2026学年 春季学期"))
    }

    @Test
    fun `属性顺序与单引号也能解析`() {
        val html = """<option data-x='1' value='202401'>2024-2025学年 秋季学期</option>"""

        val list = SemesterParser.parse(html)

        assertThat(list.single().id).isEqualTo("202401")
    }

    @Test
    fun `当前学期按学年和秋春精确匹配`() {
        val list = listOf(
            Semester("1", "2024-2025学年 秋季学期"),
            Semester("2", "2024-2025学年 春季学期"),
            Semester("3", "2025-2026学年 秋季学期"),
        )

        assertThat(SemesterParser.pickCurrent(list, "2024-2025学年春季学期")).isEqualTo(list[1])
        assertThat(SemesterParser.pickCurrent(list, "2025-2026学年秋季学期")).isEqualTo(list[2])
    }

    @Test
    fun `没有精确匹配时返回 null 而不是第一个`() {
        val list = listOf(Semester("1", "2024-2025学年 秋季学期"))

        assertThat(SemesterParser.pickCurrent(list, "2023-2024学年春季学期")).isNull()
        assertThat(SemesterParser.pickCurrent(emptyList(), "2024-2025学年秋季学期")).isNull()
    }

    @Test
    fun `空下拉返回空列表`() {
        assertThat(SemesterParser.parse("<select name='semester.id'></select>")).isEmpty()
    }

    @Test
    fun `没有下拉结构视为页面异常`() {
        val error = assertThrows(AcademicParseException::class.java) {
            SemesterParser.parse("<div>暂无学期</div>")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.PROTOCOL_CHANGED)
    }

    @Test
    fun `CAS 登录页抛出 LOGIN_PAGE`() {
        val html = """
            <select name="semester.id">
              <option value="1">2024-2025学年 秋季学期</option>
            </select>
            <input id="pwdDefaultEncryptSalt" value="salt" />
        """.trimIndent()

        val error = assertThrows(AcademicParseException::class.java) {
            SemesterParser.parse(html)
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.LOGIN_PAGE)
        assertThat(error.message).doesNotContain("2024-2025")
    }

    @Test
    fun `限流文案抛出 RATE_LIMITED`() {
        val error = assertThrows(AcademicParseException::class.java) {
            SemesterParser.parse("<option value='1'>2024-2025 秋</option><div>请不要过快点击</div>")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.RATE_LIMITED)
    }

    @Test
    fun `选项文本中的 HTML 实体展开`() {
        val html = """<option value="1">2024-2025学年 秋季学期&amp;补</option>"""

        assertThat(SemesterParser.parse(html).single().name)
            .isEqualTo("2024-2025学年 秋季学期&补")
    }
}

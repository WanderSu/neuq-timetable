package com.neuq.tt.data.remote

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class HomeParserTest {

    @Test
    fun `解析首页块内的学期、周次、姓名与学号`() {
        val html = """
            <div class="user">张三 (20230001)</div>
            <h6 id="teach-week">2024-2025学年 第二学期 <span>12</span></h6>
        """.trimIndent()

        val info = HomeParser.parse(html)

        assertThat(info.termName).isEqualTo("2024-2025学年第二学期")
        assertThat(info.week).isEqualTo(12)
        assertThat(info.studentName).isEqualTo("张三")
        assertThat(info.studentId).isEqualTo("20230001")
    }

    @Test
    fun `块内没有学期和周次时退回全局`() {
        val html = """
            <h6 id='teach-week'></h6>
            <div>2025-2026学年 第一学期</div>
            <div>当前是 7 教学周</div>
        """.trimIndent()

        val info = HomeParser.parse(html)

        assertThat(info.termName).isEqualTo("2025-2026学年第一学期")
        assertThat(info.week).isEqualTo(7)
    }

    @Test
    fun `姓名和学号可以缺失但学期与周次不能`() {
        val html = """
            <h6 id="teach-week">2024-2025学年 第一学期 <span>3</span></h6>
        """.trimIndent()

        val info = HomeParser.parse(html)

        assertThat(info.studentName).isEmpty()
        assertThat(info.studentId).isEmpty()
    }

    @Test
    fun `CAS 登录页抛出 LOGIN_PAGE`() {
        val html = """<input id="pwdDefaultEncryptSalt" value="salt" />"""

        val error = assertThrows(AcademicParseException::class.java) {
            HomeParser.parse(html)
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.LOGIN_PAGE)
    }

    @Test
    fun `URL 落在 authserver 登录路径也抛出 LOGIN_PAGE`() {
        val html = """<h6 id="teach-week">2024-2025学年 第一学期 <span>3</span></h6>"""

        val error = assertThrows(AcademicParseException::class.java) {
            HomeParser.parse(html, url = "https://eams.example/authserver/login")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.LOGIN_PAGE)
    }

    @Test
    fun `缺少教学周抛出 PROTOCOL_CHANGED 而不是返回 0`() {
        val html = """<h6 id="teach-week">2024-2025学年 第一学期</h6>"""

        val error = assertThrows(AcademicParseException::class.java) {
            HomeParser.parse(html)
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.PROTOCOL_CHANGED)
    }

    @Test
    fun `全局兜底但缺少 teach-week 标记视为结构异常`() {
        val html = """<div>2024-2025学年 第一学期</div><div>7 教学周</div>"""

        val error = assertThrows(AcademicParseException::class.java) {
            HomeParser.parse(html)
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.PROTOCOL_CHANGED)
    }
}

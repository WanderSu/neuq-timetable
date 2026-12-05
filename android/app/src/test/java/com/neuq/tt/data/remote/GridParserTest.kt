package com.neuq.tt.data.remote

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class GridParserTest {

    private val grid = """
        <script>
        var courseName = '高等数学(上)';
        var teachers = [{name:"王立新",id:"1001"}];
        var actTeachers = [{name:"王立新"}];
        new TaskActivity("高等数学(上)", +"(MATH101)", "A301(学校本部)", "1111111111111111111111",
           index = 0*unitCount+0, index = 0*unitCount+1);
        </script>
    """.trimIndent()

    @Test
    fun `课程名代码教室校区星期节次周次`() {
        val course = GridParser.parse(grid).single()

        assertThat(course.name).isEqualTo("高等数学(上)")
        assertThat(course.code).isEqualTo("MATH101")
        assertThat(course.place).isEqualTo("A301")
        assertThat(course.campus).isEqualTo("学校本部")
        assertThat(course.day).isEqualTo(1)
        assertThat(course.startSlot).isEqualTo(1)
        assertThat(course.span).isEqualTo(2)
        assertThat(course.weeks.take(3)).containsExactly(1, 2, 3)
        assertThat(course.teacher).isEqualTo("王立新")
    }

    @Test
    fun `同一天两个 index 合成 span 并按 0 基星期加一`() {
        val html = grid.replace(
            "index = 0*unitCount+0, index = 0*unitCount+1",
            "index = 3*unitCount+4, index = 3*unitCount+5",
        )

        val course = GridParser.parse(html).single()

        assertThat(course.day).isEqualTo(4)
        assertThat(course.startSlot).isEqualTo(5)
        assertThat(course.span).isEqualTo(2)
    }

    @Test
    fun `没有 index 或没有周次的记录不产出`() {
        assertThat(GridParser.parse("<script>var courseName='X';new TaskActivity('X')</script>")).isEmpty()
    }

    @Test
    fun `actTeachers 优先于教师池`() {
        val html = grid.replace(
            """var teachers = [{name:"王立新",id:"1001"}];""",
            """var teachers = [{name:"王立新"},{name:"于驰"}];""",
        )

        assertThat(GridParser.parse(html).single().teacher).isEqualTo("王立新")
    }

    @Test
    fun `teachers 索引引用覆盖 actTeachers`() {
        val html = grid.replace(
            """var teachers = [{name:"王立新",id:"1001"}];""",
            """var teachers = [{name:"王立新"},{name:"于驰"}];""",
        ).replace(
            "index = 0*unitCount+0, index = 0*unitCount+1",
            "index = 0*unitCount+0, index = 0*unitCount+1, teachers[1]",
        )

        assertThat(GridParser.parse(html).single().teacher).isEqualTo("于驰")
    }

    @Test
    fun `title 详情按代码教室周次重叠校正教师`() {
        val html = """
            <script>
            var courseName = '数据结构';
            var teachers = [{name:"张伟"},{name:"刘芳"}];
            var actTeachers = [{name:"张伟"}];
            new TaskActivity("数据结构", +"(202301)", "信息楼机房3(新校区)", "1111111111111111111111",
               index = 2*unitCount+3);
            </script>
            <div title="数据结构(202301) (刘芳)
            (3-14,信息楼机房3(新校区))"></div>
        """.trimIndent()

        val course = GridParser.parse(html).single()

        assertThat(course.teacher).isEqualTo("刘芳")
        assertThat(course.place).isEqualTo("信息楼机房3")
        assertThat(course.campus).isEqualTo("新校区")
        assertThat(course.day).isEqualTo(3)
        assertThat(course.startSlot).isEqualTo(4)
    }

    @Test
    fun `停课记录扣除重叠正常课的周次并借用教室`() {
        val html = """
            <script>
            var courseName = '大学物理';
            var teachers = [{name:"李老师"}];
            new TaskActivity("大学物理", +"(PHYS101)", "B201(学校本部)", "1111111110000000000000",
               index = 0*unitCount+0, index = 0*unitCount+1);
            new TaskActivity("大学物理", +"(PHYS101)", "停课(学校本部)", "0001100000000000000000",
               index = 0*unitCount+0, index = 0*unitCount+1);
            </script>
        """.trimIndent()

        val list = GridParser.parse(html)

        assertThat(list).hasSize(2)
        assertThat(list[0].cancelled).isFalse()
        assertThat(list[0].weeks).containsExactly(1, 2, 5, 6, 7, 8)
        assertThat(list[1].cancelled).isTrue()
        assertThat(list[1].weeks).containsExactly(3, 4)
        assertThat(list[1].place).isEqualTo("B201")
    }

    @Test
    fun `停课覆盖全部周次时正常课被删除`() {
        val html = """
            <script>
            var courseName = '体育';
            new TaskActivity("体育", +"(PE101)", "操场(学校本部)", "0110000000000000000000",
               index = 0*unitCount+0);
            new TaskActivity("体育", +"(PE101)", "停课(学校本部)", "0110000000000000000000",
               index = 0*unitCount+0);
            </script>
        """.trimIndent()

        val list = GridParser.parse(html)

        assertThat(list).hasSize(1)
        assertThat(list.single().cancelled).isTrue()
    }

    @Test
    fun `重复课次不在这里合并`() {
        val html = """
            <script>
            var courseName = '英语';
            var teachers = [{name:"Amy"}];
            new TaskActivity("英语", +"(ENG101)", "C101(学校本部)", "1111000000000000000000",
               index = 0*unitCount+0);
            new TaskActivity("英语", +"(ENG101)", "C101(学校本部)", "1111000000000000000000",
               index = 2*unitCount+0);
            </script>
        """.trimIndent()

        assertThat(GridParser.parse(html)).hasSize(2)
    }

    @Test
    fun `解析课表页 ids`() {
        val html = """addInput(form,"ids","20230001");addInput(form,"ids","20230101");"""

        val ids = GridParser.parseStudentIds(html)

        assertThat(ids.studentId).isEqualTo("20230001")
        assertThat(ids.classId).isEqualTo("20230101")
    }

    @Test
    fun `解析课表时 CAS 登录页抛出 LOGIN_PAGE`() {
        val html = grid + """<input id="pwdDefaultEncryptSalt" value="salt" />"""

        val error = assertThrows(AcademicParseException::class.java) {
            GridParser.parse(html)
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.LOGIN_PAGE)
    }

    @Test
    fun `解析课表 ids 时 CAS 登录页抛出 LOGIN_PAGE`() {
        val html = """
            addInput(form,"ids","20230001");
            addInput(form,"ids","20230101");
            <input id="pwdDefaultEncryptSalt" value="salt" />
        """.trimIndent()

        val error = assertThrows(AcademicParseException::class.java) {
            GridParser.parseStudentIds(html)
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.LOGIN_PAGE)
    }

    @Test
    fun `没有 ids 视为页面异常`() {
        val error = assertThrows(AcademicParseException::class.java) {
            GridParser.parseStudentIds("<div>课表</div>")
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.PROTOCOL_CHANGED)
    }

    @Test
    fun `节次越界抛出异常`() {
        val html = grid.replace("index = 0*unitCount+0, index = 0*unitCount+1", "index = 7*unitCount+0")

        val error = assertThrows(AcademicParseException::class.java) {
            GridParser.parse(html)
        }

        assertThat(error.kind).isEqualTo(ParseErrorKind.PROTOCOL_CHANGED)
    }
}

package com.neuq.tt.data.remote

import com.google.common.truth.Truth.assertThat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/**
 * 旧版 JS 与 Kotlin 的同输入对拍。
 *
 * 直接调用仓库现有 `android/assets/js/parse.js`，用 Node 输出旧对象，再逐字段比较。
 * Node 不可用时跳过；本机与 CI 的 JS 测试都依赖 Node，正常路径会实际执行。
 */
class ParserParityTest {

    private lateinit var repoRoot: File

    @Before
    fun setUp() {
        repoRoot = findRepoRoot()
        assumeTrue("需要 node 才能执行旧版 JS 对拍", nodeAvailable())
    }

    @Test
    fun `课表解析与旧版 parseGrid 对拍`() {
        val html = """
            <script>
            var courseName = '数据结构';
            var teachers = [{name:"张伟"},{name:"刘芳"}];
            var actTeachers = [{name:"张伟"}];
            new TaskActivity("数据结构", +"(202301)", "信息楼机房3(新校区)", "1111111111111111111111",
               index = 2*unitCount+3);
            var courseName = '大学物理';
            var teachers = [{name:"李老师"}];
            new TaskActivity("大学物理", +"(PHYS101)", "B201(学校本部)", "1111111100000000000000",
               index = 0*unitCount+0, index = 0*unitCount+1);
            new TaskActivity("大学物理", +"(PHYS101)", "停课(学校本部)", "0011000000000000000000",
               index = 0*unitCount+0, index = 0*unitCount+1);
            </script>
            <div title="数据结构(202301) (刘芳)
            (3-14,信息楼机房3(新校区))"></div>
        """.trimIndent()

        val expected = JSONArray(nodeParse("parseGrid", html))
        val actual = GridParser.parse(html)

        assertThat(actual).hasSize(expected.length())
        expected.forEachIndexed { index, item ->
            val old = item as JSONObject
            val course = actual[index]
            assertThat(course.name).isEqualTo(old.getString("name"))
            assertThat(course.code).isEqualTo(old.getString("code"))
            assertThat(course.teacher).isEqualTo(old.getString("teacher"))
            assertThat(course.place).isEqualTo(old.getString("place"))
            assertThat(course.campus).isEqualTo(old.getString("campus"))
            assertThat(course.day).isEqualTo(old.getInt("day"))
            assertThat(course.startSlot).isEqualTo(old.getInt("start"))
            assertThat(course.span).isEqualTo(old.getInt("span"))
            assertThat(course.weeks.sorted()).isEqualTo(old.getJSONArray("weeks").toIntList())
            assertThat(course.cancelled).isEqualTo(old.getBoolean("cancelled"))
        }
    }

    @Test
    fun `考试表解析与旧版 parseExamTable 对拍`() {
        val html = """
            <table><thead><tr><td>课程名称</td><td>考试日期</td><td>考试时间</td></tr></thead><tbody>
            <tr><td>MATH101</td><td>高等数学(上)</td><td>期末考试</td><td>2026-12-15</td>
            <td>09:00~11:00</td><td>A301</td><td>12</td><td>正常</td><td></td></tr>
            <tr><td>PHYS101</td><td>大学物理(上)</td><td>期末考试</td><td>2026-12-18</td>
            <td>14：00-16：00</td><td>地点未安排</td><td></td><td>正常</td><td></td></tr>
            </tbody></table>
        """.trimIndent()

        val expected = JSONArray(nodeParse("parseExamTable", html))
        val actual = ExamParser.parseTable(html, "t")

        assertThat(actual).hasSize(expected.length())
        expected.forEachIndexed { index, item ->
            val old = item as JSONObject
            val exam = actual[index]
            assertThat(exam.id).isEqualTo(old.getString("id"))
            assertThat(exam.name).isEqualTo(old.getString("name"))
            assertThat(exam.date).isEqualTo(old.getString("date"))
            assertThat(exam.start).isEqualTo(old.getString("start"))
            assertThat(exam.end).isEqualTo(old.getString("end"))
            assertThat(exam.room).isEqualTo(old.getString("room"))
            assertThat(exam.type).isEqualTo(old.getString("type"))
            assertThat(exam.note).isEqualTo(old.getString("note"))
            assertThat(exam.src).isEqualTo(old.getString("src"))
        }
    }

    private fun nodeParse(function: String, html: String): String {
        val script = Files.createTempFile("neuq-parity-", ".js")
        val fixture = Files.createTempFile("neuq-parity-", ".html")
        try {
            Files.write(
                script,
                """
                const P = require(process.argv[2]);
                const fs = require('fs');
                const html = fs.readFileSync(process.argv[3], 'utf8');
                process.stdout.write(JSON.stringify(P.$function(html)));
                """.trimIndent().toByteArray(StandardCharsets.UTF_8),
            )
            Files.write(fixture, html.toByteArray(StandardCharsets.UTF_8))
            val process = ProcessBuilder(
                "node",
                script.toString(),
                repoRoot.resolve("android/assets/js/parse.js").toString(),
                fixture.toString(),
            ).redirectErrorStream(true).start()
            val output = process.inputStream.readBytes().toString(StandardCharsets.UTF_8)
            val code = process.waitFor()
            check(code == 0) { "旧版解析脚本执行失败（exit=$code）：$output" }
            return output
        } finally {
            Files.deleteIfExists(script)
            Files.deleteIfExists(fixture)
        }
    }

    private fun JSONArray.toIntList(): List<Int> =
        (0 until length()).map { getInt(it) }

    private fun findRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (current.resolve("android/assets/js/parse.js").isFile) return current
            dir = current.parentFile
        }
        error("找不到仓库根目录（android/assets/js/parse.js）")
    }

    private fun nodeAvailable(): Boolean = try {
        val process = ProcessBuilder("node", "--version").redirectErrorStream(true).start()
        process.waitFor() == 0
    } catch (e: Exception) {
        false
    }
}

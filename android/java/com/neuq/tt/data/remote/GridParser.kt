package com.neuq.tt.data.remote

import com.neuq.tt.domain.calculator.Weeks
import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.StudentIds

/**
 * 课表页解析。
 *
 * 旧版 `parseGrid` 的语义全部保留：
 * - 每个 `new TaskActivity(...)` 是一条课次，不在这里按 `name|code` 合并；
 * - 周次取 20 位以上 0/1 mask，从索引 1 开始；
 * - 停课记录扣掉同课程、同一天、节次重叠的正常课周次，正常课扣空则删除；
 * - 网格 title 里的「课程(代码) (教师) / (周次,教室(校区))」按代码/课程名、
 *   教室与周次重叠校正教师。
 */
object GridParser {

    private val TASK = Regex("""new\s+TaskActivity\s*\(""")
    private val COURSE_NAME = Regex("""var\s+courseName\s*=\s*['"]([^'"]*)['"]""")
    private val TEACHERS_BLOCK = Regex("""var\s+teachers\s*=\s*(\[[\s\S]*?\])\s*;""")
    private val ACT_TEACHERS_BLOCK = Regex("""var\s+actTeachers\s*=\s*(\[[\s\S]*?\])\s*;""")
    private val TEACHER_RECORD = Regex("""\{[^{}]*\}""")
    private val TEACHER_NAME = Regex("""name\s*:\s*["']([^"']+)["']""")
    private val CODE_PRIMARY = Regex("\\+\"\\(([^)]+)\\)\"")
    private val CODE_FALLBACK = Regex("\"([^\"]*)\"\\)")
    private val PLACE = Regex("\"([^\"]*\\((?:学校本部|新校区|北戴河校区)\\))\"")
    private val MASK = Regex("\"([01]{20,})\"")
    private val INDEX = Regex("""index\s*=\s*(\d+)\*unitCount\+(\d+)""")
    private val TEACHER_REF = Regex("""teachers\[(\d+)\]""")
    private val CAMPUS = Regex("""\((学校本部|新校区|北戴河校区)\)""")
    private val IDS = Regex("""addInput\s*\(\s*form\s*,\s*["']ids["']\s*,\s*["'](\d+)["']\s*\)""")

    private val TITLE_ATTR = Regex("\\b(?:title|data-title|original-title)=\"([^\"]*)\"")
    private val TITLE_CODE = Regex("""\([0-9]{6,}(?:\.[0-9]+)?\)""")
    private val BR = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val SCRIPT = Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
    private val STYLE = Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE)
    private val VISIBLE_TAG = Regex("""<[^>]+>""")
    private val HEAD = Regex("""^(.+?)\s*\(([0-9]{6,}(?:\.[0-9]+)?)\)\s*\(([^()]+)\)\s*$""")
    private val TAIL = Regex("""^\(([0-9][0-9\-~－,，、单双\s]*)\s*,\s*(.*)$""")
    private val PLACE_WITH_CAMPUS = Regex("""^(.+?\((学校本部|新校区|北戴河校区)\))\)?$""")
    private val TRAILING_PAREN = Regex("""\)+$""")
    private val RN_CHARS = Regex("""[()（）\s]""")
    private val RN_CAMPUS = Regex("""学校本部|新校区|北戴河校区""")
    private val NM_PAREN = Regex("""[（(][^)）]*[)）]""")

    fun parse(body: String): List<Course> {
        HtmlText.rejectLoginPage(body)
        HtmlText.rejectRateLimit(body)

        val positions = TASK.findAll(body).map { it.range.first }.toList()
        val internal = mutableListOf<Act>()
        positions.forEachIndexed { index, start ->
            val end = if (index + 1 < positions.size) positions[index + 1] else body.length
            val prefixStart = maxOf(0, start - 900)
            val prefix = body.substring(prefixStart, start)
            val line = body.substring(start, end)

            val name = COURSE_NAME.findAll(prefix).lastOrNull()?.groupValues?.get(1).orEmpty()
            if (name.isBlank()) return@forEachIndexed

            val rawTeachers = TEACHERS_BLOCK.findAll(prefix).lastOrNull()?.groupValues?.get(1).orEmpty()
            val records = TEACHER_RECORD.findAll(rawTeachers).map { record ->
                val value = record.value
                TEACHER_NAME.find(value)?.groupValues?.get(1).orEmpty()
            }.filter { it.isNotBlank() }.toList()
            val teachers = if (records.isNotEmpty()) {
                records
            } else {
                TEACHER_NAME.findAll(rawTeachers).map { it.groupValues[1] }.toList()
            }

            val rawActTeachers = ACT_TEACHERS_BLOCK.findAll(prefix).lastOrNull()?.groupValues?.get(1).orEmpty()
            val actNames = TEACHER_NAME.findAll(rawActTeachers).map { it.groupValues[1] }.toList()

            val code = CODE_PRIMARY.find(line)?.groupValues?.get(1)
                ?: CODE_FALLBACK.find(line)?.groupValues?.get(1).orEmpty()
            val rawPlace = PLACE.find(line)?.groupValues?.get(1).orEmpty()
            val mask = MASK.find(line)?.groupValues?.get(1).orEmpty()
            val indices = INDEX.findAll(line).map {
                it.groupValues[1].toInt() to it.groupValues[2].toInt()
            }.toList()
            if (indices.isEmpty()) return@forEachIndexed

            val weeks = (1 until mask.length)
                .filter { mask[it] == '1' }
                .toMutableSet()
            if (weeks.isEmpty()) return@forEachIndexed

            val baseTeacher = (if (actNames.isNotEmpty()) actNames else teachers).joinToString("、")
            val refs = TEACHER_REF.findAll(line)
                .map { it.groupValues[1].toInt() }
                .filter { it in records.indices }
                .map { records[it] }
                .distinct()
                .toList()
            val teacher = if (refs.isNotEmpty()) refs.joinToString("、") else baseTeacher
            val cancelled = rawPlace.contains("停课")

            val day = indices.first().first + 1
            val startSlot = indices.minOf { it.second } + 1
            if (day !in 1..7 || startSlot < 1) {
                throw AcademicParseException(
                    ParseErrorKind.PROTOCOL_CHANGED,
                    "课表节次越界：day=$day, start=$startSlot",
                )
            }

            internal += Act(
                name = name,
                code = code,
                teacher = teacher,
                place = rawPlace.replace(CAMPUS, ""),
                campus = CAMPUS.find(rawPlace)?.groupValues?.get(1).orEmpty(),
                day = day,
                start = startSlot,
                span = indices.size,
                weeks = weeks,
                cancelled = cancelled,
            )
        }

        applyCancellations(internal)
        correctTeachers(internal, parseTitleDetails(body))
        return internal.map { act ->
            Course(
                id = 0,
                name = act.name,
                code = act.code,
                teacher = act.teacher,
                place = act.place,
                campus = act.campus,
                day = act.day,
                startSlot = act.start,
                span = act.span,
                weeks = act.weeks,
                cancelled = act.cancelled,
                manual = false,
                colorIndex = 0,
            )
        }
    }

    /** 旧版从 `courseTableForStd.action` 的 `addInput(form,"ids",...)` 取学号和班级。 */
    fun parseStudentIds(body: String): StudentIds {
        HtmlText.rejectLoginPage(body)
        HtmlText.rejectRateLimit(body)
        val ids = IDS.findAll(body).map { it.groupValues[1] }.toList()
        val studentId = ids.firstOrNull()
            ?: throw AcademicParseException(ParseErrorKind.PROTOCOL_CHANGED, "课表页缺少学号")
        return StudentIds(studentId = studentId, classId = ids.getOrElse(1) { "" })
    }

    private fun applyCancellations(acts: MutableList<Act>) {
        val cancels = acts.filter { it.cancelled }
        val normals = acts.filterNot { it.cancelled }
        if (cancels.isNotEmpty()) {
            cancels.forEach { cancel ->
                val hits = normals.filter { normal ->
                    normal.name == cancel.name &&
                        normal.code == cancel.code &&
                        normal.day == cancel.day &&
                        normal.start <= cancel.start + cancel.span - 1 &&
                        cancel.start <= normal.start + normal.span - 1
                }
                hits.forEach { normal ->
                    normal.weeks.removeAll(cancel.weeks)
                }
                hits.firstOrNull()?.place?.takeIf { it.isNotEmpty() }?.let { cancel.place = it }
            }
        }
        val merged = normals.filter { it.weeks.isNotEmpty() } + cancels
        acts.clear()
        acts += merged
    }

    private fun correctTeachers(acts: List<Act>, details: List<TitleDetail>) {
        if (details.isEmpty()) return
        acts.forEach { act ->
            val candidates = details.filter { detail ->
                if (detail.code.isNotEmpty() && act.code.isNotEmpty() && detail.code == act.code) {
                    true
                } else {
                    detail.name.isNotEmpty() && (act.name == detail.name || removeNameParentheses(act.name) == removeNameParentheses(detail.name))
                }
            }
            if (candidates.isEmpty()) return@forEach

            var best: TitleDetail? = null
            var bestScore = -1
            candidates.forEach { detail ->
                val sameRoom = removeRoomNoise(detail.place).isNotEmpty() &&
                    removeRoomNoise(detail.place) == removeRoomNoise(act.place)
                val overlap = detail.weeks.count { it in act.weeks }
                val score = (if (sameRoom) 1000 else 0) +
                    overlap * 10 +
                    (if (detail.weeks.size == act.weeks.size) 5 else 0)
                if ((sameRoom || candidates.size == 1) && score > bestScore) {
                    bestScore = score
                    best = detail
                }
            }
            val chosen = best
            if (chosen != null &&
                (removeRoomNoise(chosen.place).isEmpty() ||
                    removeRoomNoise(chosen.place) == removeRoomNoise(act.place) ||
                    candidates.size == 1)
            ) {
                act.teacher = chosen.teacher
            }
        }
    }

    private fun parseTitleDetails(body: String): List<TitleDetail> {
        val out = mutableListOf<TitleDetail>()

        fun add(head: MatchResult, tail: MatchResult) {
            val weeks = Weeks.parse(tail.groupValues[1])
            if (weeks.isEmpty()) return
            var rest = tail.groupValues[2].trim()
            var place: String
            var campus = ""
            val placeWithCampus = PLACE_WITH_CAMPUS.find(rest)
            if (placeWithCampus != null) {
                place = placeWithCampus.groupValues[1]
                campus = placeWithCampus.groupValues[2]
            } else {
                place = rest.replace(TRAILING_PAREN, "").trim()
            }
            place = place.replace(CAMPUS, "").trim()
            val detail = TitleDetail(
                name = head.groupValues[1].trim(),
                code = head.groupValues[2],
                teacher = head.groupValues[3].trim(),
                weeks = weeks,
                place = place,
                campus = campus,
            )
            if (out.none {
                    it.code == detail.code &&
                        it.teacher == detail.teacher &&
                        it.place == detail.place &&
                        it.weeks == detail.weeks
                }
            ) {
                out += detail
            }
        }

        fun eat(raw: String) {
            val text = HtmlText.decodeEnt(raw)
                .replace(BR, "\n")
                .replace("\\n", "\n")
                .replace("（", "(")
                .replace("）", ")")
                .replace(Regex("[;；]"), "\n")
            var pending: MatchResult? = null
            text.split(Regex("\\r?\\n")).forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty()) return@forEach
                val head = HEAD.find(line)
                if (head != null) {
                    pending = head
                    return@forEach
                }
                val current = pending ?: return@forEach
                val tail = TAIL.find(line) ?: return@forEach
                add(current, tail)
                pending = null
            }
        }

        TITLE_ATTR.findAll(body).forEach { match ->
            if (TITLE_CODE.containsMatchIn(match.groupValues[1])) {
                eat(match.groupValues[1])
            }
        }

        val visible = body
            .replace(SCRIPT, "")
            .replace(STYLE, "")
            .replace(BR, "\n")
            .replace(VISIBLE_TAG, "\n")
        eat(visible)
        return out
    }

    private fun removeRoomNoise(value: String): String =
        value.replace(RN_CHARS, "").replace(RN_CAMPUS, "")

    private fun removeNameParentheses(value: String): String =
        value.replace(NM_PAREN, "").trim()

    private data class Act(
        val name: String,
        val code: String,
        var teacher: String,
        var place: String,
        val campus: String,
        val day: Int,
        val start: Int,
        val span: Int,
        val weeks: MutableSet<Int>,
        val cancelled: Boolean,
    )

    private data class TitleDetail(
        val name: String,
        val code: String,
        val teacher: String,
        val weeks: Set<Int>,
        val place: String,
        val campus: String,
    )
}

package com.neuq.tt.data.local

import com.neuq.tt.core.database.CourseEntity
import com.neuq.tt.core.database.ExamEntity
import com.neuq.tt.core.database.GradeEntity
import com.neuq.tt.core.database.TermEntity
import com.neuq.tt.domain.calculator.Weeks
import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.Exam
import com.neuq.tt.domain.model.Grade
import com.neuq.tt.domain.model.Term

/**
 * 实体 ↔ 领域模型。转换只做数据搬运，不做业务判断：
 * 周次展开走 `Weeks.parse`（与旧版 `parseWeeks` 等价），是否计入 GPA 由 `GradeCalculator` 决定。
 */
object Mappers {

    fun TermEntity.toDomain(): Term = Term(
        id = id,
        name = name,
        week1 = week1.orEmpty(),
        totalWeeks = totalWeeks,
        lastWeek = lastWeek,
        active = active,
    )

    fun Term.toEntity(): TermEntity = TermEntity(
        id = id,
        name = name,
        week1 = week1,
        totalWeeks = totalWeeks,
        lastWeek = lastWeek,
        active = active,
    )

    fun CourseEntity.toDomain(): Course = Course(
        id = id,
        name = name,
        code = code.orEmpty(),
        teacher = teacher.orEmpty(),
        place = room.orEmpty(),
        campus = campus.orEmpty(),
        day = day,
        startSlot = start,
        span = span,
        weeks = Weeks.parse(weeksExpanded ?: weeksRaw),
        cancelled = cancelled,
    )

    fun Course.toEntity(termId: String): CourseEntity = CourseEntity(
        id = if (id > 0) id else 0,
        termId = termId,
        name = name,
        code = code.ifBlank { null },
        teacher = teacher.ifBlank { null },
        room = place.ifBlank { null },
        campus = campus.ifBlank { null },
        day = day,
        start = startSlot,
        span = span,
        weeksRaw = null,
        weeksExpanded = weeks.sorted().joinToString(","),
        cancelled = cancelled,
    )

    fun GradeEntity.toDomain(): Grade = Grade(
        id = id,
        termId = termId,
        name = name,
        credit = credit,
        raw = raw.orEmpty(),
        cat = cat.orEmpty(),
        status = status.orEmpty(),
        gpRounded = gpRounded,
    )

    fun Grade.toEntity(): GradeEntity = GradeEntity(
        id = if (id > 0) id else 0,
        termId = termId,
        name = name,
        credit = credit,
        raw = raw,
        cat = cat.ifBlank { null },
        status = status.ifBlank { null },
        excluded = false,
        gpRounded = gpRounded,
    )

    fun ExamEntity.toDomain(): Exam = Exam(
        id = id,
        termId = termId,
        name = name,
        type = type.orEmpty(),
        date = date,
        start = start.orEmpty(),
        end = end.orEmpty(),
        room = room.orEmpty(),
        note = note.orEmpty(),
        src = src.orEmpty().ifBlank { "jw" },
    )

    fun Exam.toEntity(): ExamEntity = ExamEntity(
        id = id,
        termId = termId,
        name = name,
        type = type.ifBlank { null },
        date = date,
        start = start.ifBlank { null },
        end = end.ifBlank { null },
        room = room.ifBlank { null },
        note = note.ifBlank { null },
        src = src,
    )
}

package com.neuq.tt.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room 实体，列名与 `MIGRATION.md` 第 5 节的映射表逐列对应。
 *
 * 阶段 2 只建表与读写，不做旧 localStorage 的导入（那是阶段 3）——
 * `weeksRaw` 保留原始串用于对账，`weeksExpanded` 是展开后的周次，两者同时存。
 */

@Entity(tableName = "terms")
data class TermEntity(
    @PrimaryKey val id: String,
    val name: String,
    val week1: String?,
    val totalWeeks: Int = 18,
    val lastWeek: Int = 1,
    val active: Boolean = false,
)

@Entity(
    tableName = "courses",
    indices = [Index(name = "idx_courses_term", value = ["termId", "day", "start"])],
)
data class CourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val termId: String,
    val name: String,
    val code: String? = null,
    val teacher: String? = null,
    val room: String? = null,
    val campus: String? = null,
    val day: Int,
    val start: Int,
    val span: Int = 1,
    val weeksRaw: String? = null,
    val weeksExpanded: String? = null,
    @ColumnInfo(defaultValue = "0") val cancelled: Boolean = false,
)

@Entity(
    tableName = "grades",
    indices = [Index(name = "idx_grades_term", value = ["termId"])],
)
data class GradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val termId: String,
    val name: String,
    val credit: Double = 0.0,
    val raw: String? = null,
    val cat: String? = null,
    val status: String? = null,
    val excluded: Boolean = false,
    val gpRounded: Double? = null,
)

@Entity(
    tableName = "exams",
    indices = [Index(name = "idx_exams_term", value = ["termId", "date"])],
)
data class ExamEntity(
    @PrimaryKey val id: String,
    val termId: String,
    val name: String,
    val type: String? = null,
    val date: String,
    val start: String? = null,
    val end: String? = null,
    val room: String? = null,
    val note: String? = null,
    val src: String? = null,
)

@Entity(tableName = "manual_changes")
data class ManualChangeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val termId: String,
    val kind: String,
    val name: String? = null,
    val teacher: String? = null,
    val room: String? = null,
    val day: Int? = null,
    val start: Int? = null,
    val span: Int? = null,
    val weeksRaw: String? = null,
    val note: String? = null,
)

@Entity(tableName = "hidden_cells")
data class HiddenCellEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val termId: String,
    val day: Int,
    val start: Int,
    val span: Int = 1,
)

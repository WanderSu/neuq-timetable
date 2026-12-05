package com.neuq.tt.domain.model

/**
 * 考试。字段对齐旧库 `DB.exams[]`：`date` 为 `YYYY-MM-DD`，`start` / `end` 为 `HH:mm`，
 * `src` 区分教务同步（`jw`）与手动录入（`manual`）。
 */
data class Exam(
    val id: String,
    val termId: String,
    val name: String,
    val type: String = "",
    val date: String,
    val start: String = "",
    val end: String = "",
    val room: String = "",
    val note: String = "",
    val src: String = "jw",
)

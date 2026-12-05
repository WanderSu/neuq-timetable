package com.neuq.tt.domain.model

/** 教务学期下拉项。`id` 是请求参数 `semester.id`，`name` 保持教务原文。 */
data class Semester(
    val id: String,
    val name: String,
)

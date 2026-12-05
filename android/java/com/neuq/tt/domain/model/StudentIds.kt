package com.neuq.tt.domain.model

/**
 * 课表页 `courseTableForStd.action` 中的 `addInput(form,"ids",...)`。
 * 第一个值是学号，第二个值是班级；班级在部分页面可能缺失。
 */
data class StudentIds(
    val studentId: String,
    val classId: String = "",
) {
    init {
        require(studentId.isNotBlank()) { "studentId 不能为空" }
    }
}

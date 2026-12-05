package com.neuq.tt.domain.model

/**
 * 教务首页 `homeExt.action` 中与后续请求有关的最小信息。
 *
 * 姓名、学号是页面展示与课表 `ids` 的兜底来源，但姓名可能缺失；
 * 学期与教学周是后续选学期、算周次的必要字段，解析器会拒绝缺失这两种字段的页面。
 */
data class HomeInfo(
    val termName: String,
    val week: Int,
    val studentName: String = "",
    val studentId: String = "",
) {
    init {
        require(termName.isNotBlank()) { "termName 不能为空" }
        require(week in 1..30) { "week 必须在 1..30" }
    }
}

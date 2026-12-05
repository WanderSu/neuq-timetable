package com.neuq.tt.domain.model

/** 考试与课程 / 考试与考试的时间冲突。`mine` 是考试自身的时段，`other` 是被撞的对象。 */
data class Conflict(
    val kind: Kind,
    val id: String,
    val name: String,
    val date: String,
    val mine: String,
    val other: String,
) {
    enum class Kind { COURSE, EXAM }
}

/** 课表里考试优先：与考试同节次的课块被裁成的剩余段（`gs..ge`）。 */
data class TrimmedBlock(
    val block: CourseBlock,
    val gs: Int,
    val ge: Int,
)

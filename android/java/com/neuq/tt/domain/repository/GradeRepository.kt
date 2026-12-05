package com.neuq.tt.domain.repository

import com.neuq.tt.domain.model.Grade
import kotlinx.coroutines.flow.Flow

/** 成绩仓储契约：只吐原始成绩行，GPA 由 `GradeCalculator` 算，接口里不出现规则。 */
interface GradeRepository {
    /** `termId` 为空表示全部学期（成绩页的「全部」筛选）。 */
    fun observeGrades(termId: String?): Flow<List<Grade>>

    suspend fun replaceTerm(termId: String, grades: List<Grade>)
}

package com.neuq.tt.domain.repository

import com.neuq.tt.domain.model.Exam
import kotlinx.coroutines.flow.Flow

/** 考试仓储契约。冲突判定与倒计时都在 domain，仓储只负责存取。 */
interface ExamRepository {
    fun observeExams(termId: String): Flow<List<Exam>>

    suspend fun replaceTerm(termId: String, exams: List<Exam>)
}

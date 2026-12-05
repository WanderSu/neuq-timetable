package com.neuq.tt.data.repository

import com.neuq.tt.core.database.ExamDao
import com.neuq.tt.data.local.Mappers.toDomain
import com.neuq.tt.data.local.Mappers.toEntity
import com.neuq.tt.domain.model.Exam
import com.neuq.tt.domain.repository.ExamRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomExamRepository(private val dao: ExamDao) : ExamRepository {

    override fun observeExams(termId: String): Flow<List<Exam>> =
        dao.observeByTerm(termId).map { rows -> rows.map { it.toDomain() } }

    override suspend fun replaceTerm(termId: String, exams: List<Exam>) =
        dao.replaceTerm(termId, exams.map { it.toEntity() })
}

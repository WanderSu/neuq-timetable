package com.neuq.tt.data.repository

import com.neuq.tt.core.database.GradeDao
import com.neuq.tt.data.local.Mappers.toDomain
import com.neuq.tt.data.local.Mappers.toEntity
import com.neuq.tt.domain.model.Grade
import com.neuq.tt.domain.repository.GradeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomGradeRepository(private val dao: GradeDao) : GradeRepository {

    override fun observeGrades(termId: String?): Flow<List<Grade>> {
        val source = if (termId.isNullOrBlank()) dao.observeAll() else dao.observeByTerm(termId)
        return source.map { rows -> rows.map { it.toDomain() } }
    }

    override suspend fun replaceTerm(termId: String, grades: List<Grade>) =
        dao.replaceTerm(termId, grades.map { it.toEntity() })
}

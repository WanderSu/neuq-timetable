package com.neuq.tt.data.repository

import com.neuq.tt.core.database.CourseDao
import com.neuq.tt.core.database.TermDao
import com.neuq.tt.data.local.Mappers.toDomain
import com.neuq.tt.domain.model.TimetableSnapshot
import com.neuq.tt.domain.repository.TimetableRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Room 版课表仓储。
 *
 * 没有激活学期时吐 `TimetableSnapshot.EMPTY`（界面显示空课表），
 * 有学期时把该学期的课程流合并成快照。阶段 3c 的网络同步由 InitRepository 负责，`refresh()` 保持空实现。
 */
class RoomTimetableRepository(
    private val termDao: TermDao,
    private val courseDao: CourseDao,
) : TimetableRepository {

    @OptIn(ExperimentalCoroutinesApi::class)
    override val snapshot: Flow<TimetableSnapshot> = termDao.observeActive()
        .flatMapLatest { term ->
            if (term == null) {
                flowOf(TimetableSnapshot.EMPTY)
            } else {
                courseDao.observeByTerm(term.id).map { courses ->
                    TimetableSnapshot(
                        term = term.toDomain(),
                        currentWeek = term.lastWeek.coerceAtLeast(1),
                        courses = courses.map { it.toDomain() },
                    )
                }
            }
        }

    override suspend fun refresh() {
        /* 阶段 3c 的网络同步走 InitRepository；这里保持空实现，避免界面误以为「已同步」。 */
    }

    /** 供页面选择学期用；阶段 5 的学期切换会调它。 */
    suspend fun switchTerm(termId: String) = termDao.activate(termId)

    fun observeTerms(): Flow<List<com.neuq.tt.domain.model.Term>> =
        termDao.observeAll().map { list -> list.map { it.toDomain() } }
}

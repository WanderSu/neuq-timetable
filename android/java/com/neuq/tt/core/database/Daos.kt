package com.neuq.tt.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** 学期：全库只有一个 `active = 1`，切换学期时用 [activate] 一次性改完。 */
@Dao
interface TermDao {
    @Query("SELECT * FROM terms ORDER BY id DESC")
    fun observeAll(): Flow<List<TermEntity>>

    @Query("SELECT * FROM terms WHERE active = 1 LIMIT 1")
    fun observeActive(): Flow<TermEntity?>

    @Query("SELECT * FROM terms WHERE id = :id")
    suspend fun byId(id: String): TermEntity?

    @Query("SELECT * FROM terms WHERE id = :id")
    fun observeById(id: String): Flow<TermEntity?>

    @Upsert
    suspend fun upsert(term: TermEntity)

    @Query("UPDATE terms SET active = 0")
    suspend fun clearActive()

    @Query("UPDATE terms SET active = 1 WHERE id = :id")
    suspend fun markActive(id: String)

    @Transaction
    suspend fun activate(id: String) {
        clearActive()
        markActive(id)
    }
}

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses WHERE termId = :termId ORDER BY day, start, id")
    fun observeByTerm(termId: String): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE termId = :termId ORDER BY day, start, id")
    suspend fun listByTerm(termId: String): List<CourseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<CourseEntity>)

    @Query("DELETE FROM courses WHERE termId = :termId")
    suspend fun deleteByTerm(termId: String)

    /** 同步时整体替换：先删后插，避免旧数据残留成幽灵课。 */
    @Transaction
    suspend fun replaceTerm(termId: String, items: List<CourseEntity>) {
        deleteByTerm(termId)
        insertAll(items)
    }
}

@Dao
interface GradeDao {
    @Query("SELECT * FROM grades WHERE termId = :termId ORDER BY name")
    fun observeByTerm(termId: String): Flow<List<GradeEntity>>

    @Query("SELECT * FROM grades ORDER BY termId DESC, name")
    fun observeAll(): Flow<List<GradeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<GradeEntity>)

    @Query("DELETE FROM grades WHERE termId = :termId")
    suspend fun deleteByTerm(termId: String)

    @Transaction
    suspend fun replaceTerm(termId: String, items: List<GradeEntity>) {
        deleteByTerm(termId)
        insertAll(items)
    }
}

@Dao
interface ExamDao {
    @Query("SELECT * FROM exams WHERE termId = :termId ORDER BY date, start")
    fun observeByTerm(termId: String): Flow<List<ExamEntity>>

    @Upsert
    suspend fun upsertAll(items: List<ExamEntity>)

    @Query("DELETE FROM exams WHERE termId = :termId")
    suspend fun deleteByTerm(termId: String)

    @Transaction
    suspend fun replaceTerm(termId: String, items: List<ExamEntity>) {
        deleteByTerm(termId)
        upsertAll(items)
    }
}

@Dao
interface ManualChangeDao {
    @Query("SELECT * FROM manual_changes WHERE termId = :termId ORDER BY day, start")
    fun observeByTerm(termId: String): Flow<List<ManualChangeEntity>>

    @Upsert
    suspend fun upsertAll(items: List<ManualChangeEntity>)
}

@Dao
interface HiddenCellDao {
    @Query("SELECT * FROM hidden_cells WHERE termId = :termId")
    fun observeByTerm(termId: String): Flow<List<HiddenCellEntity>>

    @Upsert
    suspend fun upsertAll(items: List<HiddenCellEntity>)
}

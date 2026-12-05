package com.neuq.tt.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert

/**
 * 阶段 1 只建一张元信息表，用来证明 Room + KSP 的链路通并且能落盘。
 *
 * 课程 / 成绩 / 考试 / 手动调课 / 隐藏格的表结构在阶段 3 按 `MIGRATION.md`
 * 第 5 节的映射一次性建齐，这里不提前定表，避免先立一个会和迁移冲突的 schema。
 */
@Entity(tableName = "app_meta")
data class AppMetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)

@Dao
interface AppMetaDao {
    @Query("SELECT value FROM app_meta WHERE key = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(entity: AppMetaEntity)

    @Query("DELETE FROM app_meta")
    suspend fun clear()
}

@Database(entities = [AppMetaEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appMeta(): AppMetaDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "neuq.db").build()
    }
}

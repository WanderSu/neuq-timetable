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
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * `app_meta`：v1 就有的元信息表（Schema 版本、账号标记、上次同步时间等）。
 * 阶段 2 起与业务表同库，仍然是单行键值形态，迁移时按 `MIGRATION.md` 5.6 节填充。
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

/**
 * 业务库。阶段 2 起按 `MIGRATION.md` 第 5 节建齐课程 / 成绩 / 考试 / 手动调课 / 隐藏格，
 * `app_meta` 仍是 v1 就有的元信息表。
 *
 * 版本策略：v1 → v2 只做「加表加索引」的增量迁移，v2 → v3 只补 `courses.cancelled`，
 * **不用 destructive migration**——正式用户的本地数据不能被一次升级抹掉。schema 导出关掉
 * （`exportSchema = false`），迁移的正确性由 `AppDatabaseTest` 在真库上跑一遍来保证。
 */
@Database(
    entities = [
        AppMetaEntity::class,
        TermEntity::class,
        CourseEntity::class,
        GradeEntity::class,
        ExamEntity::class,
        ManualChangeEntity::class,
        HiddenCellEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appMeta(): AppMetaDao
    abstract fun terms(): TermDao
    abstract fun courses(): CourseDao
    abstract fun grades(): GradeDao
    abstract fun exams(): ExamDao
    abstract fun manualChanges(): ManualChangeDao
    abstract fun hiddenCells(): HiddenCellDao

    /**
     * 核心同步的写库边界：学期激活与课程整批替换必须在同一个事务里。
     * 任一步失败都回滚，不留下「学期已换、课程还是旧学期」的半截状态。
     */
    suspend fun replaceActiveTerm(term: TermEntity, courses: List<CourseEntity>) {
        withTransaction {
            terms().upsert(term.copy(active = false))
            terms().clearActive()
            terms().markActive(term.id)
            courses().replaceTerm(term.id, courses)
        }
    }

    companion object {
        const val NAME = "neuq.db"

        /** v1 → v2：只加业务表与索引，已有数据原样保留。 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `terms` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`week1` TEXT, `totalWeeks` INTEGER NOT NULL, `lastWeek` INTEGER NOT NULL, " +
                        "`active` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `courses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`termId` TEXT NOT NULL, `name` TEXT NOT NULL, `code` TEXT, `teacher` TEXT, `room` TEXT, " +
                        "`campus` TEXT, `day` INTEGER NOT NULL, `start` INTEGER NOT NULL, `span` INTEGER NOT NULL, " +
                        "`weeksRaw` TEXT, `weeksExpanded` TEXT)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_courses_term` ON `courses` (`termId`, `day`, `start`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `grades` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`termId` TEXT NOT NULL, `name` TEXT NOT NULL, `credit` REAL NOT NULL, `raw` TEXT, " +
                        "`cat` TEXT, `status` TEXT, `excluded` INTEGER NOT NULL, `gpRounded` REAL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_grades_term` ON `grades` (`termId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `exams` (`id` TEXT NOT NULL, `termId` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, `type` TEXT, `date` TEXT NOT NULL, `start` TEXT, `end` TEXT, " +
                        "`room` TEXT, `note` TEXT, `src` TEXT, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_exams_term` ON `exams` (`termId`, `date`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `manual_changes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`termId` TEXT NOT NULL, `kind` TEXT NOT NULL, `name` TEXT, `teacher` TEXT, `room` TEXT, " +
                        "`day` INTEGER, `start` INTEGER, `span` INTEGER, `weeksRaw` TEXT, `note` TEXT)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `hidden_cells` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`termId` TEXT NOT NULL, `day` INTEGER NOT NULL, `start` INTEGER NOT NULL, " +
                        "`span` INTEGER NOT NULL)"
                )
            }
        }

        /** v2 → v3：只补停课标记列，旧课程默认 false，已有行与周次全部保留。 */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `courses` ADD COLUMN `cancelled` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}

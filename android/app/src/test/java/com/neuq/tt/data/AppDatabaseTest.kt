package com.neuq.tt.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.google.common.truth.Truth.assertThat
import com.neuq.tt.core.database.AppDatabase
import com.neuq.tt.core.database.CourseEntity
import com.neuq.tt.core.database.ExamEntity
import com.neuq.tt.core.database.GradeEntity
import com.neuq.tt.core.database.HiddenCellEntity
import com.neuq.tt.core.database.ManualChangeEntity
import com.neuq.tt.core.database.TermEntity
import com.neuq.tt.data.local.Mappers.toDomain
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 在真 SQLite 上跑 Room（Robolectric 提供 android.database 实现）：
 * 建库、建表、读写、外键无关的查询都要真的执行一次，而不是靠编译通过。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppDatabaseTest {

    private val context = RuntimeEnvironment.getApplication()

    private val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `写入学期的课程后能按学期读回并按星期节次排序`() = runBlocking {
        db.terms().upsert(TermEntity(id = "2026-1", name = "2026 秋季学期", week1 = "2026-09-07", totalWeeks = 20, lastWeek = 3, active = true))
        db.courses().insertAll(
            listOf(
                CourseEntity(termId = "2026-1", name = "工程力学", day = 3, start = 3, span = 2, weeksExpanded = "1,3,5"),
                CourseEntity(termId = "2026-1", name = "高等数学", day = 1, start = 1, span = 2, weeksExpanded = "1,2,3"),
            )
        )

        val term = db.terms().observeActive().first()
        assertThat(term?.id).isEqualTo("2026-1")
        assertThat(term?.active).isTrue()

        val rows = db.courses().observeByTerm("2026-1").first()
        assertThat(rows.map { it.name }).containsExactly("高等数学", "工程力学").inOrder()

        val first = rows[0].toDomain()
        assertThat(first.day).isEqualTo(1)
        assertThat(first.span).isEqualTo(2)
        assertThat(first.endSlot).isEqualTo(2)
        assertThat(first.weeks).containsExactly(1, 2, 3).inOrder()
    }

    @Test
    fun `成绩 考试 手动调课 隐藏格都能写入并读回`() = runBlocking {
        db.grades().replaceTerm(
            "2026-1",
            listOf(
                GradeEntity(termId = "2026-1", name = "高等数学", credit = 5.0, raw = "95", cat = "学科基础课"),
                GradeEntity(termId = "2026-1", name = "体育", credit = 1.0, raw = "合格"),
            )
        )
        assertThat(db.grades().observeByTerm("2026-1").first()).hasSize(2)
        assertThat(db.grades().observeAll().first()).hasSize(2)

        db.exams().replaceTerm(
            "2026-1",
            listOf(
                ExamEntity(id = "e1", termId = "2026-1", name = "材料科学基础", date = "2026-12-04", start = "19:00", end = "21:00"),
                ExamEntity(id = "e2", termId = "2026-1", name = "大学英语", date = "2026-12-02", start = "09:00", end = "11:00"),
            )
        )
        val exams = db.exams().observeByTerm("2026-1").first()
        assertThat(exams.map { it.id }).containsExactly("e2", "e1").inOrder()

        db.manualChanges().upsertAll(listOf(ManualChangeEntity(termId = "2026-1", kind = "move", name = "高等数学", day = 2, start = 1)))
        assertThat(db.manualChanges().observeByTerm("2026-1").first()).hasSize(1)

        db.hiddenCells().upsertAll(listOf(HiddenCellEntity(termId = "2026-1", day = 5, start = 9)))
        assertThat(db.hiddenCells().observeByTerm("2026-1").first()).hasSize(1)
    }

    @Test
    fun `replaceTerm 先删后插 不会留下上一版的幽灵课程`() = runBlocking {
        db.courses().replaceTerm("2026-1", listOf(CourseEntity(termId = "2026-1", name = "旧课", day = 1, start = 1, span = 1, weeksExpanded = "1")))
        db.courses().replaceTerm("2026-1", listOf(CourseEntity(termId = "2026-1", name = "新课", day = 1, start = 1, span = 1, weeksExpanded = "1")))

        val rows = db.courses().observeByTerm("2026-1").first()
        assertThat(rows).hasSize(1)
        assertThat(rows[0].name).isEqualTo("新课")
    }

    @Test
    fun `停课标记经 Room 写入读回与领域转换后仍为 true`() = runBlocking {
        db.courses().insertAll(
            listOf(
                CourseEntity(
                    termId = "2026-1",
                    name = "体育",
                    day = 2,
                    start = 5,
                    span = 1,
                    weeksExpanded = "1,2,3",
                    cancelled = true,
                )
            )
        )

        val row = db.courses().observeByTerm("2026-1").first().single()
        assertThat(row.cancelled).isTrue()
        assertThat(row.toDomain().cancelled).isTrue()
    }

    @Test
    fun `v1 到 v3 迁移保留 app_meta 并建好业务表`() = runBlocking {
        val name = "migrate-test.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()

        /* 手工造一个 v1 库：只有 app_meta 一行，user_version = 1 */
        SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
            legacy.execSQL("CREATE TABLE IF NOT EXISTS `app_meta` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
            legacy.execSQL("INSERT INTO app_meta (`key`, `value`) VALUES ('parseV', '6')")
            legacy.version = 1
        }

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        try {
            assertThat(migrated.appMeta().get("parseV")).isEqualTo("6")
            migrated.terms().upsert(TermEntity(id = "2026-1", name = "迁移后学期", week1 = "2026-09-07"))
            assertThat(migrated.terms().observeActive().first()).isNull()
            assertThat(migrated.terms().observeAll().first()).hasSize(1)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `v2 到 v3 迁移为旧课程补 cancelled 且保留周次`() = runBlocking {
        val name = "migrate-v2-v3.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()

        /* 手工造 v2：courses 是 v1→v2 的旧结构，没有 cancelled 列。 */
        SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
            legacy.execSQL("CREATE TABLE IF NOT EXISTS `app_meta` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
            legacy.execSQL("INSERT INTO app_meta (`key`, `value`) VALUES ('parseV', '6')")
            legacy.execSQL(
                "CREATE TABLE IF NOT EXISTS `terms` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`week1` TEXT, `totalWeeks` INTEGER NOT NULL, `lastWeek` INTEGER NOT NULL, " +
                    "`active` INTEGER NOT NULL, PRIMARY KEY(`id`))"
            )
            legacy.execSQL(
                "CREATE TABLE IF NOT EXISTS `courses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`termId` TEXT NOT NULL, `name` TEXT NOT NULL, `code` TEXT, `teacher` TEXT, `room` TEXT, " +
                    "`campus` TEXT, `day` INTEGER NOT NULL, `start` INTEGER NOT NULL, `span` INTEGER NOT NULL, " +
                    "`weeksRaw` TEXT, `weeksExpanded` TEXT)"
            )
            legacy.execSQL("CREATE INDEX IF NOT EXISTS `idx_courses_term` ON `courses` (`termId`, `day`, `start`)")
            legacy.execSQL(
                "CREATE TABLE IF NOT EXISTS `grades` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`termId` TEXT NOT NULL, `name` TEXT NOT NULL, `credit` REAL NOT NULL, `raw` TEXT, " +
                    "`cat` TEXT, `status` TEXT, `excluded` INTEGER NOT NULL, `gpRounded` REAL)"
            )
            legacy.execSQL("CREATE INDEX IF NOT EXISTS `idx_grades_term` ON `grades` (`termId`)")
            legacy.execSQL(
                "CREATE TABLE IF NOT EXISTS `exams` (`id` TEXT NOT NULL, `termId` TEXT NOT NULL, " +
                    "`name` TEXT NOT NULL, `type` TEXT, `date` TEXT NOT NULL, `start` TEXT, `end` TEXT, " +
                    "`room` TEXT, `note` TEXT, `src` TEXT, PRIMARY KEY(`id`))"
            )
            legacy.execSQL("CREATE INDEX IF NOT EXISTS `idx_exams_term` ON `exams` (`termId`, `date`)")
            legacy.execSQL(
                "CREATE TABLE IF NOT EXISTS `manual_changes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`termId` TEXT NOT NULL, `kind` TEXT NOT NULL, `name` TEXT, `teacher` TEXT, `room` TEXT, " +
                    "`day` INTEGER, `start` INTEGER, `span` INTEGER, `weeksRaw` TEXT, `note` TEXT)"
            )
            legacy.execSQL(
                "CREATE TABLE IF NOT EXISTS `hidden_cells` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`termId` TEXT NOT NULL, `day` INTEGER NOT NULL, `start` INTEGER NOT NULL, `span` INTEGER NOT NULL)"
            )
            legacy.execSQL(
                "INSERT INTO `terms` (`id`, `name`, `week1`, `totalWeeks`, `lastWeek`, `active`) " +
                    "VALUES ('2026-1', '旧学期', '2026-09-07', 18, 3, 1)"
            )
            legacy.execSQL(
                "INSERT INTO `courses` (`termId`, `name`, `day`, `start`, `span`, `weeksRaw`, `weeksExpanded`) " +
                    "VALUES ('2026-1', '工程力学', 3, 3, 2, NULL, '1,3,5')"
            )
            legacy.version = 2
        }

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        try {
            assertThat(migrated.appMeta().get("parseV")).isEqualTo("6")
            assertThat(migrated.terms().observeActive().first()?.name).isEqualTo("旧学期")
            val row = migrated.courses().observeByTerm("2026-1").first().single()
            assertThat(row.name).isEqualTo("工程力学")
            assertThat(row.weeksExpanded).isEqualTo("1,3,5")
            assertThat(row.cancelled).isFalse()
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }
}

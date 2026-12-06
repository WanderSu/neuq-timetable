package com.neuq.tt.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.google.common.truth.Truth.assertThat
import com.neuq.tt.core.database.AppDatabase
import com.neuq.tt.core.database.CourseEntity
import com.neuq.tt.core.database.TermEntity
import com.neuq.tt.core.datastore.SettingsStore
import com.neuq.tt.core.network.AcademicClient
import com.neuq.tt.core.network.AcademicResponse
import com.neuq.tt.core.network.CookieStorage
import com.neuq.tt.core.network.PersistentCookieJar
import com.neuq.tt.core.network.RedirectPolicy
import com.neuq.tt.data.local.Mappers.toDomain
import com.neuq.tt.data.repository.InitRepositoryImpl
import com.neuq.tt.domain.model.InitState
import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.model.SessionState
import com.neuq.tt.domain.model.SyncFailureKind
import com.neuq.tt.domain.model.SyncResult
import com.neuq.tt.domain.repository.AuthRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

private class InitMemStorage : CookieStorage {
    private var value: String? = null
    override fun read(): String? = value
    override fun write(value: String) {
        this.value = value
    }

    override fun clear() {
        value = null
    }
}

private class FakeAuth(var session: SessionState = SessionState.Valid) : AuthRepository {
    override suspend fun login(studentId: String, password: String): LoginOutcome =
        LoginOutcome.Success

    override suspend fun probe(): SessionState = session
    override fun currentSession(): SessionState = session
}

/**
 * 用 MockWebServer 跑完整核心链路：首页 → 学期 → ids → 课表 → 事务写库 → 完成标记。
 * 不访问真实教务，不使用真实账号或 Cookie。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InitRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var settings: SettingsStore
    private lateinit var client: AcademicClient
    private lateinit var auth: FakeAuth
    private lateinit var repo: InitRepositoryImpl

    private val clock = Clock.fixed(
        Instant.parse("2024-09-23T02:00:00Z"),
        ZoneId.of("Asia/Shanghai"),
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(Dispatchers.IO + Job())
        settings = SettingsStore(
            PreferenceDataStoreFactory.create(scope = scope) {
                File(folder.root, "init-" + System.nanoTime() + ".preferences_pb")
            }
        )
        val jar = PersistentCookieJar(InitMemStorage(), allowedHosts = setOf(server.url("/").host))
        client = AcademicClient(
            cookies = jar,
            policy = RedirectPolicy.forServer(server.url("/")),
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
        )
        auth = FakeAuth()
        repo = InitRepositoryImpl(
            auth = auth,
            client = client,
            database = db,
            settings = settings,
            eamsRoot = server.url("/eams/").toString(),
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
        scope.cancel()
    }

    @Test
    fun `部分周次停课经解析写库读取后保留标记且正常课被扣周次`() = runBlocking {
        enqueueGrid(partialCancellationGrid())

        val result = repo.initialize()

        assertThat(result).isEqualTo(SyncResult.Success)
        val rows = db.courses().observeByTerm("202402").first().map { it.toDomain() }
        assertThat(rows).hasSize(2)
        val normal = rows.single { !it.cancelled }
        assertThat(normal.name).isEqualTo("大学物理")
        assertThat(normal.weeks).containsExactly(1, 2, 4)
        val cancelled = rows.single { it.cancelled }
        assertThat(cancelled.name).isEqualTo("大学物理")
        assertThat(cancelled.weeks).containsExactly(3)
        assertThat(cancelled.place).isEqualTo("B201")
    }

    @Test
    fun `全部周次停课经解析写库读取后只保留停课记录`() = runBlocking {
        enqueueGrid(fullCancellationGrid())

        val result = repo.initialize()

        assertThat(result).isEqualTo(SyncResult.Success)
        val rows = db.courses().observeByTerm("202402").first().map { it.toDomain() }
        assertThat(rows).hasSize(1)
        assertThat(rows.single().cancelled).isTrue()
        assertThat(rows.single().name).isEqualTo("体育")
        assertThat(rows.single().weeks).containsExactly(2, 3)
        Unit
    }

    @Test
    fun `核心同步成功后写入学期和课程并标记初始化完成`() = runBlocking {
        enqueueSuccess()

        val result = repo.initialize()

        assertThat(result).isEqualTo(SyncResult.Success)
        val term = db.terms().observeActive().first()
        assertThat(term?.id).isEqualTo("202402")
        assertThat(term?.active).isTrue()
        val courses = db.courses().observeByTerm("202402").first()
        assertThat(courses).hasSize(1)
        assertThat(courses.single().name).isEqualTo("高等数学")
        assertThat(courses.single().weeksExpanded).contains("1")
        assertThat(settings.initMarkers.first().completedAt).isNotNull()
        assertThat(repo.state.first()).isEqualTo(InitState.INITIALIZED)
        assertThat(settings.settings.first().selectedWeek).isEqualTo(4)
    }

    @Test
    fun `探活已拿到的首页被复用，不再重复请求同一地址`() = runBlocking {
        var pending: AcademicResponse? = academicResponse(homeHtml())
        val reusing = InitRepositoryImpl(
            auth = auth,
            client = client,
            database = db,
            settings = settings,
            eamsRoot = server.url("/eams/").toString(),
            clock = clock,
            takeProbedHome = { pending.also { pending = null } },
        )
        enqueueResponse(semesterHtml())
        enqueueResponse(formHtml())
        enqueueResponse(gridHtml())

        val result = reusing.initialize()

        assertThat(result).isEqualTo(SyncResult.Success)
        assertThat(server.requestCount).isEqualTo(3)
        assertThat(server.takeRequest().path).isEqualTo("/eams/dataQuery.action?dataType=semester")
        assertThat(db.courses().observeByTerm("202402").first().single().name).isEqualTo("高等数学")
    }

    @Test
    fun `复用的首页仍走限流与登录页校验`() = runBlocking {
        val reusing = InitRepositoryImpl(
            auth = auth,
            client = client,
            database = db,
            settings = settings,
            eamsRoot = server.url("/eams/").toString(),
            clock = clock,
            takeProbedHome = { academicResponse("<html><body>请不要过快点击</body></html>") },
        )

        val result = reusing.initialize()

        assertThat(result).isEqualTo(
            SyncResult.Failure(SyncFailureKind.RATE_LIMITED, com.neuq.tt.domain.model.SyncStep.HOME),
        )
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun `重启时已有完成标记和 Room 课程直接为已初始化`() = runBlocking {
        db.terms().upsert(
            TermEntity(id = "202402", name = "2024-2025学年 秋季学期", week1 = "2024-09-02", lastWeek = 4, active = true)
        )
        db.courses().insertAll(
            listOf(CourseEntity(termId = "202402", name = "高等数学", day = 1, start = 1, span = 2, weeksExpanded = "1,2,3,4"))
        )
        settings.markInitCompleted(1)

        assertThat(repo.state.first()).isEqualTo(InitState.INITIALIZED)
        assertThat(db.courses().observeByTerm("202402").first()).hasSize(1)
    }

    @Test
    fun `会话过期时不发业务请求并明确返回重新登录`() = runBlocking {
        auth.session = SessionState.Expired
        seedExisting()

        val result = repo.refreshTimetable()

        assertThat(result).isEqualTo(SyncResult.Failure(SyncFailureKind.SESSION_EXPIRED, com.neuq.tt.domain.model.SyncStep.SESSION))
        assertThat(server.requestCount).isEqualTo(0)
        assertThat(db.courses().observeByTerm("202402").first()).hasSize(1)
    }

    @Test
    fun `网络失败不覆盖已有有效课表`() = runBlocking {
        seedExisting()
        server.enqueue(MockResponse().setResponseCode(500))

        val result = repo.refreshTimetable()

        assertThat(result).isEqualTo(SyncResult.Failure(SyncFailureKind.NETWORK, com.neuq.tt.domain.model.SyncStep.HOME))
        assertThat(db.courses().observeByTerm("202402").first().single().name).isEqualTo("旧课")
    }

    @Test
    fun `解析失败保留旧课表且不返回成功`() = runBlocking {
        seedExisting()
        server.enqueue(MockResponse().setBody("<html><body>登录页已改版</body></html>"))

        val result = repo.refreshTimetable()

        assertThat(result).isEqualTo(SyncResult.Failure(SyncFailureKind.PROTOCOL_CHANGED, com.neuq.tt.domain.model.SyncStep.HOME))
        assertThat(db.courses().observeByTerm("202402").first().single().name).isEqualTo("旧课")
    }

    @Test
    fun `空课表按核心失败处理且不写空数据`() = runBlocking {
        seedExisting()
        enqueueResponse(homeHtml())
        enqueueResponse(semesterHtml())
        enqueueResponse(formHtml())
        enqueueResponse("<script>var noTask=true;</script>")

        val result = repo.refreshTimetable()

        assertThat(result).isEqualTo(SyncResult.Failure(SyncFailureKind.EMPTY_TIMETABLE, com.neuq.tt.domain.model.SyncStep.TIMETABLE))
        assertThat(db.courses().observeByTerm("202402").first().single().name).isEqualTo("旧课")
    }

    @Test
    fun `手动刷新成功保留已有的完成标记`() = runBlocking {
        seedExisting()
        val completedAt = settings.initMarkers.first().completedAt
        enqueueSuccess()

        val result = repo.refreshTimetable()

        assertThat(result).isEqualTo(SyncResult.Success)
        assertThat(settings.initMarkers.first().completedAt).isEqualTo(completedAt)
    }

    @Test
    fun `数据库写入失败返回 DATABASE 而不是同步成功`() = runBlocking {
        seedExisting()
        enqueueSuccess()
        val failing = InitRepositoryImpl(
            auth = auth,
            client = client,
            database = db,
            settings = settings,
            eamsRoot = server.url("/eams/").toString(),
            clock = clock,
            persist = { _, _ -> throw IllegalStateException("disk full") },
        )

        val result = failing.initialize()

        assertThat(result).isEqualTo(SyncResult.Failure(SyncFailureKind.DATABASE, com.neuq.tt.domain.model.SyncStep.PERSISTENCE))
        assertThat(db.courses().observeByTerm("202402").first().single().name).isEqualTo("旧课")
    }

    private suspend fun seedExisting() {
        db.terms().upsert(
            TermEntity(id = "202402", name = "2024-2025学年 秋季学期", week1 = "2024-09-02", lastWeek = 4, active = true)
        )
        db.courses().replaceTerm(
            "202402",
            listOf(CourseEntity(termId = "202402", name = "旧课", day = 1, start = 1, span = 1, weeksExpanded = "1")),
        )
        settings.markInitCompleted(1)
    }

    private fun enqueueSuccess() {
        enqueueResponse(homeHtml())
        enqueueResponse(semesterHtml())
        enqueueResponse(formHtml())
        enqueueResponse(gridHtml())
    }

    private fun enqueueGrid(grid: String) {
        enqueueResponse(homeHtml())
        enqueueResponse(semesterHtml())
        enqueueResponse(formHtml())
        enqueueResponse(grid)
    }

    private fun enqueueResponse(body: String) {
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html; charset=utf-8").setBody(body))
    }

    private fun academicResponse(body: String) = AcademicResponse(
        status = 200,
        url = server.url("/eams/homeExt.action").toString(),
        body = body,
        headers = emptyMap(),
    )

    private fun homeHtml() = """
        <h6 id="teach-week">2024-2025学年 秋季学期 <span>4</span></h6>
        <div>张三 (20230001)</div>
    """.trimIndent()

    private fun semesterHtml() = """
        <select name="semester.id">
          <option value="202402">2024-2025学年 秋季学期</option>
        </select>
    """.trimIndent()

    private fun formHtml() = """
        <script>addInput(form,"ids","20230001");</script>
    """.trimIndent()

    private fun gridHtml() = """
        <script>
        var courseName = '高等数学';
        var teachers = [{name:"王立新"}];
        var actTeachers = [{name:"王立新"}];
        new TaskActivity("高等数学", +"(MATH101)", "A301(学校本部)", "1111111111111111111111",
           index = 0*unitCount+0, index = 0*unitCount+1);
        </script>
    """.trimIndent()

    private fun partialCancellationGrid() = """
        <script>
        var courseName = '大学物理';
        var teachers = [{name:"李老师"}];
        new TaskActivity("大学物理", +"(PHYS101)", "B201(学校本部)", "1111100000000000000000",
           index = 0*unitCount+0);
        new TaskActivity("大学物理", +"(PHYS101)", "停课(学校本部)", "0001000000000000000000",
           index = 0*unitCount+0);
        </script>
    """.trimIndent()

    private fun fullCancellationGrid() = """
        <script>
        var courseName = '体育';
        new TaskActivity("体育", +"(PE101)", "操场(学校本部)", "0011000000000000000000",
           index = 0*unitCount+0);
        new TaskActivity("体育", +"(PE101)", "停课(学校本部)", "0011000000000000000000",
           index = 0*unitCount+0);
        </script>
    """.trimIndent()
}

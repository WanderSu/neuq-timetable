package com.neuq.tt.data.repository

import com.neuq.tt.core.database.AppDatabase
import com.neuq.tt.core.database.CourseEntity
import com.neuq.tt.core.database.TermEntity
import com.neuq.tt.core.datastore.SettingsStore
import com.neuq.tt.core.network.AcademicClient
import com.neuq.tt.core.network.AcademicResponse
import com.neuq.tt.core.network.AuthManager
import com.neuq.tt.core.network.CasLogin
import com.neuq.tt.core.network.CookieStorageException
import com.neuq.tt.core.network.NetworkException
import com.neuq.tt.data.local.Mappers.toEntity
import com.neuq.tt.data.remote.AcademicParseException
import com.neuq.tt.data.remote.GridParser
import com.neuq.tt.data.remote.HomeParser
import com.neuq.tt.data.remote.ParseErrorKind
import com.neuq.tt.data.remote.SemesterParser
import com.neuq.tt.domain.calculator.ScheduleMath
import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.InitState
import com.neuq.tt.domain.model.SessionState
import com.neuq.tt.domain.model.SessionUnavailableReason
import com.neuq.tt.domain.model.SyncFailureKind
import com.neuq.tt.domain.model.SyncResult
import com.neuq.tt.domain.model.SyncStep
import com.neuq.tt.domain.model.Term
import com.neuq.tt.domain.repository.AuthRepository
import com.neuq.tt.domain.repository.InitRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate

/**
 * 复用现有 CAS 会话、HTTP 客户端、解析器与 Room 的核心初始化。
 *
 * 只在全部解析成功后进入写库事务；失败一律不写空课表、不覆盖已有数据。
 * 不保存密码，不触发登录，不输出页面正文或 Cookie。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class InitRepositoryImpl(
    private val auth: AuthRepository,
    private val client: AcademicClient,
    private val database: AppDatabase,
    private val settings: SettingsStore,
    eamsRoot: String = AuthManager.DEFAULT_EAMS_ROOT,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val persist: suspend (TermEntity, List<CourseEntity>) -> Unit = { term, courses ->
        database.replaceActiveTerm(term, courses)
    },
    /* 探活刚请求过 homeExt.action；能复用时就不再重复请求，否则两次相邻请求会被 EAMS 判为「过快点击」。 */
    private val takeProbedHome: () -> AcademicResponse? = { null },
) : InitRepository {

    private val root = eamsRoot.trimEnd('/') + "/"
    private val syncMutex = Mutex()

    override val state: Flow<InitState> = combine(
        settings.initMarkers,
        database.terms().observeActive(),
    ) { markers, term -> markers to term }
        .flatMapLatest { (markers, term) ->
            if (term == null) {
                flowOf(resolveState(markers.completedAt, markers.startedAt, hasTerm = false, hasCourses = false))
            } else {
                database.courses().observeByTerm(term.id).map { courses ->
                    resolveState(
                        completedAt = markers.completedAt,
                        startedAt = markers.startedAt,
                        hasTerm = true,
                        hasCourses = courses.isNotEmpty(),
                    )
                }
            }
        }
        .distinctUntilChanged()

    override suspend fun initialize(): SyncResult = runSync(initialize = true)

    override suspend fun refreshTimetable(): SyncResult {
        if (state.first() != InitState.INITIALIZED) return initialize()
        return runSync(initialize = false)
    }

    private suspend fun runSync(initialize: Boolean): SyncResult {
        if (!syncMutex.tryLock()) return SyncResult.AlreadyRunning
        try {
            val now = clock.millis()
            if (initialize) {
                try {
                    settings.markInitStarted(now)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    return SyncResult.Failure(SyncFailureKind.STORAGE, SyncStep.PERSISTENCE)
                }
            }

            val core = try {
                fetchCore()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: SyncStop) {
                if (initialize) {
                    runCatching { settings.markInitFailed(failure.step.name.lowercase(), clock.millis()) }
                }
                return SyncResult.Failure(failure.kind, failure.step)
            } catch (failure: Exception) {
                if (initialize) {
                    runCatching { settings.markInitFailed(SyncStep.HOME.name.lowercase(), clock.millis()) }
                }
                return SyncResult.Failure(SyncFailureKind.PROTOCOL_CHANGED, SyncStep.HOME)
            }

            try {
                persist(core.term.toEntity(), core.courses.map { it.toEntity(core.term.id) })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (initialize) {
                    runCatching { settings.markInitFailed(SyncStep.PERSISTENCE.name.lowercase(), clock.millis()) }
                }
                return SyncResult.Failure(SyncFailureKind.DATABASE, SyncStep.PERSISTENCE)
            }

            if (!initialize) {
                runCatching { settings.markSyncSuccess(clock.millis()) }
                return SyncResult.Success
            }

            try {
                settings.setSelectedWeek(core.term.lastWeek)
                settings.markInitCompleted(clock.millis())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                return SyncResult.Failure(SyncFailureKind.STORAGE, SyncStep.PERSISTENCE)
            }
            return SyncResult.Success
        } finally {
            syncMutex.unlock()
        }
    }

    private suspend fun fetchCore(): CoreData {
        val session = auth.probe()
        when (session) {
            SessionState.Valid -> Unit
            SessionState.Expired ->
                throw SyncStop(SyncFailureKind.SESSION_EXPIRED, SyncStep.SESSION)
            is SessionState.Unavailable ->
                throw SyncStop(session.reason.toSyncFailure(), SyncStep.SESSION)
        }

        val homeResponse = takeProbedHome() ?: get("homeExt.action", SyncStep.HOME)
        requireUsable(homeResponse, SyncStep.HOME)
        val home = parse(SyncStep.HOME) { HomeParser.parse(homeResponse.body, homeResponse.url) }

        val semesterResponse = get("dataQuery.action?dataType=semester", SyncStep.SEMESTER)
        requireUsable(semesterResponse, SyncStep.SEMESTER)
        val semesters = parse(SyncStep.SEMESTER) { SemesterParser.parse(semesterResponse.body) }
        val currentSemester = SemesterParser.pickCurrent(semesters, home.termName)
            ?: throw SyncStop(SyncFailureKind.PROTOCOL_CHANGED, SyncStep.SEMESTER)

        val formResponse = get("courseTableForStd.action", SyncStep.TIMETABLE)
        requireUsable(formResponse, SyncStep.TIMETABLE)
        val ids = parse(SyncStep.TIMETABLE) { GridParser.parseStudentIds(formResponse.body) }

        val tableResponse = post(
            "courseTableForStd!courseTable.action",
            linkedMapOf(
                "ignoreHead" to "1",
                "setting.kind" to "std",
                "ids" to ids.studentId,
                "startWeek" to "",
                "project.id" to "1",
                "semester.id" to currentSemester.id,
            ),
            SyncStep.TIMETABLE,
        )
        requireUsable(tableResponse, SyncStep.TIMETABLE)
        val courses = parse(SyncStep.TIMETABLE) { GridParser.parse(tableResponse.body) }
        if (courses.isEmpty()) {
            throw SyncStop(SyncFailureKind.EMPTY_TIMETABLE, SyncStep.TIMETABLE)
        }

        val term = buildTerm(home.week, currentSemester.name, currentSemester.id, courses)
        return CoreData(term = term, courses = courses)
    }

    /*
     * AcademicClient 是阻塞 OkHttp，而 initialize() 由 viewModelScope（Dispatchers.Main）拉起。
     * 只有 auth.probe() 自己切了 IO，probe 之后的第一个请求会直接抛
     * NetworkOnMainThreadException，再被 runSync 的兜底归成 PROTOCOL_CHANGED，
     * 表现为「教务页面结构异常」。所有请求在这里统一切到 IO。
     */
    private suspend fun get(path: String, step: SyncStep): AcademicResponse =
        try {
            withContext(Dispatchers.IO) { client.get(root + path) }
        } catch (failure: CookieStorageException) {
            throw SyncStop(SyncFailureKind.STORAGE, step)
        } catch (failure: NetworkException) {
            throw SyncStop(SyncFailureKind.NETWORK, step)
        }

    private suspend fun post(path: String, form: Map<String, String>, step: SyncStep): AcademicResponse =
        try {
            withContext(Dispatchers.IO) { client.postForm(root + path, form) }
        } catch (failure: CookieStorageException) {
            throw SyncStop(SyncFailureKind.STORAGE, step)
        } catch (failure: NetworkException) {
            throw SyncStop(SyncFailureKind.NETWORK, step)
        }

    private fun requireUsable(response: AcademicResponse, step: SyncStep) {
        if (response.status == 429 || CasLogin.isRateLimited(response.body)) {
            throw SyncStop(SyncFailureKind.RATE_LIMITED, step)
        }
        if (response.status == 401 || response.status == 403) {
            if (response.status == 401 || CasLogin.isLoginPage(response.url, response.body)) {
                throw SyncStop(SyncFailureKind.SESSION_EXPIRED, step)
            }
            throw SyncStop(SyncFailureKind.PROTOCOL_CHANGED, step)
        }
        if (response.status !in 200..299) {
            throw SyncStop(
                if (response.status in 500..599) SyncFailureKind.NETWORK else SyncFailureKind.PROTOCOL_CHANGED,
                step,
            )
        }
        if (CasLogin.isLoginPage(response.url, response.body)) {
            throw SyncStop(SyncFailureKind.SESSION_EXPIRED, step)
        }
    }

    private inline fun <T> parse(step: SyncStep, block: () -> T): T =
        try {
            block()
        } catch (failure: AcademicParseException) {
            throw SyncStop(failure.kind.toSyncFailure(), step)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw SyncStop(SyncFailureKind.PROTOCOL_CHANGED, step)
        }

    private fun buildTerm(homeWeek: Int, name: String, id: String, courses: List<Course>): Term {
        val today = LocalDate.now(clock)
        val week1 = ScheduleMath.monday(today).minusWeeks((homeWeek - 1).toLong())
        val maxWeek = courses.flatMap { it.weeks }.maxOrNull() ?: 0
        val total = maxOf(homeWeek, maxWeek, 16).coerceAtMost(26).coerceAtLeast(1)
        val current = ScheduleMath.weekOfDate(today.toString(), week1.toString()).coerceIn(1, total)
        return Term(
            id = id,
            name = name,
            week1 = week1.toString(),
            totalWeeks = total,
            lastWeek = current,
            active = true,
        )
    }

    private fun resolveState(
        completedAt: Long?,
        startedAt: Long?,
        hasTerm: Boolean,
        hasCourses: Boolean,
    ): InitState = when {
        completedAt != null && hasTerm && hasCourses -> InitState.INITIALIZED
        startedAt != null || hasTerm || hasCourses -> InitState.INCOMPLETE
        else -> InitState.NOT_INITIALIZED
    }

    private data class CoreData(val term: Term, val courses: List<Course>)

    /** 内部失败信号：只带类型与步骤，不携带响应正文或异常消息。 */
    private class SyncStop(
        val kind: SyncFailureKind,
        val step: SyncStep,
    ) : Exception()
}

private fun ParseErrorKind.toSyncFailure(): SyncFailureKind = when (this) {
    ParseErrorKind.LOGIN_PAGE -> SyncFailureKind.SESSION_EXPIRED
    ParseErrorKind.RATE_LIMITED -> SyncFailureKind.RATE_LIMITED
    ParseErrorKind.PROTOCOL_CHANGED -> SyncFailureKind.PROTOCOL_CHANGED
}

private fun SessionUnavailableReason.toSyncFailure(): SyncFailureKind = when (this) {
    SessionUnavailableReason.NETWORK -> SyncFailureKind.NETWORK
    SessionUnavailableReason.STORAGE -> SyncFailureKind.STORAGE
    SessionUnavailableReason.RATE_LIMITED -> SyncFailureKind.RATE_LIMITED
    SessionUnavailableReason.PROTOCOL_CHANGED -> SyncFailureKind.PROTOCOL_CHANGED
    SessionUnavailableReason.UNEXPECTED_RESPONSE -> SyncFailureKind.PROTOCOL_CHANGED
}

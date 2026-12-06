package com.neuq.tt

import android.content.Context
import com.neuq.tt.core.database.AppDatabase
import com.neuq.tt.core.datastore.SettingsStore
import com.neuq.tt.core.network.AcademicClient
import com.neuq.tt.core.network.AndroidSecureStoreLegacyCleaner
import com.neuq.tt.core.network.AuthManager
import com.neuq.tt.core.network.PersistentCookieJar
import com.neuq.tt.core.network.SecureStoreCookieStorage
import com.neuq.tt.data.repository.AuthRepositoryImpl
import com.neuq.tt.data.repository.FirstAuthCleanup
import com.neuq.tt.data.repository.InitRepositoryImpl
import com.neuq.tt.data.repository.RoomExamRepository
import com.neuq.tt.data.repository.RoomGradeRepository
import com.neuq.tt.data.repository.RoomTimetableRepository
import com.neuq.tt.data.repository.SettingsRepositoryImpl
import com.neuq.tt.domain.repository.AuthRepository
import com.neuq.tt.domain.repository.ExamRepository
import com.neuq.tt.domain.repository.GradeRepository
import com.neuq.tt.domain.repository.InitRepository
import com.neuq.tt.domain.repository.SettingsRepository
import com.neuq.tt.domain.repository.TimetableRepository

/**
 * 手写依赖容器：应用规模用不上 Hilt（`REFACTOR_PLAN.md` 阶段 1 的取舍），
 * 但 ViewModel 里不能出现 Context，所以由 Application 注入一次静态引用。
 *
 * 只在 [NEUQApplication.onCreate] 里 init 一次；单测里不依赖它，直接向 ViewModel 传假实现。
 */
object AppGraph {

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun requireContext(): Context =
        appContext ?: error("AppGraph 未初始化：应在 NEUQApplication.onCreate 里调用 init()")

    val settingsStore: SettingsStore by lazy { SettingsStore(requireContext()) }

    val database: AppDatabase by lazy { AppDatabase.build(requireContext()) }

    val settingsRepository: SettingsRepository by lazy { SettingsRepositoryImpl(settingsStore) }

    /* 三个业务仓储都落在同一个 Room 库上；阶段 3c 的网络同步由 InitRepository 负责，读取接口保持不变 */
    val timetableRepository: TimetableRepository by lazy {
        RoomTimetableRepository(database.terms(), database.courses())
    }

    val gradeRepository: GradeRepository by lazy { RoomGradeRepository(database.grades()) }

    val examRepository: ExamRepository by lazy { RoomExamRepository(database.exams()) }

    /* 认证只暴露领域契约；首启清理必须发生在首次 CAS 登录请求之前。 */
    private val cookieJar: PersistentCookieJar by lazy {
        PersistentCookieJar(SecureStoreCookieStorage(requireContext()))
    }

    private val academicClient: AcademicClient by lazy { AcademicClient(cookieJar) }

    /* 会话状态集中在 AuthManager：初始化靠它拿首页，登录/探活的状态也由它维护。 */
    private val authManager: AuthManager by lazy { AuthManager(academicClient) }

    private val firstAuthCleanup: FirstAuthCleanup by lazy {
        FirstAuthCleanup(
            terms = database.terms(),
            settings = settingsStore,
            cookieJar = cookieJar,
            legacyCleaner = AndroidSecureStoreLegacyCleaner(requireContext()),
        )
    }

    val authRepository: AuthRepository by lazy {
        AuthRepositoryImpl(authManager, firstAuthCleanup)
    }

    /* 3c：初始化复用同一 CAS 会话与 HTTP 客户端，业务数据只经 Room 落地。 */
    val initRepository: InitRepository by lazy {
        InitRepositoryImpl(
            authRepository,
            academicClient,
            database,
            settingsStore,
            takeProbedHome = authManager::takeProbedHome,
        )
    }
}

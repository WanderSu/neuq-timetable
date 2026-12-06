package com.neuq.tt

import android.content.Context
import com.neuq.tt.core.database.AppDatabase
import com.neuq.tt.core.datastore.SettingsStore
import com.neuq.tt.core.network.AcademicClient
import com.neuq.tt.core.network.AuthManager
import com.neuq.tt.core.network.PersistentCookieJar
import com.neuq.tt.core.network.SecureStoreCookieStorage
import com.neuq.tt.data.repository.AuthRepositoryImpl
import com.neuq.tt.data.repository.RoomExamRepository
import com.neuq.tt.data.repository.RoomGradeRepository
import com.neuq.tt.data.repository.RoomTimetableRepository
import com.neuq.tt.data.repository.SettingsRepositoryImpl
import com.neuq.tt.domain.repository.AuthRepository
import com.neuq.tt.domain.repository.ExamRepository
import com.neuq.tt.domain.repository.GradeRepository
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

    /* 三个业务仓储都落在同一个 Room 库上；阶段 4 接网络后实现换掉，接口保持不变 */
    val timetableRepository: TimetableRepository by lazy {
        RoomTimetableRepository(database.terms(), database.courses())
    }

    val gradeRepository: GradeRepository by lazy { RoomGradeRepository(database.grades()) }

    val examRepository: ExamRepository by lazy { RoomExamRepository(database.exams()) }

    /* 认证只暴露领域契约；原生登录 UI 已在 3b 接入，密码记忆与首启编排留给后续阶段。 */
    private val cookieJar: PersistentCookieJar by lazy {
        PersistentCookieJar(SecureStoreCookieStorage(requireContext()))
    }

    private val academicClient: AcademicClient by lazy { AcademicClient(cookieJar) }

    val authRepository: AuthRepository by lazy {
        AuthRepositoryImpl(AuthManager(academicClient))
    }
}

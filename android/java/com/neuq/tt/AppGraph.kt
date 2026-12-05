package com.neuq.tt

import android.content.Context
import com.neuq.tt.core.database.AppDatabase
import com.neuq.tt.core.datastore.SettingsStore
import com.neuq.tt.data.repository.DemoTimetableRepository
import com.neuq.tt.data.repository.SettingsRepositoryImpl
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

    val timetableRepository: TimetableRepository by lazy { DemoTimetableRepository() }
}

package com.neuq.tt.data.repository

import com.neuq.tt.core.datastore.SettingsStore
import com.neuq.tt.domain.model.AppSettings
import com.neuq.tt.domain.model.ThemeMode
import com.neuq.tt.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow

/** 设置仓储实现：只做转发，业务规则不落在这里。 */
class SettingsRepositoryImpl(private val store: SettingsStore) : SettingsRepository {

    override val settings: Flow<AppSettings> = store.settings

    override suspend fun setThemeMode(mode: ThemeMode) = store.setThemeMode(mode)

    override suspend fun setSelectedWeek(week: Int) = store.setSelectedWeek(week)
}

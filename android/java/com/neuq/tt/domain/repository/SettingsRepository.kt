package com.neuq.tt.domain.repository

import com.neuq.tt.domain.model.AppSettings
import com.neuq.tt.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow

/** 设置读写契约；实现放 data，底层是 DataStore。 */
interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun setThemeMode(mode: ThemeMode)

    suspend fun setSelectedWeek(week: Int)
}

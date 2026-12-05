package com.neuq.tt.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.neuq.tt.domain.model.AppSettings
import com.neuq.tt.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "neuq_settings")

/**
 * 设置的本地存储。阶段 1 只有主题与选中周次，两者都足以证明 DataStore 的读写链路；
 * 阶段 3 把 37 个外观 / 提醒字段按同一套 key 前缀补进来。
 *
 * 构造函数收 `DataStore` 而不是 Context：单测里可以用 `PreferenceDataStoreFactory`
 * 建一份临时文件，不需要 Robolectric。
 */
class SettingsStore(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.settingsDataStore)

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SELECTED_WEEK = intPreferencesKey("selected_week")
    }

    val settings: Flow<AppSettings> = store.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
            AppSettings(
                themeMode = ThemeMode.entries.firstOrNull { it.name == prefs[Keys.THEME_MODE] }
                    ?: ThemeMode.SYSTEM,
                selectedWeek = prefs[Keys.SELECTED_WEEK],
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setSelectedWeek(week: Int) {
        store.edit { it[Keys.SELECTED_WEEK] = week }
    }
}

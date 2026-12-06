package com.neuq.tt.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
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
        val INIT_STATE = stringPreferencesKey("init.state")
        val INIT_STARTED_AT = longPreferencesKey("init.startedAt")
        val INIT_COMPLETED_AT = longPreferencesKey("init.completedAt")
        val INIT_FAILED_STEPS = stringPreferencesKey("init.failedSteps")
        val AUTH_FIRST_CLEANUP_AT = longPreferencesKey("auth.firstCleanupAt")
        val SYNC_LAST_AT = longPreferencesKey("sync.lastAt")
        val SYNC_LAST_RESULT = stringPreferencesKey("sync.lastResult")
    }

    /** 初始化状态判定只需要这两个时间戳；`init.state` 仍是可读的冗余快照。 */
    data class InitMarkers(
        val startedAt: Long? = null,
        val completedAt: Long? = null,
    )

    val settings: Flow<AppSettings> = store.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
            AppSettings(
                themeMode = ThemeMode.entries.firstOrNull { it.name == prefs[Keys.THEME_MODE] }
                    ?: ThemeMode.SYSTEM,
                selectedWeek = prefs[Keys.SELECTED_WEEK],
            )
        }

    val initMarkers: Flow<InitMarkers> = store.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
            InitMarkers(
                startedAt = prefs[Keys.INIT_STARTED_AT],
                completedAt = prefs[Keys.INIT_COMPLETED_AT],
            )
        }

    /** 首次认证清理是否已经成功完成；失败不写这个标记，下一次登录会重试。 */
    val firstAuthCleanupDone: Flow<Boolean> = store.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs -> prefs[Keys.AUTH_FIRST_CLEANUP_AT] != null }

    suspend fun markFirstAuthCleanupDone(at: Long) {
        store.edit { prefs -> prefs[Keys.AUTH_FIRST_CLEANUP_AT] = at }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setSelectedWeek(week: Int) {
        store.edit { it[Keys.SELECTED_WEEK] = week }
    }

    suspend fun markInitStarted(at: Long) {
        store.edit { prefs ->
            prefs[Keys.INIT_STARTED_AT] = at
            prefs[Keys.INIT_STATE] = "INCOMPLETE"
            prefs[Keys.INIT_FAILED_STEPS] = ""
        }
    }

    /** 完成标记只写第一次；后续手动刷新不改写 `init.completedAt`。 */
    suspend fun markInitCompleted(at: Long) {
        store.edit { prefs ->
            prefs[Keys.INIT_STARTED_AT] = prefs[Keys.INIT_STARTED_AT] ?: at
            prefs[Keys.INIT_COMPLETED_AT] = prefs[Keys.INIT_COMPLETED_AT] ?: at
            prefs[Keys.INIT_STATE] = "INITIALIZED"
            prefs[Keys.INIT_FAILED_STEPS] = ""
            prefs[Keys.SYNC_LAST_AT] = at
            prefs[Keys.SYNC_LAST_RESULT] = "success"
        }
    }

    suspend fun markInitFailed(step: String, at: Long) {
        store.edit { prefs ->
            prefs[Keys.INIT_STATE] = "INCOMPLETE"
            prefs[Keys.INIT_STARTED_AT] = prefs[Keys.INIT_STARTED_AT] ?: at
            prefs[Keys.INIT_FAILED_STEPS] = step
        }
    }

    suspend fun markSyncSuccess(at: Long) {
        store.edit { prefs ->
            prefs[Keys.SYNC_LAST_AT] = at
            prefs[Keys.SYNC_LAST_RESULT] = "success"
        }
    }
}

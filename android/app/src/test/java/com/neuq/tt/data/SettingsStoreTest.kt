package com.neuq.tt.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.neuq.tt.core.datastore.SettingsStore
import com.neuq.tt.domain.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** DataStore 读写：用临时文件建一份独立存储，不需要 Android 运行时。 */
class SettingsStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `默认值是跟随系统且没有选中周次`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = SettingsStore(dataStore(scope))
            val settings = store.settings.first()
            assertThat(settings.themeMode).isEqualTo(ThemeMode.SYSTEM)
            assertThat(settings.selectedWeek).isNull()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `写入主题与周次后能读回`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = SettingsStore(dataStore(scope))
            store.setThemeMode(ThemeMode.DARK)
            store.setSelectedWeek(7)

            val settings = store.settings.first()
            assertThat(settings.themeMode).isEqualTo(ThemeMode.DARK)
            assertThat(settings.selectedWeek).isEqualTo(7)
        } finally {
            scope.cancel()
        }
    }

    private fun dataStore(scope: CoroutineScope) = PreferenceDataStoreFactory.create(scope = scope) {
        File(folder.root, "settings-" + System.nanoTime() + ".preferences_pb")
    }
}

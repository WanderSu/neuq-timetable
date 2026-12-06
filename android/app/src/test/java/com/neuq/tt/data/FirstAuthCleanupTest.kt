package com.neuq.tt.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.google.common.truth.Truth.assertThat
import com.neuq.tt.core.database.AppDatabase
import com.neuq.tt.core.database.TermEntity
import com.neuq.tt.core.datastore.SettingsStore
import com.neuq.tt.core.network.CookieStorage
import com.neuq.tt.core.network.CookieStorageException
import com.neuq.tt.core.network.PersistentCookieJar
import com.neuq.tt.core.network.SecureStoreLegacyCleaner
import com.neuq.tt.data.repository.FirstAuthCleanup
import com.neuq.tt.data.repository.FirstAuthCleanupResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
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

private class CleanupStorage : CookieStorage {
    var value: String? = null
    var clearCalls = 0
    var failClear = false

    override fun read(): String? = value

    override fun write(value: String) {
        this.value = value
    }

    override fun clear() {
        clearCalls++
        if (failClear) throw CookieStorageException("clear failed")
        value = null
    }
}

private class FakeLegacyCleaner(var result: Boolean = true) : SecureStoreLegacyCleaner {
    var calls = 0

    override fun clear(): Boolean {
        calls++
        return result
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FirstAuthCleanupTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var settings: SettingsStore
    private lateinit var storage: CleanupStorage
    private lateinit var jar: PersistentCookieJar
    private lateinit var legacy: FakeLegacyCleaner
    private lateinit var cleanup: FirstAuthCleanup

    private val jwxt = "https://jwxt.neuq.edu.cn/eams/homeExt.action".toHttpUrl()
    private val home = "https://jwxt.neuq.edu.cn/eams/homeExt.action".toHttpUrl()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(Dispatchers.IO + Job())
        settings = SettingsStore(
            PreferenceDataStoreFactory.create(scope = scope) {
                File(folder.root, "first-auth-" + System.nanoTime() + ".preferences_pb")
            }
        )
        storage = CleanupStorage()
        jar = PersistentCookieJar(storage, allowedHosts = setOf(jwxt.host))
        legacy = FakeLegacyCleaner()
        cleanup = FirstAuthCleanup(
            terms = db.terms(),
            settings = settings,
            cookieJar = jar,
            legacyCleaner = legacy,
            clock = { 123L },
        )
    }

    @After
    fun tearDown() {
        db.close()
        scope.cancel()
    }

    @Test
    fun `首次认证前清理同时清 CookieJar 内存 持久化和旧键并写完成标记`() = runBlocking {
        jar.saveFromResponse(jwxt, listOf("CASTGC=old; Path=/; HttpOnly"))

        val result = cleanup.prepareIfNeeded()

        assertThat(result).isEqualTo(FirstAuthCleanupResult.DONE)
        assertThat(jar.snapshot()).isEmpty()
        assertThat(jar.headerFor(home)).isNull()
        assertThat(storage.value).isNull()
        assertThat(storage.clearCalls).isEqualTo(1)
        assertThat(legacy.calls).isEqualTo(1)
        assertThat(settings.firstAuthCleanupDone.first()).isTrue()
    }

    @Test
    fun `首次登录失败后重试不会再次清理新 Cookie`() = runBlocking {
        jar.saveFromResponse(jwxt, listOf("CASTGC=old; Path=/; HttpOnly"))
        assertThat(cleanup.prepareIfNeeded()).isEqualTo(FirstAuthCleanupResult.DONE)

        /* 模拟首次登录失败后 CAS 已经写入了新的会话 Cookie，重试时不能再清掉它。 */
        jar.saveFromResponse(jwxt, listOf("CASTGC=new; Path=/; HttpOnly"))
        val retry = cleanup.prepareIfNeeded()

        assertThat(retry).isEqualTo(FirstAuthCleanupResult.ALREADY_DONE)
        assertThat(jar.headerFor(home)).isEqualTo("CASTGC=new")
        assertThat(storage.value).isNotNull()
        assertThat(storage.clearCalls).isEqualTo(1)
        assertThat(legacy.calls).isEqualTo(1)
    }

    @Test
    fun `INCOMPLETE 续跑用户不触发首次清理`() = runBlocking {
        settings.markInitStarted(1)
        jar.saveFromResponse(jwxt, listOf("CASTGC=keep; Path=/; HttpOnly"))

        val result = cleanup.prepareIfNeeded()

        assertThat(result).isEqualTo(FirstAuthCleanupResult.NOT_APPLICABLE)
        assertThat(jar.headerFor(home)).isEqualTo("CASTGC=keep")
        assertThat(legacy.calls).isEqualTo(0)
        assertThat(settings.firstAuthCleanupDone.first()).isFalse()
    }

    @Test
    fun `已初始化用户不触发首次清理`() = runBlocking {
        settings.markInitCompleted(1)
        jar.saveFromResponse(jwxt, listOf("CASTGC=keep; Path=/; HttpOnly"))

        val result = cleanup.prepareIfNeeded()

        assertThat(result).isEqualTo(FirstAuthCleanupResult.NOT_APPLICABLE)
        assertThat(jar.headerFor(home)).isEqualTo("CASTGC=keep")
        assertThat(legacy.calls).isEqualTo(0)
    }

    @Test
    fun `Room 已有学期时按非首次安装处理`() = runBlocking {
        db.terms().upsert(TermEntity(id = "202402", name = "旧学期", week1 = "2024-09-02", active = true))
        jar.saveFromResponse(jwxt, listOf("CASTGC=keep; Path=/; HttpOnly"))

        val result = cleanup.prepareIfNeeded()

        assertThat(result).isEqualTo(FirstAuthCleanupResult.NOT_APPLICABLE)
        assertThat(jar.headerFor(home)).isEqualTo("CASTGC=keep")
        assertThat(legacy.calls).isEqualTo(0)
    }

    @Test
    fun `旧键清理失败不写完成标记且下次重试仍会清理`() = runBlocking {
        legacy.result = false
        jar.saveFromResponse(jwxt, listOf("CASTGC=old; Path=/; HttpOnly"))

        val first = cleanup.prepareIfNeeded()

        assertThat(first).isEqualTo(FirstAuthCleanupResult.FAILED)
        assertThat(settings.firstAuthCleanupDone.first()).isFalse()
        assertThat(legacy.calls).isEqualTo(1)

        legacy.result = true
        val second = cleanup.prepareIfNeeded()

        assertThat(second).isEqualTo(FirstAuthCleanupResult.DONE)
        assertThat(settings.firstAuthCleanupDone.first()).isTrue()
        assertThat(legacy.calls).isEqualTo(2)
    }

    @Test
    fun `CookieJar 持久化删除失败时清理失败`() = runBlocking {
        storage.failClear = true
        jar.saveFromResponse(jwxt, listOf("CASTGC=old; Path=/; HttpOnly"))

        val result = cleanup.prepareIfNeeded()

        assertThat(result).isEqualTo(FirstAuthCleanupResult.FAILED)
        assertThat(settings.firstAuthCleanupDone.first()).isFalse()
        assertThat(legacy.calls).isEqualTo(0)
    }
}

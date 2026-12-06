package com.neuq.tt.data.repository

import com.neuq.tt.core.database.TermDao
import com.neuq.tt.core.datastore.SettingsStore
import com.neuq.tt.core.network.PersistentCookieJar
import com.neuq.tt.core.network.SecureStoreLegacyCleaner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** 首次认证清理的结果；只有 [DONE] / [ALREADY_DONE] 表示可以继续登录。 */
enum class FirstAuthCleanupResult {
    DONE,
    ALREADY_DONE,
    NOT_APPLICABLE,
    FAILED,
}

/**
 * 首次安装、首次认证前的旧凭据清理。
 *
 * 触发条件严格限定为「没有完成标记 + 没有 init 时间戳 + Room 里没有学期」，
 * 也就是 [com.neuq.tt.domain.model.InitState.NOT_INITIALIZED] 的首次路径。
 * `INCOMPLETE` 续跑与已初始化用户直接跳过。
 *
 * CookieJar 在构造时已经 `load()` 到内存；因此必须通过同一个实例 [PersistentCookieJar.clear]，
 * 不能只删 SecureStore 的磁盘键，否则内存里的旧 CAS Cookie 仍会被登录请求带出去。
 * 一次性完成标记只在内存、磁盘、旧键都清完后才写入；失败时登录流程不得继续。
 */
class FirstAuthCleanup(
    private val terms: TermDao,
    private val settings: SettingsStore,
    private val cookieJar: PersistentCookieJar,
    private val legacyCleaner: SecureStoreLegacyCleaner,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    suspend fun prepareIfNeeded(): FirstAuthCleanupResult {
        if (settings.firstAuthCleanupDone.first()) return FirstAuthCleanupResult.ALREADY_DONE

        val markers = settings.initMarkers.first()
        if (markers.startedAt != null || markers.completedAt != null) {
            return FirstAuthCleanupResult.NOT_APPLICABLE
        }

        /* 与 InitState 判定一致：只要库内已经有学期，就不是首次安装，不能清掉后续会话。 */
        if (terms.observeAll().first().isNotEmpty()) {
            return FirstAuthCleanupResult.NOT_APPLICABLE
        }

        return try {
            cookieJar.clear()
            if (!legacyCleaner.clear()) {
                FirstAuthCleanupResult.FAILED
            } else {
                settings.markFirstAuthCleanupDone(clock())
                FirstAuthCleanupResult.DONE
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            FirstAuthCleanupResult.FAILED
        }
    }
}

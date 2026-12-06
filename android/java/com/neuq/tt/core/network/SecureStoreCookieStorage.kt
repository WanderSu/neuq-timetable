package com.neuq.tt.core.network

import android.content.Context
import com.neuq.tt.SecureStore

/**
 * 把 Cookie 的 JSON 交给现有 `SecureStore`（Keystore RSA 包装随机 AES-128-GCM）。
 *
 * 使用独立键 `jar_v2`：与旧版 `SecureStore("jar")` 严格隔离，本层从不读取旧 jar，
 * 也不读旧明文 `SharedPreferences("neuq_cookies")`。首次初始化的认证清理需要同时删除
 * `jar`、`jar_v2`、`pwd` 三者（见 `INITIALIZATION.md`）。
 */
class SecureStoreCookieStorage(context: Context) : CookieStorage {

    private val appContext = context.applicationContext

    override fun read(): String? =
        SecureStore.getString(appContext, KEY).takeIf { it.isNotEmpty() }

    override fun write(value: String) {
        /* 写入失败必须让上层知道：不降级明文、不静默吞掉，异常里也不带 Cookie 内容。 */
        if (!SecureStore.putString(appContext, KEY, value)) {
            throw CookieStorageException("cookie storage write failed")
        }
    }

    override fun clear() {
        /* 删除必须同步落盘；失败时抛给 CookieJar，不能留下「内存已清、磁盘还有」的假状态。 */
        if (!SecureStore.removeChecked(appContext, KEY)) {
            throw CookieStorageException("cookie storage clear failed")
        }
    }

    companion object {
        const val KEY = "jar_v2"
    }
}

package com.neuq.tt.core.network

import android.content.Context
import com.neuq.tt.SecureStore

/**
 * 把 Cookie 的 JSON 交给现有 `SecureStore`（Keystore RSA 包装随机 AES-128-GCM）。
 * 键名沿用旧版的 `jar`，这样「首次初始化清认证」用同一个键就能把旧值一起清掉，
 * 但本层**从不读取**旧版明文 `neuq_cookies` 里的内容。
 */
class SecureStoreCookieStorage(context: Context) : CookieStorage {

    private val appContext = context.applicationContext

    override fun read(): String? =
        SecureStore.getString(appContext, KEY).takeIf { it.isNotEmpty() }

    override fun write(value: String) {
        SecureStore.putString(appContext, KEY, value)
    }

    override fun clear() {
        SecureStore.remove(appContext, KEY)
    }

    companion object {
        const val KEY = "jar"
    }
}

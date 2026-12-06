package com.neuq.tt.core.network

import android.content.Context
import com.neuq.tt.SecureStore

/**
 * 首次认证前要删掉的旧凭据键。
 *
 * 只删除，不读取、不恢复：`jar` 是旧版 Cookie，`pwd` 是旧版保存的密码，
 * `jar_v2` 是当前 CookieJar 的持久化键。清理必须同步确认落盘结果。
 */
fun interface SecureStoreLegacyCleaner {
    fun clear(): Boolean
}

class AndroidSecureStoreLegacyCleaner(context: Context) : SecureStoreLegacyCleaner {

    private val appContext = context.applicationContext

    override fun clear(): Boolean {
        /* 三个键都要尝试删除；返回聚合结果，不能因为前一个失败就跳过后面的键。 */
        val jar = SecureStore.removeChecked(appContext, "jar")
        val jarV2 = SecureStore.removeChecked(appContext, "jar_v2")
        val pwd = SecureStore.removeChecked(appContext, "pwd")
        return jar && jarV2 && pwd
    }
}

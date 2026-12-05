package com.neuq.tt.platform.widget

import android.content.Context

/**
 * 桌面组件快照的唯一写入口。
 *
 * 阶段 1 只固定「写到哪儿」：prefs 名 `neuq_widget`、键 `data`、内容是 JSON 文本；
 * 四个 RemoteViews 组件与 `WidgetData.java` 的读取逻辑不改，继续读同一份。
 * 真正按 `docs/widget-snapshot-contract.md` 生成整份 JSON 在阶段 3 落地——
 * 现在提前写死位置，是为了让后来的人不会另起一份 prefs。
 */
object WidgetSnapshotWriter {

    const val PREFS_NAME = "neuq_widget"

    const val KEY_DATA = "data"

    /** 原样写入一份快照 JSON；字段契约见 docs/widget-snapshot-contract.md。 */
    fun write(context: Context, json: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DATA, json)
            .apply()
    }

    /** 读回当前快照，供组件预览与测试对拍。 */
    fun read(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DATA, null)
}

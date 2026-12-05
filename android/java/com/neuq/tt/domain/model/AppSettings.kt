package com.neuq.tt.domain.model

/** 主题三态：跟随系统 / 强制浅色 / 强制深色。 */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * 设置里目前只用到的字段。
 *
 * 阶段 3 会把 37 个外观 / 提醒字段整体搬进 DataStore，届时仍然经由这个模型对外，
 * 页面与 ViewModel 不需要知道存储细节。
 */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val selectedWeek: Int? = null,
)

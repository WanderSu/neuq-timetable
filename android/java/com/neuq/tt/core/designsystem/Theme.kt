package com.neuq.tt.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.neuq.tt.domain.model.ThemeMode

private val LightScheme = lightColorScheme(
    primary = LightTokens.accent,
    background = Color(0xFFF4F5F9),
    surface = Color(0xFFFFFFFF),
    onPrimary = Color.White,
)

private val DarkScheme = darkColorScheme(
    primary = DarkTokens.accent,
    background = Color(0xFF111318),
    surface = Color(0xFF1C1F26),
    onPrimary = Color(0xFF10131A),
)

/** 三态主题：SYSTEM 跟随系统，LIGHT / DARK 强制。 */
@Composable
fun NeuqTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(LocalTokens provides if (dark) DarkTokens else LightTokens) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            content = content,
        )
    }
}

package com.neuq.tt.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 把现有 CSS 变量（`--tt-cell-h`、`--v5-card`、`--tt-ui-text` …）收敛成一份令牌。
 *
 * 换主题 = 换一份 [AppTokens]，与旧版「改一个 CSS 变量全页跟」等价；
 * 37 个外观项在阶段 3 接 DataStore，接上之前这里就是默认值。
 */
@Immutable
data class AppTokens(
    val card: Color,
    val cardAlpha: Float,
    val textPrimary: Color,
    val textSecondary: Color,
    val gridText: Color,
    val gridTimeText: Color,
    val accent: Color,
    val divider: Color,
    val cellHeight: Dp,
    val cellCorner: Dp,
    val cellAlpha: Float,
    val headFont: TextUnit,
    val courseFont: TextUnit,
)

val LightTokens = AppTokens(
    card = Color(0xFFFFFFFF),
    cardAlpha = 0.72f,
    textPrimary = Color(0xFF1B1D22),
    textSecondary = Color(0xFF6B7280),
    gridText = Color(0xFF1B1D22),
    gridTimeText = Color(0xFF8A8F98),
    accent = Color(0xFF2F63D6),
    divider = Color(0x140E2340),
    cellHeight = 46.dp,
    cellCorner = 5.dp,
    cellAlpha = 1f,
    headFont = 12.sp,
    courseFont = 10.sp,
)

val DarkTokens = AppTokens(
    card = Color(0xFF1C1F26),
    cardAlpha = 0.58f,
    textPrimary = Color(0xFFECEDF0),
    textSecondary = Color(0xFF9AA0AB),
    gridText = Color(0xFFECEDF0),
    gridTimeText = Color(0xFF7C828D),
    accent = Color(0xFF7EA2F0),
    divider = Color(0x16FFFFFF),
    cellHeight = 46.dp,
    cellCorner = 5.dp,
    cellAlpha = 1f,
    headFont = 12.sp,
    courseFont = 10.sp,
)

val LocalTokens = staticCompositionLocalOf { LightTokens }

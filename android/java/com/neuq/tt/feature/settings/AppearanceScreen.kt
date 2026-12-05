package com.neuq.tt.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neuq.tt.core.designsystem.GlassCard
import com.neuq.tt.core.designsystem.LocalTokens
import com.neuq.tt.domain.model.ThemeMode

/**
 * 二级页示例：上方固定预览、下方设置项。
 *
 * 预览复用真实的 `GridCell` 与令牌，不另画一套缩影——这条在 `ARCHITECTURE.md`
 * 第 5 节里写死了，阶段 5 的外观页继续沿用同一个组件。
 */
@Composable
fun AppearanceScreen(
    themeMode: ThemeMode,
    onSelectTheme: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTokens.current
    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("预览", fontSize = tokens.headFont, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .height(tokens.cellHeight)
                    .clip(RoundedCornerShape(tokens.cellCorner))
                    .background(tokens.accent.copy(alpha = 0.9f))
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("高等数学 · 教一楼 305", color = androidx.compose.ui.graphics.Color.White, fontSize = tokens.courseFont)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .height(tokens.cellHeight / 2)
                    .clip(RoundedCornerShape(tokens.cellCorner))
                    .background(tokens.divider.copy(alpha = 0.3f)),
            )
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("深色模式", fontSize = tokens.headFont, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary)
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themeMode == mode,
                        onClick = { onSelectTheme(mode) },
                        label = { Text(mode.label()) },
                    )
                }
            }
        }
    }
}

private fun ThemeMode.label(): String = when (this) {
    ThemeMode.SYSTEM -> "跟随系统"
    ThemeMode.LIGHT -> "浅色"
    ThemeMode.DARK -> "深色"
}

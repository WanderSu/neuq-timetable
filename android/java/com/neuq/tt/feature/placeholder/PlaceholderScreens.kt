package com.neuq.tt.feature.placeholder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neuq.tt.core.designsystem.GlassCard
import com.neuq.tt.core.designsystem.LocalTokens

/**
 * 阶段 1 的占位页：只证明导航与主题可用，业务在后续阶段逐个替换。
 * 每个占位页都写清「谁来填」，避免后面忘了这块是空的。
 */
@Composable
fun PlaceholderScreen(
    title: String,
    stageNote: String,
    modifier: Modifier = Modifier,
    onOpenLegacy: (() -> Unit)? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val tokens = LocalTokens.current
    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(title, fontSize = tokens.headFont, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary)
            Text(stageNote, fontSize = tokens.courseFont, color = tokens.textSecondary, modifier = Modifier.padding(top = 6.dp))
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel) }
            }
        }
        if (onOpenLegacy != null) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("旧版页面仍然可用", fontSize = tokens.headFont, color = tokens.textPrimary)
                Text(
                    "原生页面还没覆盖到这里，可以直接打开旧版 WebView 页面，数据互通。",
                    fontSize = tokens.courseFont,
                    color = tokens.textSecondary,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
                TextButton(onClick = onOpenLegacy) { Text("打开旧版课表") }
            }
        }
    }
}

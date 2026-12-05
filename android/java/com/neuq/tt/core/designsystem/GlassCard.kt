package com.neuq.tt.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * 卡片。旧版靠 CSS `backdrop-filter` 做液态玻璃；Compose 只有 API 31+ 才有
 * `Modifier.blur` / RenderEffect，且模糊背景需要额外实现，所以这里先用
 * 「半透明底 + 1dp 描边」的等价近似（API 21–30 本来就是这条退路）。
 * 视觉对照结论记在 `docs/glass-parity.md`。
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalTokens.current
    val shape = remember { RoundedCornerShape(18.dp) }
    Column(
        modifier = modifier
            .clip(shape)
            .background(tokens.card.copy(alpha = tokens.cardAlpha))
            .border(1.dp, tokens.divider, shape)
            .padding(contentPadding),
        content = content,
    )
}

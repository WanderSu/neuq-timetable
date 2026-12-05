package com.neuq.tt.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 课表网格里的一块课程。高度由行高与跨度撑开，圆角与字号都取令牌。 */
@Composable
fun GridCell(
    title: String,
    subtitle: String,
    tint: Color,
    modifier: Modifier = Modifier,
    alpha: Float = 0.92f,
) {
    val tokens = LocalTokens.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(tokens.cellCorner))
            .background(tint.copy(alpha = alpha))
            .padding(horizontal = 3.dp, vertical = 2.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        Text(
            text = if (subtitle.isBlank()) title else "$title\n$subtitle",
            color = Color.White,
            fontSize = tokens.courseFont,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

package com.neuq.tt.feature.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neuq.tt.core.designsystem.GlassCard
import com.neuq.tt.core.designsystem.GridCell
import com.neuq.tt.core.designsystem.LocalTokens
import com.neuq.tt.domain.calculator.ScheduleCalculator
import com.neuq.tt.domain.model.Course
import kotlin.math.abs

private val COURSE_COLORS = listOf(
    Color(0xFF4C7CF3), Color(0xFF3AA981), Color(0xFFE0833B), Color(0xFF9B6BDF),
    Color(0xFFD15E7A), Color(0xFF3E9CC4), Color(0xFF7C8B4C),
)

private val DAY_LABELS = listOf("一", "二", "三", "四", "五", "六", "日")

/**
 * 阶段 1 的课表页：用假数据把「周次选择 → 网格 → 课程块」这条渲染链路跑通。
 *
 * 真正的周次裁剪、隐藏格、考试叠加都在 domain（`ScheduleCalculator`），这里只画。
 */
@Composable
fun TimetableScreen(
    state: TimetableUiState,
    onEvent: (TimetableEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTokens.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.termName.ifBlank { "尚未同步学期" },
                        fontSize = tokens.headFont,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                    )
                    Text(
                        text = if (state.loading) "同步中…" else "共 ${state.totalWeeks} 周 · 演示数据",
                        fontSize = tokens.courseFont,
                        color = tokens.textSecondary,
                    )
                }
                TextButton(onClick = { onEvent(TimetableEvent.SelectWeek(state.week - 1)) }) { Text("上一周") }
                Text("第 ${state.week} 周", color = tokens.textPrimary, fontSize = tokens.headFont)
                TextButton(onClick = { onEvent(TimetableEvent.SelectWeek(state.week + 1)) }) { Text("下一周") }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
            WeekHeader()
            Spacer(Modifier.height(4.dp))
            WeekGrid(state)
        }
    }
}

@Composable
private fun WeekHeader() {
    val tokens = LocalTokens.current
    Row(modifier = Modifier.fillMaxWidth()) {
        Spacer(Modifier.width(26.dp))
        DAY_LABELS.forEach { label ->
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(label, fontSize = tokens.headFont, color = tokens.textSecondary)
            }
        }
    }
}

@Composable
private fun WeekGrid(state: TimetableUiState) {
    val tokens = LocalTokens.current
    val cellHeight = tokens.cellHeight
    Row(modifier = Modifier.fillMaxWidth()) {
        // 左侧节次列
        Column {
            repeat(ScheduleCalculator.SLOTS_PER_DAY) { index ->
                Box(
                    modifier = Modifier.height(cellHeight).width(26.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${index + 1}", fontSize = tokens.courseFont, color = tokens.gridTimeText)
                }
            }
        }
        DAY_LABELS.forEachIndexed { dayIndex, _ ->
            val day = dayIndex + 1
            val courses = rememberCoursesForDay(state, day)
            Column(modifier = Modifier.weight(1f).padding(horizontal = 1.dp)) {
                var slot = 1
                while (slot <= ScheduleCalculator.SLOTS_PER_DAY) {
                    val course = courses.firstOrNull { it.startSlot == slot }
                    if (course == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(cellHeight - 1.dp)
                                .clip(RoundedCornerShape(tokens.cellCorner))
                                .background(tokens.divider.copy(alpha = 0.25f)),
                        )
                        slot += 1
                    } else {
                        GridCell(
                            title = course.name,
                            subtitle = course.place,
                            tint = COURSE_COLORS[abs(course.colorIndex) % COURSE_COLORS.size],
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(cellHeight * course.span - 1.dp),
                            alpha = 0.92f,
                        )
                        slot = course.endSlot + 1
                    }
                }
            }
        }
    }
}

private fun rememberCoursesForDay(state: TimetableUiState, day: Int): List<Course> =
    state.dayCourses.getOrNull(day - 1).orEmpty()

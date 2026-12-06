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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neuq.tt.core.designsystem.GlassCard
import com.neuq.tt.core.designsystem.LocalTokens
import com.neuq.tt.domain.calculator.ScheduleCalculator
import com.neuq.tt.domain.calculator.ScheduleMath
import com.neuq.tt.domain.model.Course

private val COURSE_COLORS = listOf(
    Color(0xFF4C7CF3), Color(0xFF3AA981), Color(0xFFE0833B), Color(0xFF9B6BDF),
    Color(0xFFD15E7A), Color(0xFF3E9CC4), Color(0xFF7C8B4C),
)

private val DAY_LABELS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/**
 * 原生课表主页：按天纵向排列，优先保证手机宽度下课程名、教师和地点可读。
 *
 * 数据全部来自 Room 快照；周次裁剪与节次标签由 [ScheduleCalculator] 负责，
 * 这里只渲染，不生成任何演示课程。
 */
@Composable
fun TimetableScreen(
    state: TimetableUiState,
    onEvent: (TimetableEvent) -> Unit,
    onRelogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTokens.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.termName.ifBlank { "尚未同步学期" },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                    )
                    Text(
                        text = if (state.syncing) "同步中…" else "共 ${state.totalWeeks} 周",
                        fontSize = tokens.courseFont,
                        color = tokens.textSecondary,
                    )
                }
                TextButton(
                    onClick = { onEvent(TimetableEvent.Refresh) },
                    enabled = !state.syncing,
                ) { Text(if (state.syncing) "同步中" else "刷新") }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { onEvent(TimetableEvent.SelectWeek(state.week - 1)) },
                    enabled = state.week > 1,
                ) { Text("上一周") }
                Text(
                    text = "第 ${state.week} 周",
                    modifier = Modifier.weight(1f),
                    color = tokens.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                )
                TextButton(
                    onClick = { onEvent(TimetableEvent.SelectWeek(state.week + 1)) },
                    enabled = state.week < state.totalWeeks,
                ) { Text("下一周") }
            }
        }

        state.banner?.let { message ->
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = message,
                        modifier = Modifier.weight(1f),
                        color = tokens.textPrimary,
                        fontSize = 13.sp,
                    )
                    when (state.bannerAction) {
                        TimetableBannerAction.RETRY -> TextButton(
                            onClick = { onEvent(TimetableEvent.Refresh) },
                        ) { Text("重试") }
                        TimetableBannerAction.LOGIN -> TextButton(onClick = onRelogin) { Text("重新登录") }
                        null -> TextButton(
                            onClick = { onEvent(TimetableEvent.DismissBanner) },
                        ) { Text("知道了") }
                    }
                }
            }
        }

        when {
            state.loading -> GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("正在读取本地课表", color = tokens.textSecondary)
                }
            }

            else -> LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.courseCount == 0) {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("本学期课表为空", color = tokens.textPrimary, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(4.dp))
                                Text("可以点刷新重新读取教务课表。", color = tokens.textSecondary, fontSize = tokens.courseFont)
                                TextButton(onClick = { onEvent(TimetableEvent.Refresh) }) { Text("刷新课表") }
                            }
                        }
                    }
                }
                items(DAY_LABELS.size) { index ->
                    DayCard(
                        label = DAY_LABELS[index],
                        courses = state.dayCourses.getOrNull(index).orEmpty(),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayCard(label: String, courses: List<Course>) {
    val tokens = LocalTokens.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                color = tokens.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (courses.isEmpty()) "无课" else "${courses.size} 门",
                color = tokens.textSecondary,
                fontSize = tokens.courseFont,
            )
        }
        if (courses.isEmpty()) {
            Text(
                text = "当前周没有课程",
                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                color = tokens.textSecondary,
                fontSize = tokens.courseFont,
            )
        } else {
            courses.forEach { course ->
                CourseRow(course)
            }
        }
    }
}

@Composable
private fun CourseRow(course: Course) {
    val tokens = LocalTokens.current
    val color = if (course.cancelled) {
        Color(0xFFB05252)
    } else {
        COURSE_COLORS[course.name.hashCode().absoluteValue() % COURSE_COLORS.size]
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .width(3.dp)
                .height(34.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (course.cancelled) {
                    Text(
                        text = "停课",
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(color.copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        color = color,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = course.name,
                    color = if (course.cancelled) tokens.textSecondary else tokens.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (course.cancelled) TextDecoration.LineThrough else TextDecoration.None,
                )
            }
            Text(
                text = buildString {
                    append("第 ")
                    append(ScheduleCalculator.slotLabel(course.startSlot, course.endSlot))
                    append(" 节")
                    val range = ScheduleMath.periodRange(course.startSlot, course.span)
                    if (range.isNotBlank()) {
                        append(" · ")
                        append(range)
                    }
                },
                color = if (course.cancelled) tokens.textSecondary else tokens.accent,
                fontSize = tokens.courseFont,
            )
            val detail = listOf(course.teacher, course.place)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (detail.isNotBlank()) {
                Text(detail, color = tokens.textSecondary, fontSize = tokens.courseFont)
            }
        }
    }
}

private fun Int.absoluteValue(): Int = if (this == Int.MIN_VALUE) 0 else kotlin.math.abs(this)

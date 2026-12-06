package com.neuq.tt.feature.timetable

import androidx.compose.runtime.Immutable
import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.ThemeMode

/** 横幅上的可执行动作；只描述下一步，不携带异常文本。 */
enum class TimetableBannerAction {
    RETRY,
    LOGIN,
}

/**
 * 课表页的完整状态：界面只读它、不自己算。
 *
 * `grid` 与 `dayCourses` 都是已经裁好周次的产物；一次性提示放 [banner]，
 * 消费后由事件清掉。界面不使用硬编码课程，所有课程都来自 Room 快照。
 */
@Immutable
data class TimetableUiState(
    val termId: String = "",
    val termName: String = "",
    val week: Int = 1,
    val totalWeeks: Int = 20,
    val grid: List<List<Course?>> = emptyList(),
    val dayCourses: List<List<Course>> = emptyList(),
    val courseCount: Int = 0,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val loading: Boolean = true,
    val syncing: Boolean = false,
    val banner: String? = null,
    val bannerAction: TimetableBannerAction? = null,
) {
    companion object {
        val Loading = TimetableUiState(loading = true)
    }
}

/** 用户事件：界面只发这些，状态怎么变由 ViewModel 决定。 */
sealed interface TimetableEvent {
    data class SelectWeek(val week: Int) : TimetableEvent
    data object Refresh : TimetableEvent
    data class SetThemeMode(val mode: ThemeMode) : TimetableEvent
    data object DismissBanner : TimetableEvent
}

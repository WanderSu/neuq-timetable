package com.neuq.tt.feature.timetable

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neuq.tt.domain.calculator.ScheduleCalculator
import com.neuq.tt.domain.model.AppSettings
import com.neuq.tt.domain.model.TimetableSnapshot
import com.neuq.tt.domain.repository.SettingsRepository
import com.neuq.tt.domain.repository.TimetableRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 单向数据流：事件进 → 状态出。
 *
 * 依赖由外部注入（Activity 里的工厂 / 单测），feature 不认识 AppGraph、不碰 Context，
 * 这样「feature ✗→ data」那条依赖方向才守得住。
 */
class TimetableViewModel(
    private val timetable: TimetableRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(TimetableUiState.Loading)
    val state: StateFlow<TimetableUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<TimetableEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<TimetableEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            combine(timetable.snapshot, settings.settings) { snapshot, cfg -> reduce(snapshot, cfg) }
                .catch { e -> _state.update { it.copy(loading = false, banner = "读取课表失败：${e.message}") } }
                .collect { next -> _state.value = next }
        }
        refresh()
    }

    fun onEvent(event: TimetableEvent) {
        _events.tryEmit(event)
        when (event) {
            is TimetableEvent.SelectWeek -> viewModelScope.launch {
                settings.setSelectedWeek(event.week)
            }
            TimetableEvent.Refresh -> refresh()
            is TimetableEvent.SetThemeMode -> viewModelScope.launch {
                settings.setThemeMode(event.mode)
            }
            TimetableEvent.DismissBanner -> _state.update { it.copy(banner = null) }
        }
    }

    private fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            runCatching { timetable.refresh() }
                .onFailure { e -> _state.update { it.copy(loading = false, banner = "同步失败：${e.message}") } }
                .onSuccess { _state.update { it.copy(loading = false) } }
        }
    }

    /** 纯函数：状态 = f(快照, 设置)。放在这里而不是界面里，方便直接断言。 */
    private fun reduce(snapshot: TimetableSnapshot, cfg: AppSettings): TimetableUiState {
        val total = snapshot.totalWeeks
        val week = ScheduleCalculator.clampWeek(cfg.selectedWeek ?: snapshot.currentWeek, total)
        return TimetableUiState(
            termName = snapshot.term?.name.orEmpty(),
            week = week,
            totalWeeks = total,
            grid = ScheduleCalculator.weekGrid(snapshot, week),
            dayCourses = (1..ScheduleCalculator.DAYS_PER_WEEK).map {
                ScheduleCalculator.coursesOn(snapshot, week, it)
            },
            themeMode = cfg.themeMode,
            loading = false,
            banner = _state.value.banner,
        )
    }
}

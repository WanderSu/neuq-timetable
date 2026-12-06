package com.neuq.tt.feature.timetable

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neuq.tt.domain.calculator.ScheduleCalculator
import com.neuq.tt.domain.model.AppSettings
import com.neuq.tt.domain.model.SyncFailureKind
import com.neuq.tt.domain.model.SyncResult
import com.neuq.tt.domain.model.SyncStep
import com.neuq.tt.domain.model.TimetableSnapshot
import com.neuq.tt.domain.repository.InitRepository
import com.neuq.tt.domain.repository.SettingsRepository
import com.neuq.tt.domain.repository.TimetableRepository
import com.neuq.tt.feature.init.syncFailureText
import kotlinx.coroutines.CancellationException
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
 * 课表页单向数据流：Room 快照进，渲染状态出；只有在用户点刷新时才发起同步。
 * 冷启动不自动打教务接口，避免每次启动都要求网络或登录。
 */
class TimetableViewModel(
    private val timetable: TimetableRepository,
    private val settings: SettingsRepository,
    private val init: InitRepository? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(TimetableUiState.Loading)
    val state: StateFlow<TimetableUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<TimetableEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<TimetableEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            combine(timetable.snapshot, settings.settings) { snapshot, cfg -> reduce(snapshot, cfg) }
                .catch {
                    _state.update {
                        it.copy(
                            loading = false,
                            banner = "读取本地课表失败，请稍后重试",
                            bannerAction = null,
                        )
                    }
                }
                .collect { next ->
                    _state.update { current ->
                        next.copy(
                            syncing = current.syncing,
                            banner = current.banner,
                            bannerAction = current.bannerAction,
                        )
                    }
                }
        }
    }

    fun onEvent(event: TimetableEvent) {
        _events.tryEmit(event)
        when (event) {
            is TimetableEvent.SelectWeek -> viewModelScope.launch {
                settings.setSelectedWeek(ScheduleCalculator.clampWeek(event.week, _state.value.totalWeeks))
            }
            TimetableEvent.Refresh -> syncNow()
            is TimetableEvent.SetThemeMode -> viewModelScope.launch {
                settings.setThemeMode(event.mode)
            }
            TimetableEvent.DismissBanner -> _state.update {
                it.copy(banner = null, bannerAction = null)
            }
        }
    }

    private fun syncNow() {
        if (_state.value.syncing) return
        _state.update { it.copy(syncing = true, banner = null, bannerAction = null) }
        viewModelScope.launch {
            val result = try {
                if (init != null) {
                    init.refreshTimetable()
                } else {
                    timetable.refresh()
                    SyncResult.Success
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                SyncResult.Failure(SyncFailureKind.PROTOCOL_CHANGED, SyncStep.TIMETABLE)
            }
            _state.update { current ->
                when (result) {
                    SyncResult.Success -> current.copy(
                        syncing = false,
                        banner = "课表已更新",
                        bannerAction = null,
                    )
                    SyncResult.AlreadyRunning -> current.copy(syncing = false)
                    is SyncResult.Failure -> current.copy(
                        syncing = false,
                        banner = if (result.kind == SyncFailureKind.SESSION_EXPIRED) {
                            "登录状态已失效，请重新登录"
                        } else {
                            "同步失败：${syncFailureText(result.kind)}"
                        },
                        bannerAction = if (result.kind == SyncFailureKind.SESSION_EXPIRED) {
                            TimetableBannerAction.LOGIN
                        } else {
                            TimetableBannerAction.RETRY
                        },
                    )
                }
            }
        }
    }

    /** 纯函数：状态 = f(快照, 设置)。放在这里而不是界面里，方便直接断言。 */
    private fun reduce(snapshot: TimetableSnapshot, cfg: AppSettings): TimetableUiState {
        val total = snapshot.totalWeeks
        val week = ScheduleCalculator.clampWeek(cfg.selectedWeek ?: snapshot.currentWeek, total)
        return TimetableUiState(
            termId = snapshot.term?.id.orEmpty(),
            termName = snapshot.term?.name.orEmpty(),
            week = week,
            totalWeeks = total,
            grid = ScheduleCalculator.weekGrid(snapshot, week),
            dayCourses = (1..ScheduleCalculator.DAYS_PER_WEEK).map {
                ScheduleCalculator.coursesOn(snapshot, week, it)
            },
            courseCount = snapshot.courses.size,
            themeMode = cfg.themeMode,
            loading = false,
            syncing = _state.value.syncing,
            banner = _state.value.banner,
            bannerAction = _state.value.bannerAction,
        )
    }
}

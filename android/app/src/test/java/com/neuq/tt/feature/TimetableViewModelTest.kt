package com.neuq.tt.feature

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.model.AppSettings
import com.neuq.tt.domain.model.ThemeMode
import com.neuq.tt.domain.model.TimetableSnapshot
import com.neuq.tt.domain.repository.SettingsRepository
import com.neuq.tt.domain.repository.TimetableRepository
import com.neuq.tt.feature.timetable.TimetableEvent
import com.neuq.tt.feature.timetable.TimetableViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import com.neuq.tt.data.repository.DemoTimetableRepository
import org.junit.After
import org.junit.Before
import org.junit.Test

/** ViewModel 的状态编排：事件进、状态出，不依赖 Android。 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TimetableViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeSettings(initial: AppSettings = AppSettings()) : SettingsRepository {
        val state = MutableStateFlow(initial)
        override val settings: Flow<AppSettings> = state
        override suspend fun setThemeMode(mode: ThemeMode) {
            state.value = state.value.copy(themeMode = mode)
        }
        override suspend fun setSelectedWeek(week: Int) {
            state.value = state.value.copy(selectedWeek = week)
        }
    }

    private class FakeTimetable(private val fixed: TimetableSnapshot) : TimetableRepository {
        var refreshCount = 0
        override val snapshot: Flow<TimetableSnapshot> = flow { emit(fixed) }
        override suspend fun refresh() {
            refreshCount++
        }
    }

    @Test
    fun `初始状态取仓储快照的当前周并完成加载`() = runTest(dispatcher) {
        val repo = DemoTimetableRepository()
        val vm = TimetableViewModel(repo, FakeSettings())
        dispatcher.scheduler.advanceUntilIdle()

        val state = vm.state.value
        assertThat(state.loading).isFalse()
        assertThat(state.week).isEqualTo(3)
        assertThat(state.termName).isEqualTo("2026 秋季学期")
        assertThat(state.dayCourses.flatten()).isNotEmpty()
    }

    @Test
    fun `SelectWeek 事件切到指定周并写回设置`() = runTest(dispatcher) {
        val settings = FakeSettings()
        val vm = TimetableViewModel(DemoTimetableRepository(), settings)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onEvent(TimetableEvent.SelectWeek(5))
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.week).isEqualTo(5)
        assertThat(settings.state.value.selectedWeek).isEqualTo(5)
    }

    @Test
    fun `越界周次被夹到有效区间`() = runTest(dispatcher) {
        val settings = FakeSettings()
        val vm = TimetableViewModel(DemoTimetableRepository(), settings)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onEvent(TimetableEvent.SelectWeek(99))
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.week).isEqualTo(vm.state.value.totalWeeks)
    }

    @Test
    fun `SetThemeMode 事件改变主题并写回设置`() = runTest(dispatcher) {
        val settings = FakeSettings()
        val vm = TimetableViewModel(DemoTimetableRepository(), settings)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onEvent(TimetableEvent.SetThemeMode(ThemeMode.DARK))
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(settings.state.value.themeMode).isEqualTo(ThemeMode.DARK)
    }

    @Test
    fun `refresh 会调用仓储一次`() = runTest(dispatcher) {
        val repo = FakeTimetable(TimetableSnapshot.EMPTY)
        val vm = TimetableViewModel(repo, FakeSettings())
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(repo.refreshCount).isAtLeast(1)
    }
}

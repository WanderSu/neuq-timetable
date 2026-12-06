package com.neuq.tt.feature

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.model.AppSettings
import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.InitState
import com.neuq.tt.domain.model.SyncFailureKind
import com.neuq.tt.domain.model.SyncResult
import com.neuq.tt.domain.model.SyncStep
import com.neuq.tt.domain.model.Term
import com.neuq.tt.domain.model.ThemeMode
import com.neuq.tt.domain.model.TimetableSnapshot
import com.neuq.tt.domain.repository.InitRepository
import com.neuq.tt.domain.repository.SettingsRepository
import com.neuq.tt.domain.repository.TimetableRepository
import com.neuq.tt.feature.timetable.TimetableBannerAction
import com.neuq.tt.feature.timetable.TimetableEvent
import com.neuq.tt.feature.timetable.TimetableViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/** ViewModel 的状态编排：事件进、状态出，不依赖 Android，也不碰具体仓储实现。 */
@OptIn(ExperimentalCoroutinesApi::class)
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

    private class FakeInit : InitRepository {
        override val state: Flow<InitState> = MutableStateFlow(InitState.INITIALIZED)
        var refreshCalls = 0
        var nextResult: SyncResult = SyncResult.Success
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun initialize(): SyncResult = SyncResult.Success

        override suspend fun refreshTimetable(): SyncResult {
            refreshCalls++
            gate?.await()
            return nextResult
        }
    }

    private fun sampleSnapshot() = TimetableSnapshot(
        term = Term(id = "2026-1", name = "2026 秋季学期", week1 = "2026-09-07", totalWeeks = 20),
        currentWeek = 3,
        courses = listOf(
            Course(id = 1, name = "高等数学", place = "教一楼 305", day = 1, startSlot = 1, span = 2, weeks = (1..20).toSet()),
            Course(id = 2, name = "工程力学", place = "力学楼 108", day = 3, startSlot = 3, span = 2, weeks = (1..20).toSet()),
        ),
    )

    @Test
    fun `初始状态取仓储快照的当前周并完成加载`() = runTest(dispatcher) {
        val vm = TimetableViewModel(FakeTimetable(sampleSnapshot()), FakeSettings())
        dispatcher.scheduler.advanceUntilIdle()

        val state = vm.state.value
        assertThat(state.loading).isFalse()
        assertThat(state.week).isEqualTo(3)
        assertThat(state.termName).isEqualTo("2026 秋季学期")
        assertThat(state.dayCourses.flatten()).hasSize(2)
    }

    @Test
    fun `空库时是空课表而不是崩溃`() = runTest(dispatcher) {
        val vm = TimetableViewModel(FakeTimetable(TimetableSnapshot.EMPTY), FakeSettings())
        dispatcher.scheduler.advanceUntilIdle()

        val state = vm.state.value
        assertThat(state.loading).isFalse()
        assertThat(state.week).isEqualTo(1)
        assertThat(state.dayCourses.flatten()).isEmpty()
    }

    @Test
    fun `SelectWeek 事件切到指定周并写回设置`() = runTest(dispatcher) {
        val settings = FakeSettings()
        val vm = TimetableViewModel(FakeTimetable(sampleSnapshot()), settings)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onEvent(TimetableEvent.SelectWeek(5))
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.week).isEqualTo(5)
        assertThat(settings.state.value.selectedWeek).isEqualTo(5)
    }

    @Test
    fun `越界周次被夹到有效区间`() = runTest(dispatcher) {
        val settings = FakeSettings()
        val vm = TimetableViewModel(FakeTimetable(sampleSnapshot()), settings)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onEvent(TimetableEvent.SelectWeek(99))
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.week).isEqualTo(vm.state.value.totalWeeks)
    }

    @Test
    fun `SetThemeMode 事件改变主题并写回设置`() = runTest(dispatcher) {
        val settings = FakeSettings()
        val vm = TimetableViewModel(FakeTimetable(sampleSnapshot()), settings)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onEvent(TimetableEvent.SetThemeMode(ThemeMode.DARK))
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(settings.state.value.themeMode).isEqualTo(ThemeMode.DARK)
    }

    @Test
    fun `冷启动只读 Room 不自动发起同步`() = runTest(dispatcher) {
        val repo = FakeTimetable(TimetableSnapshot.EMPTY)
        val init = FakeInit()
        TimetableViewModel(repo, FakeSettings(), init)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(repo.refreshCount).isEqualTo(0)
        assertThat(init.refreshCalls).isEqualTo(0)
    }

    @Test
    fun `手动刷新调用初始化仓储并显示成功横幅`() = runTest(dispatcher) {
        val repo = FakeTimetable(sampleSnapshot())
        val init = FakeInit()
        val vm = TimetableViewModel(repo, FakeSettings(), init)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onEvent(TimetableEvent.Refresh)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(init.refreshCalls).isEqualTo(1)
        assertThat(vm.state.value.syncing).isFalse()
        assertThat(vm.state.value.banner).isEqualTo("课表已更新")
    }

    @Test
    fun `会话过期时显示重新登录而不是密码错误`() = runTest(dispatcher) {
        val repo = FakeTimetable(sampleSnapshot())
        val init = FakeInit().apply {
            nextResult = SyncResult.Failure(SyncFailureKind.SESSION_EXPIRED, SyncStep.SESSION)
        }
        val vm = TimetableViewModel(repo, FakeSettings(), init)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onEvent(TimetableEvent.Refresh)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.banner).isEqualTo("登录状态已失效，请重新登录")
        assertThat(vm.state.value.bannerAction).isEqualTo(TimetableBannerAction.LOGIN)
        assertThat(vm.state.value.dayCourses.flatten()).hasSize(2)
    }

    @Test
    fun `重复刷新只产生一次同步任务`() = runTest(dispatcher) {
        val repo = FakeTimetable(sampleSnapshot())
        val init = FakeInit().apply { gate = CompletableDeferred() }
        val vm = TimetableViewModel(repo, FakeSettings(), init)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onEvent(TimetableEvent.Refresh)
        vm.onEvent(TimetableEvent.Refresh)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(init.refreshCalls).isEqualTo(1)
        assertThat(vm.state.value.syncing).isTrue()

        init.gate?.complete(Unit)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(vm.state.value.syncing).isFalse()
    }

    @Test
    fun `七天都有槽位且跨周课程只在对应周出现`() = runTest(dispatcher) {
        val settings = FakeSettings()
        val snapshot = TimetableSnapshot(
            term = Term(id = "2026-1", name = "2026 秋季学期", week1 = "2026-09-07", totalWeeks = 20),
            currentWeek = 3,
            courses = listOf(
                Course(name = "只在第二周", day = 2, startSlot = 3, span = 1, weeks = setOf(2)),
                Course(name = "长期课", day = 7, startSlot = 1, span = 1, weeks = setOf(1, 2, 3)),
            ),
        )
        val vm = TimetableViewModel(FakeTimetable(snapshot), settings)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.dayCourses).hasSize(7)
        assertThat(vm.state.value.dayCourses[1]).isEmpty()
        assertThat(vm.state.value.dayCourses[6].single().name).isEqualTo("长期课")

        vm.onEvent(TimetableEvent.SelectWeek(2))
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(vm.state.value.dayCourses[1].single().name).isEqualTo("只在第二周")
    }

    @Test
    fun `同一时间的两门课都保留而不互相覆盖`() = runTest(dispatcher) {
        val snapshot = TimetableSnapshot(
            term = Term(id = "2026-1", name = "2026 秋季学期", week1 = "2026-09-07"),
            currentWeek = 1,
            courses = listOf(
                Course(name = "课程 A", day = 1, startSlot = 1, span = 1, weeks = setOf(1)),
                Course(name = "课程 B", day = 1, startSlot = 1, span = 1, weeks = setOf(1)),
            ),
        )
        val vm = TimetableViewModel(FakeTimetable(snapshot), FakeSettings())
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.dayCourses[0].map { it.name }).containsExactly("课程 A", "课程 B")
    }
}

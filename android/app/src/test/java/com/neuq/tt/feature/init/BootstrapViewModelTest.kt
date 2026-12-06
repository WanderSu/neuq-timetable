package com.neuq.tt.feature.init

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.model.AppSettings
import com.neuq.tt.domain.model.InitState
import com.neuq.tt.domain.model.SyncFailureKind
import com.neuq.tt.domain.model.SyncResult
import com.neuq.tt.domain.model.SyncStep
import com.neuq.tt.domain.model.ThemeMode
import com.neuq.tt.domain.repository.InitRepository
import com.neuq.tt.domain.repository.SettingsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BootstrapViewModelTest {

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
        val flow = MutableStateFlow(initial)
        override val settings: Flow<AppSettings> = flow
        override suspend fun setThemeMode(mode: ThemeMode) {
            flow.value = flow.value.copy(themeMode = mode)
        }

        override suspend fun setSelectedWeek(week: Int) {
            flow.value = flow.value.copy(selectedWeek = week)
        }
    }

    private class FakeInit(initial: InitState) : InitRepository {
        val stateFlow = MutableStateFlow(initial)
        override val state: Flow<InitState> = stateFlow
        var initializeCalls = 0
        var refreshCalls = 0
        var nextResult: SyncResult = SyncResult.Success
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun initialize(): SyncResult {
            initializeCalls++
            gate?.await()
            return nextResult
        }

        override suspend fun refreshTimetable(): SyncResult {
            refreshCalls++
            return nextResult
        }
    }

    private fun vm(init: FakeInit) = BootstrapViewModel(init, FakeSettings())

    @Test
    fun `冷启动已初始化直接进课表且不触发同步`() = runTest(dispatcher) {
        val init = FakeInit(InitState.INITIALIZED)
        val vm = vm(init)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.destination).isEqualTo(AppDestination.TIMETABLE)
        assertThat(init.initializeCalls).isEqualTo(0)
    }

    @Test
    fun `登录成功触发初始化并进入课表主页`() = runTest(dispatcher) {
        val init = FakeInit(InitState.NOT_INITIALIZED)
        val vm = vm(init)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(vm.state.value.destination).isEqualTo(AppDestination.LOGIN)

        init.stateFlow.value = InitState.INITIALIZED
        vm.onLoginSuccess()
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(init.initializeCalls).isEqualTo(1)
        assertThat(vm.state.value.destination).isEqualTo(AppDestination.TIMETABLE)
        assertThat(vm.state.value.failure).isNull()
    }

    @Test
    fun `未完成冷启动自动续跑`() = runTest(dispatcher) {
        val init = FakeInit(InitState.INCOMPLETE)
        val vm = vm(init)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(init.initializeCalls).isEqualTo(1)
        assertThat(vm.state.value.destination).isEqualTo(AppDestination.TIMETABLE)
    }

    @Test
    fun `网络失败停在初始化页并显示通用失败文案`() = runTest(dispatcher) {
        val init = FakeInit(InitState.NOT_INITIALIZED)
        init.nextResult = SyncResult.Failure(SyncFailureKind.NETWORK, SyncStep.HOME)
        val vm = vm(init)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onLoginSuccess()
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.destination).isEqualTo(AppDestination.INITIALIZE)
        assertThat(vm.state.value.failure).isEqualTo(SyncFailureKind.NETWORK)
        assertThat(vm.state.value.failureText).isEqualTo("网络不可用，请检查网络后重试")
    }

    @Test
    fun `会话过期要求重新登录且不自动登录`() = runTest(dispatcher) {
        val init = FakeInit(InitState.INCOMPLETE)
        init.nextResult = SyncResult.Failure(SyncFailureKind.SESSION_EXPIRED, SyncStep.SESSION)
        val vm = vm(init)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(vm.state.value.destination).isEqualTo(AppDestination.INITIALIZE)

        vm.relogin()
        assertThat(vm.state.value.destination).isEqualTo(AppDestination.LOGIN)
        assertThat(vm.state.value.failure).isNull()

        init.stateFlow.value = InitState.INITIALIZED
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(vm.state.value.destination).isEqualTo(AppDestination.LOGIN)
    }

    @Test
    fun `已初始化会话失效后重新登录同步失败仍停在初始化页`() = runTest(dispatcher) {
        val init = FakeInit(InitState.INITIALIZED)
        val vm = vm(init)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(vm.state.value.destination).isEqualTo(AppDestination.TIMETABLE)

        vm.relogin()
        assertThat(vm.state.value.destination).isEqualTo(AppDestination.LOGIN)

        init.nextResult = SyncResult.Failure(SyncFailureKind.NETWORK, SyncStep.HOME)
        vm.onLoginSuccess()
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.destination).isEqualTo(AppDestination.INITIALIZE)
        assertThat(vm.state.value.failure).isEqualTo(SyncFailureKind.NETWORK)
    }

    @Test
    fun `重复触发同步不会并发执行`() = runTest(dispatcher) {
        val init = FakeInit(InitState.NOT_INITIALIZED)
        init.gate = CompletableDeferred()
        val vm = vm(init)
        dispatcher.scheduler.advanceUntilIdle()

        vm.onLoginSuccess()
        vm.onLoginSuccess()
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(init.initializeCalls).isEqualTo(1)
        assertThat(vm.state.value.syncing).isTrue()

        init.stateFlow.value = InitState.INITIALIZED
        init.gate?.complete(Unit)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(vm.state.value.destination).isEqualTo(AppDestination.TIMETABLE)
    }
}

package com.neuq.tt.feature.auth

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.model.AppSettings
import com.neuq.tt.domain.model.LoginFailureKind
import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.model.SessionState
import com.neuq.tt.domain.model.ThemeMode
import com.neuq.tt.domain.repository.AuthRepository
import com.neuq.tt.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/** 登录页状态编排：只依赖假仓储，不访问真实教务，也不碰 Android。 */
@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeAuth(
        private val outcome: LoginOutcome,
        private val delayMillis: Long = 0,
    ) : AuthRepository {
        var loginCalls = 0
        var lastStudentId: String? = null
        var lastPassword: String? = null
        var nextFailure: Throwable? = null

        override suspend fun login(studentId: String, password: String): LoginOutcome {
            loginCalls++
            lastStudentId = studentId
            lastPassword = password
            nextFailure?.let { failure ->
                nextFailure = null
                throw failure
            }
            if (delayMillis > 0) {
                delay(delayMillis)
            }
            return outcome
        }

        override suspend fun probe(): SessionState = SessionState.Expired

        override fun currentSession(): SessionState = SessionState.Expired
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

    private fun LoginViewModel.enter(
        studentId: String = "20230001",
        password: String = "test-password",
    ) {
        onEvent(LoginEvent.StudentIdChanged(studentId))
        onEvent(LoginEvent.PasswordChanged(password))
    }

    @Test
    fun `正确账号密码登录成功并清空密码`() = runTest(dispatcher) {
        val auth = FakeAuth(LoginOutcome.Success)
        val vm = LoginViewModel(auth, FakeSettings())

        vm.enter()
        vm.onEvent(LoginEvent.Submit)
        dispatcher.scheduler.advanceUntilIdle()

        val state = vm.state.value
        assertThat(state.success).isTrue()
        assertThat(state.loading).isFalse()
        assertThat(state.password).isEmpty()
        assertThat(state.studentId).isEqualTo("20230001")
        assertThat(auth.loginCalls).isEqualTo(1)
        assertThat(auth.lastStudentId).isEqualTo("20230001")
        assertThat(auth.lastPassword).isEqualTo("test-password")
    }

    @Test
    fun `空学号不调用仓储并提示`() = runTest(dispatcher) {
        val auth = FakeAuth(LoginOutcome.Success)
        val vm = LoginViewModel(auth, FakeSettings())

        vm.enter(studentId = "", password = "test-password")
        vm.onEvent(LoginEvent.Submit)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.studentIdError).isEqualTo("请输入学号")
        assertThat(vm.state.value.passwordError).isNull()
        assertThat(auth.loginCalls).isEqualTo(0)
    }

    @Test
    fun `空密码不调用仓储并提示`() = runTest(dispatcher) {
        val auth = FakeAuth(LoginOutcome.Success)
        val vm = LoginViewModel(auth, FakeSettings())

        vm.enter(studentId = "20230001", password = "")
        vm.onEvent(LoginEvent.Submit)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.studentIdError).isNull()
        assertThat(vm.state.value.passwordError).isEqualTo("请输入密码")
        assertThat(auth.loginCalls).isEqualTo(0)
    }

    private fun assertFailure(kind: LoginFailureKind, expectedMessage: String) {
        runTest(dispatcher) {
            val auth = FakeAuth(LoginOutcome.Failure(kind))
            val vm = LoginViewModel(auth, FakeSettings())

            vm.enter()
            vm.onEvent(LoginEvent.Submit)
            assertThat(vm.state.value.loading).isTrue()
            dispatcher.scheduler.advanceUntilIdle()

            val state = vm.state.value
            assertThat(state.success).isFalse()
            assertThat(state.loading).isFalse()
            assertThat(state.unexpectedError).isFalse()
            assertThat(state.failureKind).isEqualTo(kind)
            assertThat(state.error).isEqualTo(expectedMessage)
            assertThat(auth.loginCalls).isEqualTo(1)
        }
    }

    @Test
    fun `账号密码错误显示明确提示`() {
        assertFailure(LoginFailureKind.BAD_CREDENTIALS, "账号或密码不正确")
    }

    @Test
    fun `验证码要求显示明确提示`() {
        assertFailure(LoginFailureKind.CAPTCHA_REQUIRED, "当前登录需要验证码，暂不支持原生登录")
    }

    @Test
    fun `网络异常显示明确提示`() {
        assertFailure(LoginFailureKind.NETWORK, "网络连接失败，请检查网络后重试")
    }

    @Test
    fun `限流显示明确提示`() {
        assertFailure(LoginFailureKind.RATE_LIMITED, "请求过于频繁，请稍后再试")
    }

    @Test
    fun `协议变化显示明确提示`() {
        assertFailure(LoginFailureKind.PROTOCOL_CHANGED, "认证页面发生变化，暂时无法登录")
    }

    @Test
    fun `安全存储失败显示明确提示`() {
        assertFailure(LoginFailureKind.STORAGE, "本地安全存储失败，请稍后重试")
    }

    @Test
    fun `意外异常显示通用错误而不是网络错误`() = runTest(dispatcher) {
        val auth = FakeAuth(LoginOutcome.Success)
        auth.nextFailure = IllegalStateException("boom")
        val vm = LoginViewModel(auth, FakeSettings())

        vm.enter()
        vm.onEvent(LoginEvent.Submit)
        dispatcher.scheduler.advanceUntilIdle()

        val state = vm.state.value
        assertThat(state.loading).isFalse()
        assertThat(state.success).isFalse()
        assertThat(state.unexpectedError).isTrue()
        assertThat(state.failureKind).isNull()
        assertThat(state.error).isEqualTo("登录暂时无法完成，请稍后重试。")
        assertThat(state.error).isNotEqualTo("网络连接失败，请检查网络后重试")
    }

    @Test
    fun `意外异常后可以再次登录`() = runTest(dispatcher) {
        val auth = FakeAuth(LoginOutcome.Success)
        auth.nextFailure = IllegalStateException("boom")
        val vm = LoginViewModel(auth, FakeSettings())

        vm.enter()
        vm.onEvent(LoginEvent.Submit)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(vm.state.value.loading).isFalse()
        assertThat(vm.state.value.unexpectedError).isTrue()

        vm.onEvent(LoginEvent.Submit)
        dispatcher.scheduler.advanceUntilIdle()

        val state = vm.state.value
        assertThat(auth.loginCalls).isEqualTo(2)
        assertThat(state.loading).isFalse()
        assertThat(state.success).isTrue()
        assertThat(state.unexpectedError).isFalse()
        assertThat(state.error).isNull()
    }

    @Test
    fun `取消异常不转换成登录失败`() = runTest(dispatcher) {
        val auth = FakeAuth(LoginOutcome.Success)
        auth.nextFailure = CancellationException("test-cancel")
        val vm = LoginViewModel(auth, FakeSettings())

        vm.enter()
        vm.onEvent(LoginEvent.Submit)
        dispatcher.scheduler.advanceUntilIdle()

        val state = vm.state.value
        assertThat(state.unexpectedError).isFalse()
        assertThat(state.failureKind).isNull()
        assertThat(state.error).isNull()
        assertThat(state.success).isFalse()
        assertThat(state.loading).isFalse()
    }

    @Test
    fun `登录期间重复提交只调用一次并恢复加载状态`() = runTest(dispatcher) {
        val auth = FakeAuth(LoginOutcome.Success, delayMillis = 100)
        val vm = LoginViewModel(auth, FakeSettings())

        vm.enter()
        vm.onEvent(LoginEvent.Submit)
        assertThat(vm.state.value.loading).isTrue()

        vm.onEvent(LoginEvent.Submit)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(auth.loginCalls).isEqualTo(1)
        assertThat(vm.state.value.loading).isFalse()
        assertThat(vm.state.value.success).isTrue()
    }

    @Test
    fun `设置流更新主题模式`() = runTest(dispatcher) {
        val settings = FakeSettings()
        val vm = LoginViewModel(FakeAuth(LoginOutcome.Success), settings)
        dispatcher.scheduler.advanceUntilIdle()

        settings.state.value = AppSettings(themeMode = ThemeMode.DARK)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(vm.state.value.themeMode).isEqualTo(ThemeMode.DARK)
    }

    @Test
    fun `Reset 清掉成功态和密码但保留学号`() = runTest(dispatcher) {
        val vm = LoginViewModel(FakeAuth(LoginOutcome.Success), FakeSettings())
        vm.enter()
        vm.onEvent(LoginEvent.Submit)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(vm.state.value.success).isTrue()

        vm.onEvent(LoginEvent.Reset)

        val state = vm.state.value
        assertThat(state.success).isFalse()
        assertThat(state.password).isEmpty()
        assertThat(state.studentId).isEqualTo("20230001")
        assertThat(state.error).isNull()
    }
}

package com.neuq.tt.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neuq.tt.domain.model.LoginFailureKind
import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.repository.AuthRepository
import com.neuq.tt.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 登录页的单向数据流：事件进 → 状态出。
 *
 * 只依赖领域契约 [AuthRepository] 与 [SettingsRepository]；网络线程切换在
 * `AuthRepositoryImpl` 内完成，这里不创建客户端、不读写 Cookie，也不持久化密码。
 */
class LoginViewModel(
    private val auth: AuthRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settings.settings
                .catch { _ -> }
                .collect { config -> _state.update { it.copy(themeMode = config.themeMode) } }
        }
    }

    fun onEvent(event: LoginEvent) {
        when (event) {
            is LoginEvent.StudentIdChanged -> _state.update {
                it.copy(
                    studentId = event.value,
                    studentIdError = null,
                    error = null,
                    unexpectedError = false,
                    failureKind = null,
                )
            }
            is LoginEvent.PasswordChanged -> _state.update {
                it.copy(
                    password = event.value,
                    passwordError = null,
                    error = null,
                    unexpectedError = false,
                    failureKind = null,
                )
            }
            LoginEvent.Submit -> submit()
            LoginEvent.Reset -> _state.update {
                it.copy(
                    password = "",
                    passwordError = null,
                    loading = false,
                    success = false,
                    error = null,
                    unexpectedError = false,
                    failureKind = null,
                )
            }
        }
    }

    private fun submit() {
        val current = _state.value
        if (current.loading || current.success) return

        val studentId = current.studentId.trim()
        val password = current.password
        val studentIdError = if (studentId.isEmpty()) "请输入学号" else null
        val passwordError = if (password.isEmpty()) "请输入密码" else null
        if (studentIdError != null || passwordError != null) {
            _state.update {
                it.copy(
                    success = false,
                    studentIdError = studentIdError,
                    passwordError = passwordError,
                    error = null,
                    unexpectedError = false,
                    failureKind = null,
                )
            }
            return
        }

        _state.update {
            it.copy(
                loading = true,
                success = false,
                error = null,
                unexpectedError = false,
                failureKind = null,
                studentIdError = null,
                passwordError = null,
            )
        }

        viewModelScope.launch {
            val outcome = try {
                auth.login(studentId, password)
            } catch (cancelled: CancellationException) {
                _state.update { it.copy(loading = false) }
                throw cancelled
            } catch (failure: Exception) {
                /* 仓储契约之外的意外异常：只显示通用提示，不伪装成 NETWORK，也不输出异常细节。 */
                _state.update { latest ->
                    latest.copy(
                        loading = false,
                        success = false,
                        error = UNEXPECTED_ERROR_MESSAGE,
                        unexpectedError = true,
                        failureKind = null,
                    )
                }
                return@launch
            }

            _state.update { latest ->
                when (outcome) {
                    LoginOutcome.Success -> latest.copy(
                        loading = false,
                        success = true,
                        error = null,
                        unexpectedError = false,
                        failureKind = null,
                        password = "",
                    )
                    is LoginOutcome.Failure -> latest.copy(
                        loading = false,
                        success = false,
                        error = messageFor(outcome.kind),
                        unexpectedError = false,
                        failureKind = outcome.kind,
                    )
                }
            }
        }
    }

    private fun messageFor(kind: LoginFailureKind): String = when (kind) {
        LoginFailureKind.BAD_CREDENTIALS -> "账号或密码不正确"
        LoginFailureKind.CAPTCHA_REQUIRED -> "当前登录需要验证码，暂不支持原生登录"
        LoginFailureKind.RATE_LIMITED -> "请求过于频繁，请稍后再试"
        LoginFailureKind.PROTOCOL_CHANGED -> "认证页面发生变化，暂时无法登录"
        LoginFailureKind.NETWORK -> "网络连接失败，请检查网络后重试"
        LoginFailureKind.STORAGE -> "本地安全存储失败，请稍后重试"
    }

    private companion object {
        const val UNEXPECTED_ERROR_MESSAGE = "登录暂时无法完成，请稍后重试。"
    }
}

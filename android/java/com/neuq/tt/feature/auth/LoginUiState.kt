package com.neuq.tt.feature.auth

import androidx.compose.runtime.Immutable
import com.neuq.tt.domain.model.LoginFailureKind
import com.neuq.tt.domain.model.ThemeMode

/**
 * 登录页的完整状态：界面只读它、只发 [LoginEvent]。
 *
 * 密码只保存在内存中的 UI 状态，登录成功立即清空；不写 DataStore、SharedPreferences、
 * SavedStateHandle 或日志，进程销毁后自然丢失。
 */
@Immutable
data class LoginUiState(
    val studentId: String = "",
    val password: String = "",
    val loading: Boolean = false,
    val success: Boolean = false,
    val error: String? = null,
    /** 仓储契约之外的意外异常；与六类 [LoginFailureKind] 分开，避免伪装成网络错误。 */
    val unexpectedError: Boolean = false,
    val failureKind: LoginFailureKind? = null,
    val studentIdError: String? = null,
    val passwordError: String? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
)

/** 用户事件：界面只发这些，状态怎么变由 ViewModel 决定。 */
sealed interface LoginEvent {
    data class StudentIdChanged(val value: String) : LoginEvent
    data class PasswordChanged(val value: String) : LoginEvent
    data object Submit : LoginEvent
    /** 会话失效后回到登录页时清掉成功态，保留学号，不保留密码。 */
    data object Reset : LoginEvent
}

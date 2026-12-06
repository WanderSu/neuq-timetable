package com.neuq.tt.feature.init

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neuq.tt.domain.model.InitState
import com.neuq.tt.domain.model.SyncFailureKind
import com.neuq.tt.domain.model.SyncResult
import com.neuq.tt.domain.model.SyncStep
import com.neuq.tt.domain.model.ThemeMode
import com.neuq.tt.domain.repository.InitRepository
import com.neuq.tt.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 根页面当前该显示哪一块；登录、初始化和课表主页互斥。 */
enum class AppDestination {
    SPLASH,
    LOGIN,
    INITIALIZE,
    TIMETABLE,
}

@Immutable
data class BootstrapUiState(
    val destination: AppDestination = AppDestination.SPLASH,
    val initState: InitState? = null,
    val syncing: Boolean = false,
    val failure: SyncFailureKind? = null,
    val failureText: String? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
)

/**
 * 登录、初始化与冷启动的唯一编排点。
 *
 * 冷启动先读 Room + 完成标记：已初始化直接进课表，不要求再次登录；
 * 未完成时允许复用当前 Cookie 续跑，但没有密码、静默登录或登录 UI。
 */
class BootstrapViewModel(
    private val init: InitRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(BootstrapUiState())
    val state: StateFlow<BootstrapUiState> = _state.asStateFlow()

    private var forceLogin = false
    private var autoResumeAttempted = false

    init {
        viewModelScope.launch {
            settings.settings.collect { cfg ->
                _state.update { it.copy(themeMode = cfg.themeMode) }
            }
        }
        viewModelScope.launch {
            init.state.collect { initState ->
                _state.update { current ->
                    current.copy(initState = initState).derived()
                }
                if (initState == InitState.INCOMPLETE &&
                    !autoResumeAttempted &&
                    !_state.value.syncing &&
                    _state.value.failure == null
                ) {
                    autoResumeAttempted = true
                    sync()
                }
            }
        }
    }

    /** 登录页 CAS 成功后的唯一入口；重复回调由 [syncing] 拦掉。 */
    fun onLoginSuccess() {
        forceLogin = false
        sync()
    }

    fun retry() = sync()

    /** 会话失效时由初始化页 / 课表横幅调用；只切换页面，不自动登录。 */
    fun relogin() {
        forceLogin = true
        _state.update {
            it.copy(
                destination = AppDestination.LOGIN,
                failure = null,
                failureText = null,
            )
        }
    }

    private fun sync() {
        if (_state.value.syncing || _state.value.destination == AppDestination.TIMETABLE) return
        _state.update {
            it.copy(
                destination = AppDestination.INITIALIZE,
                syncing = true,
                failure = null,
                failureText = null,
            )
        }
        viewModelScope.launch {
            val result = try {
                init.initialize()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                SyncResult.Failure(SyncFailureKind.PROTOCOL_CHANGED, SyncStep.HOME)
            }
            _state.update { current ->
                when (result) {
                    SyncResult.Success -> current.copy(
                        destination = AppDestination.TIMETABLE,
                        initState = InitState.INITIALIZED,
                        syncing = false,
                        failure = null,
                        failureText = null,
                    )
                    SyncResult.AlreadyRunning -> current.copy(syncing = false)
                    is SyncResult.Failure -> current.copy(
                        destination = AppDestination.INITIALIZE,
                        initState = current.initState ?: InitState.INCOMPLETE,
                        syncing = false,
                        failure = result.kind,
                        failureText = syncFailureText(result.kind),
                    )
                }.derived()
            }
        }
    }

    private fun BootstrapUiState.derived(): BootstrapUiState {
        val destination = when {
            forceLogin -> AppDestination.LOGIN
            syncing -> AppDestination.INITIALIZE
            failure != null -> AppDestination.INITIALIZE
            initState == null -> AppDestination.SPLASH
            initState == InitState.INITIALIZED -> AppDestination.TIMETABLE
            initState == InitState.NOT_INITIALIZED -> AppDestination.LOGIN
            else -> AppDestination.INITIALIZE
        }
        return copy(destination = destination)
    }
}

internal fun syncFailureText(kind: SyncFailureKind): String = when (kind) {
    SyncFailureKind.SESSION_EXPIRED -> "登录状态已失效，请重新登录"
    SyncFailureKind.NETWORK -> "网络不可用，请检查网络后重试"
    SyncFailureKind.STORAGE -> "本地存储失败，请稍后重试"
    SyncFailureKind.RATE_LIMITED -> "请求过于频繁，请稍后再试"
    SyncFailureKind.PROTOCOL_CHANGED -> "教务页面结构异常，暂时无法同步"
    SyncFailureKind.EMPTY_TIMETABLE -> "本学期课表为空"
    SyncFailureKind.DATABASE -> "数据保存失败，请重试"
}

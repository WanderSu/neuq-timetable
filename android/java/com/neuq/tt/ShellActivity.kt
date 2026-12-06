package com.neuq.tt

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neuq.tt.core.designsystem.NeuqTheme
import com.neuq.tt.core.navigation.AppNavHost
import com.neuq.tt.feature.auth.LoginEvent
import com.neuq.tt.feature.auth.LoginScreen
import com.neuq.tt.feature.auth.LoginViewModel
import com.neuq.tt.feature.init.AppDestination
import com.neuq.tt.feature.init.BootstrapViewModel
import com.neuq.tt.feature.init.InitScreen
import com.neuq.tt.feature.timetable.TimetableViewModel

/**
 * 原生壳入口：登录 → 初始化 → 课表主页。
 *
 * 冷启动由 [BootstrapViewModel] 根据 Room + 完成标记决定目的地；已初始化用户
 * 不重新登录。旧 [MainActivity] 仍保留，作为设置页可进入的旧版 WebView 入口。
 */
class ShellActivity : ComponentActivity() {

    private val loginViewModel: LoginViewModel by viewModels {
        factory { LoginViewModel(AppGraph.authRepository, AppGraph.settingsRepository) }
    }

    private val bootstrapViewModel: BootstrapViewModel by viewModels {
        factory { BootstrapViewModel(AppGraph.initRepository, AppGraph.settingsRepository) }
    }

    private val timetableViewModel: TimetableViewModel by viewModels {
        factory {
            TimetableViewModel(
                AppGraph.timetableRepository,
                AppGraph.settingsRepository,
                AppGraph.initRepository,
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val loginState by loginViewModel.state.collectAsStateWithLifecycle()
            val bootstrapState by bootstrapViewModel.state.collectAsStateWithLifecycle()
            val timetableState by timetableViewModel.state.collectAsStateWithLifecycle()

            LaunchedEffect(loginState.success) {
                if (loginState.success) bootstrapViewModel.onLoginSuccess()
            }
            LaunchedEffect(bootstrapState.destination) {
                if (bootstrapState.destination == AppDestination.LOGIN && loginState.success) {
                    loginViewModel.onEvent(LoginEvent.Reset)
                }
            }

            NeuqTheme(mode = bootstrapState.themeMode) {
                when (bootstrapState.destination) {
                    AppDestination.SPLASH -> InitScreen(
                        state = bootstrapState.copy(syncing = true),
                        onRetry = bootstrapViewModel::retry,
                        onRelogin = bootstrapViewModel::relogin,
                    )

                    AppDestination.LOGIN -> LoginScreen(
                        state = loginState,
                        onEvent = loginViewModel::onEvent,
                    )

                    AppDestination.INITIALIZE -> InitScreen(
                        state = bootstrapState,
                        onRetry = bootstrapViewModel::retry,
                        onRelogin = bootstrapViewModel::relogin,
                    )

                    AppDestination.TIMETABLE -> AppNavHost(
                        state = timetableState,
                        onEvent = timetableViewModel::onEvent,
                        onRelogin = bootstrapViewModel::relogin,
                        onOpenLegacy = {
                            startActivity(Intent(this, MainActivity::class.java))
                        },
                    )
                }
            }
        }
    }

    private inline fun <reified T : ViewModel> factory(crossinline create: () -> T) =
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <V : ViewModel> create(modelClass: Class<V>): V = create() as V
        }
}

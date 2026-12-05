package com.neuq.tt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neuq.tt.core.designsystem.NeuqTheme
import com.neuq.tt.feature.auth.LoginScreen
import com.neuq.tt.feature.auth.LoginViewModel

/**
 * 原生壳入口：阶段 3b 起应用启动后先进原生 CAS 登录页。
 *
 * 只负责把 [AppGraph.authRepository] 与设置流交给 [LoginViewModel]；
 * 登录成功后的初始化与主界面切换留给后续阶段。旧的 [MainActivity]（WebView + LocalServer）
 * 仍原样保留，但本轮不再从原生入口跳转过去。
 */
class ShellActivity : ComponentActivity() {

    /* 手写容器只在这里被读到一次：ViewModel 拿到的是接口，不认识具体实现 */
    private val loginViewModel: LoginViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                LoginViewModel(AppGraph.authRepository, AppGraph.settingsRepository) as T
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by loginViewModel.state.collectAsStateWithLifecycle()
            NeuqTheme(mode = state.themeMode) {
                LoginScreen(
                    state = state,
                    onEvent = loginViewModel::onEvent,
                )
            }
        }
    }
}

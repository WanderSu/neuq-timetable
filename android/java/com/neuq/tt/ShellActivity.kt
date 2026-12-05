package com.neuq.tt

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neuq.tt.core.designsystem.NeuqTheme
import com.neuq.tt.core.navigation.AppNavHost
import com.neuq.tt.feature.timetable.TimetableViewModel

/**
 * 阶段 1 的原生壳：应用启动后先进这里。
 *
 * 旧的 [MainActivity]（WebView + LocalServer）仍原样保留，从设置页可以进入；
 * 阶段 6 把业务搬完后它才下线，中途两条路并存，数据仍是同一份 localStorage。
 */
class ShellActivity : ComponentActivity() {

    /* 手写容器只在这里被读到一次：ViewModel 拿到的是接口，不认识具体实现 */
    private val viewModel: TimetableViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TimetableViewModel(AppGraph.timetableRepository, AppGraph.settingsRepository) as T
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            NeuqTheme(mode = state.themeMode) {
                AppNavHost(
                    state = state,
                    onEvent = viewModel::onEvent,
                    onOpenLegacy = {
                        startActivity(Intent(this@ShellActivity, MainActivity::class.java))
                    },
                )
            }
        }
    }
}

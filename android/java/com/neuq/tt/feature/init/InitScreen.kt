package com.neuq.tt.feature.init

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neuq.tt.core.designsystem.GlassCard
import com.neuq.tt.core.designsystem.LocalTokens
import com.neuq.tt.domain.model.InitState
import com.neuq.tt.domain.model.SyncFailureKind

/**
 * 初始化页：只展示当前步骤事实与可执行动作。
 *
 * 错误文案来自稳定分类，不拼异常文本、不展示接口地址，也不提供自动重登。
 */
@Composable
fun InitScreen(
    state: BootstrapUiState,
    onRetry: () -> Unit,
    onRelogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTokens.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassCard(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(22.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = when {
                        state.initState == null -> "正在读取本地数据"
                        state.syncing -> "正在同步课表"
                        else -> "课表尚未准备好"
                    },
                    color = tokens.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = tokens.headFont,
                )
                Spacer(Modifier.height(10.dp))

                if (state.syncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(34.dp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "首次同步需要读取学期与课程，请稍候。",
                        color = tokens.textSecondary,
                        fontSize = tokens.courseFont,
                    )
                } else {
                    Text(
                        text = state.failureText ?: when (state.initState) {
                            InitState.NOT_INITIALIZED -> "请先完成登录。"
                            InitState.INCOMPLETE -> "同步尚未完成，可以重试。"
                            else -> "请稍候。"
                        },
                        color = tokens.textSecondary,
                        fontSize = tokens.courseFont,
                    )
                }

                if (!state.syncing && (state.failure != null || state.initState == InitState.INCOMPLETE)) {
                    Spacer(Modifier.height(18.dp))
                    Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                        Text("重新同步")
                    }
                    if (state.failure == SyncFailureKind.SESSION_EXPIRED) {
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = onRelogin, modifier = Modifier.fillMaxWidth()) {
                            Text("重新登录")
                        }
                    }
                }
            }
        }
    }
}

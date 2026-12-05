package com.neuq.tt.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neuq.tt.core.designsystem.GlassCard
import com.neuq.tt.core.designsystem.LocalTokens
import com.neuq.tt.core.designsystem.NeuqTheme
import com.neuq.tt.domain.model.ThemeMode

/**
 * 原生 CAS 登录页。
 *
 * 只负责输入、提交与结果展示；CAS 协议、密码加密、Cookie 与网络请求全部在已有认证核心中。
 * 登录成功只确认认证完成，不伪造课表 / 成绩 / 考试已同步。
 */
@Composable
fun LoginScreen(
    state: LoginUiState,
    onEvent: (LoginEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTokens.current
    val focusManager = LocalFocusManager.current
    var showPassword by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 32.dp),
        ) {
            Text(
                text = "东秦课表",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = tokens.textPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "登录教务系统",
                fontSize = 14.sp,
                color = tokens.textSecondary,
            )
            Spacer(Modifier.height(24.dp))

            if (state.success) {
                LoginSuccessCard()
            } else {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "账号登录",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "密码仅用于本次认证，不会保存在本机。",
                        fontSize = 12.sp,
                        color = tokens.textSecondary,
                    )
                    Spacer(Modifier.height(16.dp))

                    OutlinedTextField(
                        value = state.studentId,
                        onValueChange = { onEvent(LoginEvent.StudentIdChanged(it)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.loading,
                        singleLine = true,
                        label = { Text("学号") },
                        placeholder = { Text("请输入学号") },
                        isError = state.studentIdError != null,
                        supportingText = if (state.studentIdError != null) {
                            { Text(state.studentIdError.orEmpty()) }
                        } else {
                            null
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next,
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) },
                        ),
                    )
                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = state.password,
                        onValueChange = { onEvent(LoginEvent.PasswordChanged(it)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.loading,
                        singleLine = true,
                        label = { Text("密码") },
                        placeholder = { Text("请输入密码") },
                        isError = state.passwordError != null,
                        supportingText = if (state.passwordError != null) {
                            { Text(state.passwordError.orEmpty()) }
                        } else {
                            null
                        },
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            TextButton(
                                onClick = { showPassword = !showPassword },
                                enabled = !state.loading,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) {
                                Text(
                                    text = if (showPassword) "隐藏" else "显示",
                                    fontSize = 12.sp,
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                focusManager.clearFocus()
                                onEvent(LoginEvent.Submit)
                            },
                        ),
                    )

                    state.error?.let { message ->
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = message,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(20.dp))

                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            onEvent(LoginEvent.Submit)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        enabled = !state.loading,
                    ) {
                        if (state.loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("登录中…")
                        } else {
                            Text("登录")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginSuccessCard() {
    val tokens = LocalTokens.current
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "登录成功",
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "CAS 认证已完成。课表、成绩和考试尚未同步，初始化与主界面将在下一阶段接入。",
            fontSize = 14.sp,
            color = tokens.textSecondary,
            lineHeight = 20.sp,
        )
    }
}

@Preview(name = "登录页·浅色", showBackground = true)
@Composable
private fun LoginLightPreview() {
    NeuqTheme(mode = ThemeMode.LIGHT) {
        LoginScreen(state = LoginUiState(), onEvent = {})
    }
}

@Preview(name = "登录页·深色", showBackground = true)
@Composable
private fun LoginDarkPreview() {
    NeuqTheme(mode = ThemeMode.DARK) {
        LoginScreen(state = LoginUiState(), onEvent = {})
    }
}

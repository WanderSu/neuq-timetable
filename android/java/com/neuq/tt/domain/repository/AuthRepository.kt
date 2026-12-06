package com.neuq.tt.domain.repository

import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.model.SessionState

/**
 * 认证契约。
 *
 * 只负责「登录一次」与「探测当前会话」，不含首启状态机、密码记忆或登录 UI。
 * 原生登录 UI 在阶段 3b 完成；首轮初始化编排在阶段 3c 完成。
 * 首次安装、首次认证前的旧凭据清理已由 data 层在 `login()` 内先于 CAS 请求执行；
 * 密码记忆与静默重登仍不在本契约范围。
 */
interface AuthRepository {
    suspend fun login(studentId: String, password: String): LoginOutcome

    suspend fun probe(): SessionState

    /** 最近一次登录 / 探测得出的内存态；进程重启后由 [probe] 重新确认。 */
    fun currentSession(): SessionState
}

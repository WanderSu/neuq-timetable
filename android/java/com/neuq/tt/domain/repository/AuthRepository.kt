package com.neuq.tt.domain.repository

import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.model.SessionState

/**
 * 认证契约。
 *
 * 只负责「登录一次」与「探测当前会话」，不含首启状态机、密码记忆或登录 UI。
 * 原生登录 UI 已在阶段 3b 完成；初始化编排、密码记忆与首启状态管理留给后续阶段。
 */
interface AuthRepository {
    suspend fun login(studentId: String, password: String): LoginOutcome

    suspend fun probe(): SessionState

    /** 最近一次登录 / 探测得出的内存态；进程重启后由 [probe] 重新确认。 */
    fun currentSession(): SessionState
}

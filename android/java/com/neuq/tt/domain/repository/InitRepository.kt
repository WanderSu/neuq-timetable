package com.neuq.tt.domain.repository

import com.neuq.tt.domain.model.InitState
import com.neuq.tt.domain.model.SyncResult
import kotlinx.coroutines.flow.Flow

/**
 * 登录后的核心初始化与课表同步。
 *
 * [initialize] 用于首次 / 未完成初始化；[refreshTimetable] 用于已初始化后的手动刷新。
 * 实现必须复用当前 CAS 会话，不能保存密码、不能静默登录。
 */
interface InitRepository {
    /** 由 Room 实际数据与完成标记复算，不信任单一布尔值。 */
    val state: Flow<InitState>

    suspend fun initialize(): SyncResult

    suspend fun refreshTimetable(): SyncResult
}

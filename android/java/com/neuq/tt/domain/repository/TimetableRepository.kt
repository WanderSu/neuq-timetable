package com.neuq.tt.domain.repository

import com.neuq.tt.domain.model.TimetableSnapshot
import kotlinx.coroutines.flow.Flow

/**
 * 课表仓储契约。
 *
 * 接口必须放在 domain（依赖倒置）：feature 只认这里，data 负责实现，
 * 这样 feature 与 usecase 都不会反向依赖 data。`tools/arch-check.sh` 按包前缀守这条。
 */
interface TimetableRepository {
    /** 只读快照；实现方负责在同步后推新值。 */
    val snapshot: Flow<TimetableSnapshot>

    /** 主动同步入口。阶段 3c 的网络同步由 InitRepository 负责，这里保留仓库级扩展点。 */
    suspend fun refresh()
}

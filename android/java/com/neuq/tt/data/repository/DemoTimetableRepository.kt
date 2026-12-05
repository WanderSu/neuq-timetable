package com.neuq.tt.data.repository

import com.neuq.tt.domain.model.Course
import com.neuq.tt.domain.model.Term
import com.neuq.tt.domain.model.TimetableSnapshot
import com.neuq.tt.domain.repository.TimetableRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay

/**
 * 阶段 1 的课表仓储实现：只吐一份固定的假数据。
 *
 * 存在的意义是把「feature → domain 接口 ← data 实现」这条链路跑通；
 * 阶段 4 换成 [com.neuq.tt.data.remote] 的真实教务实现时，页面零改动。
 */
class DemoTimetableRepository : TimetableRepository {

    private val _snapshot = MutableStateFlow(
        TimetableSnapshot(
            term = Term(id = "demo-2026-1", name = "2026 秋季学期", week1 = "2026-09-07", totalWeeks = 20),
            currentWeek = 3,
            courses = demoCourses(),
        )
    )

    override val snapshot: Flow<TimetableSnapshot> = _snapshot.asStateFlow()

    override suspend fun refresh() {
        delay(150) // 模拟一次同步的耗时，让加载态在界面上真的能被看到
        _snapshot.update { it }
    }

    private companion object {
        fun demoCourses(): List<Course> {
            val odd = (1..20 step 2).toSet()
            val all = (1..20).toSet()
            return listOf(
                Course(1, "高等数学", "教一楼 305", "李老师", day = 1, startSlot = 1, endSlot = 2, weeks = all, colorIndex = 0),
                Course(2, "大学英语", "外语楼 210", "王老师", day = 1, startSlot = 5, endSlot = 6, weeks = all, colorIndex = 1),
                Course(3, "材料科学基础", "材科楼 401", "赵老师", day = 2, startSlot = 3, endSlot = 4, weeks = all, colorIndex = 2),
                Course(4, "工程力学", "力学楼 108", "陈老师", day = 3, startSlot = 1, endSlot = 2, weeks = odd, colorIndex = 3),
                Course(5, "物理实验", "实验中心 B12", "孙老师", day = 3, startSlot = 7, endSlot = 9, weeks = all, colorIndex = 4),
                Course(6, "材料成型原理", "材科楼 302", "周老师", day = 4, startSlot = 3, endSlot = 4, weeks = all, colorIndex = 5),
                Course(7, "体育", "东操场", "吴老师", day = 5, startSlot = 5, endSlot = 6, weeks = all, colorIndex = 6),
            )
        }
    }
}

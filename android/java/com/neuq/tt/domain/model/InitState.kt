package com.neuq.tt.domain.model

/**
 * 初始化状态只由核心步骤决定：首页、当前学期、非空课表、成功落库与完成标记。
 * 成绩、考试等可选步骤不参与这里的状态判定。
 */
enum class InitState {
    NOT_INITIALIZED,
    INCOMPLETE,
    INITIALIZED,
}

/** 核心同步失败原因。UI 只按类型取文案，不接受异常文本。 */
enum class SyncFailureKind {
    SESSION_EXPIRED,
    NETWORK,
    STORAGE,
    RATE_LIMITED,
    PROTOCOL_CHANGED,
    EMPTY_TIMETABLE,
    DATABASE,
}

/** 失败发生在哪一步；写入 `init.failedSteps` 时使用稳定短名。 */
enum class SyncStep {
    SESSION,
    HOME,
    SEMESTER,
    TIMETABLE,
    PERSISTENCE,
}

/** 一次初始化 / 课表同步的结果；[AlreadyRunning] 不表示失败。 */
sealed interface SyncResult {
    data object Success : SyncResult
    data object AlreadyRunning : SyncResult
    data class Failure(val kind: SyncFailureKind, val step: SyncStep) : SyncResult
}

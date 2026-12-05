package com.neuq.tt.domain.model

/**
 * 学校作息表：每节 45 分钟，2–3 节、6–7 节间休 30 分钟，10–11 节间休 10 分钟，其余间休 5 分钟。
 *
 * 与 `assets/index.html` 的 `PERIODS` 完全一致；改动这里等于改课表格子含义，
 * 必须与旧版同步。
 */
object Periods {

    val slots: List<Pair<String, String>> = listOf(
        "08:00" to "08:45",
        "08:50" to "09:35",
        "10:05" to "10:50",
        "10:55" to "11:40",
        "14:00" to "14:45",
        "14:50" to "15:35",
        "16:05" to "16:50",
        "16:55" to "17:40",
        "18:40" to "19:25",
        "19:30" to "20:15",
        "20:25" to "21:10",
        "21:15" to "22:00",
    )

    val size: Int get() = slots.size

    fun start(index: Int): String = slots[index - 1].first

    fun end(index: Int): String = slots[index - 1].second
}

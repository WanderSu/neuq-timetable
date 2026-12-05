package com.neuq.tt.domain.calculator

/**
 * 周次串解析：`"1-8,10-16"` / `"1-15单"` / `"2-16双,18"` / `"3,5,7"`。
 *
 * 与 `assets/js/parse.js` 的 `parseWeeks` 等价：
 * 全角逗号、顿号、分号都当分隔符；区间里的「单/双」按奇偶过滤；结果升序去重。
 */
object Weeks {

    private val separators = Regex("[,\\s、；;，]+")
    private val numbers = Regex("\\d+")

    fun parse(raw: String?): Set<Int> {
        val text = raw?.replace('，', ',') ?: ""
        val out = sortedSetOf<Int>()
        text.split(separators).filter { it.isNotBlank() }.forEach { token ->
            val nums = numbers.findAll(token).map { it.value.toInt() }.toList()
            if (nums.isEmpty()) return@forEach
            val parity: Int? = when {
                token.contains("单") -> 1
                token.contains("双") -> 0
                else -> null
            }
            if (nums.size >= 2) {
                for (i in nums[0]..nums[1]) {
                    if (parity == null || i % 2 == parity) out.add(i)
                }
            } else if (parity == null || nums[0] % 2 == parity) {
                out.add(nums[0])
            }
        }
        return out
    }

    /** 解析失败（空串 / 无数字）时按空集处理，调用方可用 `1..totalWeeks` 兜底。 */
    fun parseOrAll(raw: String?, totalWeeks: Int): Set<Int> {
        val set = parse(raw)
        return set.ifEmpty { (1..maxOf(1, totalWeeks)).toSet() }
    }
}

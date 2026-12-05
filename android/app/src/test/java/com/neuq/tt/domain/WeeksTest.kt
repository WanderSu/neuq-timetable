package com.neuq.tt.domain

import com.google.common.truth.Truth.assertThat
import com.neuq.tt.domain.calculator.Weeks
import org.junit.Test

/** 周次串解析，用例对齐 `tools/test/parse.test.js` 的 parseWeeks。 */
class WeeksTest {

    @Test
    fun `区间解析成连续周次`() {
        assertThat(Weeks.parse("1-4")).containsExactly(1, 2, 3, 4).inOrder()
    }

    @Test
    fun `单双周按奇偶过滤`() {
        assertThat(Weeks.parse("1-8单")).containsExactly(1, 3, 5, 7).inOrder()
        assertThat(Weeks.parse("2-8双")).containsExactly(2, 4, 6, 8).inOrder()
    }

    @Test
    fun `逗号列表与全角分隔符都能拆`() {
        assertThat(Weeks.parse("1,3,5")).containsExactly(1, 3, 5).inOrder()
        assertThat(Weeks.parse("1，3、5；7")).containsExactly(1, 3, 5, 7).inOrder()
    }

    @Test
    fun `区间与单周混写`() {
        assertThat(Weeks.parse("1-4,7,9-10单")).containsExactly(1, 2, 3, 4, 7, 9).inOrder()
    }

    @Test
    fun `空串与无数字返回空集`() {
        assertThat(Weeks.parse(null)).isEmpty()
        assertThat(Weeks.parse("")).isEmpty()
        assertThat(Weeks.parse("全周")).isEmpty()
    }

    @Test
    fun `parseOrAll 在空串时回落到全周次`() {
        assertThat(Weeks.parseOrAll("", 18)).hasSize(18)
        assertThat(Weeks.parseOrAll("3", 18)).containsExactly(3)
    }
}

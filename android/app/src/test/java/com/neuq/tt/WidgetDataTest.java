package com.neuq.tt;

import static com.google.common.truth.Truth.assertThat;

import org.json.JSONObject;
import org.junit.Test;

/**
 * 阶段 1 的测试骨架：只覆盖不依赖 Context 的纯函数，用来证明测试链路是通的。
 * 时间/时段类逻辑的完整用例放在阶段 2。
 */
public class WidgetDataTest {

    @Test public void md_formatsMonthAndDay() {
        assertThat(WidgetData.md("2026-12-03")).isEqualTo("12/3");
        assertThat(WidgetData.md("2026-01-09")).isEqualTo("1/9");
    }

    @Test public void md_returnsEmptyOnBadInput() {
        assertThat(WidgetData.md(null)).isEmpty();
        assertThat(WidgetData.md("")).isEmpty();
        assertThat(WidgetData.md("2026-1-3")).isEmpty();   // 长度不足 10，宁可空也不崩
    }

    @Test public void shortName_dropsBracketSuffix() throws Exception {
        JSONObject it = new JSONObject();
        it.put("name", "高等数学（实验）");
        assertThat(WidgetData.shortName(it)).doesNotContain("（实验）");
        assertThat(WidgetData.shortName(it)).startsWith("高等数学");
    }

    @Test public void shortPlace_abbreviatesBuilding() throws Exception {
        JSONObject it = new JSONObject();
        it.put("room", "综合楼302");   // place() 读的是 room 字段
        assertThat(WidgetData.shortPlace(it)).isEqualTo("综302");
    }
}

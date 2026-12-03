package com.neuq.tt;

import static com.google.common.truth.Truth.assertThat;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Calendar;

/**
 * 时间段计算的护栏。
 *
 * <p>这几条纯函数决定了「现在该高亮哪节课」「组件一格放几节」「通知正文写几到几节」，
 * 一旦算错，表现是组件显示错课、提醒正文写错节次，而且只在特定时间点才复现。
 * 阶段三升 SDK 时它们是最直接的回归保护。
 */
public class TimeLogicTest {

    private static JSONObject lesson(String start, String end) throws Exception {
        return new JSONObject().put("s", start).put("e", end);
    }

    private static Calendar at(int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.set(2026, Calendar.DECEMBER, 3, hour, minute, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c;
    }

    // ---------- minutes：HH:mm 与旧快照的分钟整数都要能吃 ----------

    @Test public void minutes_parsesClockString() {
        assertThat(WidgetData.minutes("08:00")).isEqualTo(480);
        assertThat(WidgetData.minutes("08:05")).isEqualTo(485);
        assertThat(WidgetData.minutes("21:15")).isEqualTo(1275);
    }

    @Test public void minutes_acceptsLegacyIntegerSnapshot() {
        assertThat(WidgetData.minutes(480)).isEqualTo(480);
        assertThat(WidgetData.minutes(Integer.valueOf(1275))).isEqualTo(1275);
    }

    @Test public void minutes_returnsZeroOnDirtyInput() {
        assertThat(WidgetData.minutes(null)).isEqualTo(0);
        assertThat(WidgetData.minutes("")).isEqualTo(0);
        assertThat(WidgetData.minutes("abc")).isEqualTo(0);
        assertThat(WidgetData.minutes("08:xx")).isEqualTo(0);
    }

    // ---------- periodOfMinute：12 节边界 + 午休 + 早起 ----------

    @Test public void periodOfMinute_coversEveryPeriodStart() {
        // 与 assets/index.html 的 PERIODS 同一张表，任何一格错位都会在这里暴露
        assertThat(WidgetData.periodOfMinute(480)).isEqualTo(1);   // 08:00
        assertThat(WidgetData.periodOfMinute(530)).isEqualTo(2);   // 08:50
        assertThat(WidgetData.periodOfMinute(605)).isEqualTo(3);   // 10:05
        assertThat(WidgetData.periodOfMinute(655)).isEqualTo(4);   // 10:55
        assertThat(WidgetData.periodOfMinute(840)).isEqualTo(5);   // 14:00
        assertThat(WidgetData.periodOfMinute(890)).isEqualTo(6);   // 14:50
        assertThat(WidgetData.periodOfMinute(965)).isEqualTo(7);   // 16:05
        assertThat(WidgetData.periodOfMinute(1015)).isEqualTo(8);  // 16:55
        assertThat(WidgetData.periodOfMinute(1120)).isEqualTo(9);  // 18:40
        assertThat(WidgetData.periodOfMinute(1170)).isEqualTo(10); // 19:30
        assertThat(WidgetData.periodOfMinute(1225)).isEqualTo(11); // 20:25
        assertThat(WidgetData.periodOfMinute(1275)).isEqualTo(12); // 21:15
    }

    @Test public void periodOfMinute_beforeFirstClassStaysOne() {
        assertThat(WidgetData.periodOfMinute(0)).isEqualTo(1);
        assertThat(WidgetData.periodOfMinute(479)).isEqualTo(1);   // 07:59
    }

    @Test public void periodOfMinute_lunchBreakStillCountsAsMorning() {
        // 12:00 到 13:59 之间没有课，但第 5 节 14:00 才开始，所以仍归第 4 节
        assertThat(WidgetData.periodOfMinute(720)).isEqualTo(4);   // 12:00
        assertThat(WidgetData.periodOfMinute(839)).isEqualTo(4);   // 13:59
        assertThat(WidgetData.periodOfMinute(840)).isEqualTo(5);   // 14:00
    }

    @Test public void periodOfMinute_lateNightClampsToTwelfth() {
        assertThat(WidgetData.periodOfMinute(1400)).isEqualTo(12); // 23:20
    }

    // ---------- slotOfPeriod：组件一格两节 ----------

    @Test public void slotOfPeriod_pairsPeriodsIntoSlots() {
        assertThat(WidgetData.slotOfPeriod(1)).isEqualTo(0);
        assertThat(WidgetData.slotOfPeriod(2)).isEqualTo(0);
        assertThat(WidgetData.slotOfPeriod(3)).isEqualTo(1);
        assertThat(WidgetData.slotOfPeriod(12)).isEqualTo(5);
    }

    @Test public void slotOfPeriod_clampsOutOfRange() {
        assertThat(WidgetData.slotOfPeriod(0)).isEqualTo(0);
        assertThat(WidgetData.slotOfPeriod(-3)).isEqualTo(0);
        assertThat(WidgetData.slotOfPeriod(13)).isEqualTo(5);
    }

    @Test public void slotOf_nullLessonIsMinusOne() {
        assertThat(WidgetData.slotOf(null)).isEqualTo(-1);
    }

    @Test public void slotOf_readsLessonStart() throws Exception {
        assertThat(WidgetData.slotOf(lesson("08:00", "09:35"))).isEqualTo(0);
        assertThat(WidgetData.slotOf(lesson("14:00", "15:35"))).isEqualTo(2);
        assertThat(WidgetData.slotOf(lesson("18:40", "20:15"))).isEqualTo(4);
    }

    // ---------- periodText：组件与通知正文里的「几到几节」 ----------

    @Test public void periodText_singlePeriod() throws Exception {
        assertThat(WidgetData.periodText(lesson("08:00", "08:45"))).isEqualTo("1");
        assertThat(WidgetData.periodText(lesson("14:00", "14:45"))).isEqualTo("5");
    }

    @Test public void periodText_doublePeriod() throws Exception {
        assertThat(WidgetData.periodText(lesson("08:00", "09:35"))).isEqualTo("1–2");
        assertThat(WidgetData.periodText(lesson("10:05", "11:40"))).isEqualTo("3–4");
    }

    @Test public void periodText_endBeforeStartDoesNotThrow() throws Exception {
        // 脏数据：教务导出偶有结束时间早于开始时间。10:00 属第 2 节，结束时间回落到同节
        assertThat(WidgetData.periodText(lesson("10:00", "09:00"))).isEqualTo("2");
    }

    @Test public void periodText_nullLessonIsEmpty() {
        assertThat(WidgetData.periodText(null)).isEqualTo("");
    }

    @Test public void periodText_missingFieldsIsEmpty() throws Exception {
        assertThat(WidgetData.periodText(new JSONObject())).isEqualTo("1");
    }

    // ---------- minutesOfDay：注入时钟，不依赖系统时间 ----------

    @Test public void minutesOfDay_readsHourAndMinute() {
        assertThat(WidgetData.minutesOfDay(at(8, 0))).isEqualTo(480);
        assertThat(WidgetData.minutesOfDay(at(12, 30))).isEqualTo(750);
        assertThat(WidgetData.minutesOfDay(at(23, 59))).isEqualTo(1439);
    }

    @Test public void minutesOfDay_nullIsZero() {
        assertThat(WidgetData.minutesOfDay(null)).isEqualTo(0);
    }
}

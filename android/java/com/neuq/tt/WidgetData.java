package com.neuq.tt;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** 小组件只读这份快照：不新增数据源，不改 H5 的课表模型。 */
class WidgetData {
    static final String P = "neuq_widget";
    final JSONObject root;
    final JSONArray days;
    final String today;

    private WidgetData(JSONObject root) {
        this.root = root;
        this.days = root == null ? null : root.optJSONArray("days");
        this.today = ymd(new Date());
    }

    static WidgetData load(Context c) {
        SharedPreferences sp = c.getSharedPreferences(P, Context.MODE_PRIVATE);
        String raw = sp.getString("data", "");
        if (raw == null || raw.length() == 0) return new WidgetData(null);
        try { return new WidgetData(new JSONObject(raw)); }
        catch (Exception e) { return new WidgetData(null); }
    }

    boolean valid() { return root != null && days != null && days.length() > 0; }

    /**
     * 今日还没上完的课（供组件列表使用）：已经下课的条目直接不返回，桌面上只剩
     * 正在上的一节和之后要上的。正在上课的课 {@code e > now} 仍然保留，不会一上课就消失。
     */
    static JSONArray todayItems(Context c) {
        return pending(todayItemsAll(c));
    }

    /** 今日全部课程，含已经上完的；只用来判断「今天是有课但都上完了」这种空态。 */
    static JSONArray todayItemsAll(Context c) {
        WidgetData d = load(c);
        if (!d.valid() || d.todayIndex() < 0) return new JSONArray();
        return d.items(d.todayIndex());
    }

    /** 去掉已经结束的课；off 为空时返回空数组。 */
    static JSONArray pending(JSONArray all) {
        JSONArray out = new JSONArray();
        if (all == null) return out;
        int now = nowMinutes();
        for (int i = 0; i < all.length(); i++) {
            JSONObject it = all.optJSONObject(i);
            if (it == null) continue;
            if (minutes(it.opt("e")) > now) out.put(it);
        }
        return out;
    }

    /** 组件标题栏右侧的短日期，如 "11.30 周一"。 */
    static String shortNow() {
        return new SimpleDateFormat("M.d", Locale.CHINA).format(new Date()) + " " + weekdayNow();
    }

    /**
     * 今天 + offset 天的课程（offset=0 今天，1 明天）；无数据返回空数组。
     * 今天同样只返回还没上完的课，明天是未来日期，全部返回。
     */
    static JSONArray itemsOn(Context c, int offset) {
        WidgetData d = load(c);
        int i = d.todayIndex();
        if (!d.valid() || i < 0) return new JSONArray();
        JSONArray raw = d.items(i + offset);
        return offset == 0 ? pending(raw) : raw;
    }

    int todayIndex() {
        if (days == null) return -1;
        for (int i = 0; i < days.length(); i++) {
            JSONObject d = days.optJSONObject(i);
            if (d != null && today.equals(d.optString("date"))) return i;
        }
        return -1;
    }

    JSONObject day(int i) {
        if (days == null || i < 0 || i >= days.length()) return null;
        return days.optJSONObject(i);
    }

    JSONObject todayDay() { return day(todayIndex()); }

    /** 快照固定从本周周一开始，base 永远是 0；todayIndex 只用于定位“今天”。 */
    int baseIndex() { return 0; }

    int weekNo() {
        JSONObject d = day(baseIndex());
        if (d == null) d = todayDay();
        if (d != null) return d.optInt("w", 0);
        return root == null ? 0 : root.optInt("week", 0);
    }

    String sem() { return root == null ? "" : root.optString("sem", ""); }

    JSONArray items(int i) {
        JSONObject d = day(i);
        JSONArray a = d == null ? null : d.optJSONArray("items");
        return a == null ? new JSONArray() : a;
    }

    JSONObject tomorrowFirst() {
        int i = todayIndex();
        JSONObject d = day(i + 1);
        JSONArray a = d == null ? null : d.optJSONArray("items");
        return a == null || a.length() == 0 ? null : a.optJSONObject(0);
    }

    String dateText() {
        Date now = new Date();
        return (now.getMonth() + 1) + "月" + now.getDate() + "日 · " + weekdayNow();
    }

    String weekLabel() {
        int w = weekNo();
        return w > 0 ? ("第 " + w + " 周") : "东秦课表";
    }

    String weekRange() {
        int base = baseIndex();
        JSONObject a = day(base), b = day(base + 6);
        if (a == null || b == null) return sem();
        return md(a.optString("date", "")) + " – " + md(b.optString("date", "")) + (sem().length() > 0 ? (" · " + sem()) : "");
    }

    static String md(String ymd) {
        if (ymd == null || ymd.length() < 10) return "";
        String m = ymd.substring(5, 7), d = ymd.substring(8, 10);
        try { return Integer.parseInt(m) + "/" + Integer.parseInt(d); } catch (Exception e) { return m + "/" + d; }
    }

    static String weekdayNow() {
        Calendar c = Calendar.getInstance();
        int d = c.get(Calendar.DAY_OF_WEEK);
        String[] w = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        return w[Math.max(0, Math.min(6, d - 1))];
    }

    static String weekday(int idx) {
        String[] w = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        return w[Math.max(0, Math.min(6, idx % 7))];
    }

    /** 同时兼容旧快照的分钟整数（480）和新快照的 HH:mm（08:00）。 */
    static int minutes(Object value) {
        if (value == null) return 0;
        if (value instanceof Number) return ((Number) value).intValue();
        String s = String.valueOf(value).trim();
        if (s.length() == 0) return 0;
        try {
            int p = s.indexOf(':');
            if (p < 0) return Integer.parseInt(s);
            int h = Integer.parseInt(s.substring(0, p));
            int m = Integer.parseInt(s.substring(p + 1));
            return h * 60 + m;
        } catch (Exception e) { return 0; }
    }

    /* 12 节次起始时刻（分钟）：与 assets/index.html 的 PERIODS 保持一致 */
    static final int[] PERIOD_START = {
        8 * 60, 8 * 60 + 50, 10 * 60 + 5, 10 * 60 + 55, 14 * 60, 14 * 60 + 50,
        16 * 60 + 5, 16 * 60 + 55, 18 * 60 + 40, 19 * 60 + 30, 20 * 60 + 25, 21 * 60 + 15
    };

    /**
     * 由「当天第几分钟」反推第几节。
     *
     * <p>纯函数：不读系统时钟、不碰 Context，结论只取决于入参。钟点早于第 1 节（8:00）
     * 时按第 1 节处理；午休（11:45–14:00）落在第 4 节范围内，因为第 5 节的起始时刻是 14:00。
     */
    static int periodOfMinute(int m) {
        int p = 1;
        for (int i = 0; i < PERIOD_START.length; i++) {
            if (m >= PERIOD_START[i]) p = i + 1;
        }
        return p;
    }

    /** 由时间反推第几节；快照不提供 start 字段，只能按学校 12 节时间表定位。 */
    static int periodOf(Object value) {
        return periodOfMinute(minutes(value));
    }

    /** 节次 → 组件格子（上午两节一格即 0，3–4 节为 1……），越界钳到 0..5。 */
    static int slotOfPeriod(int period) {
        return Math.max(0, Math.min(5, (period - 1) / 2));
    }

    static int slotOf(JSONObject it) {
        if (it == null) return -1;
        return slotOfPeriod(periodOf(it.opt("s")));
    }

    static String periodText(JSONObject it) {
        if (it == null) return "";
        int a = periodOf(it.opt("s"));
        int b = periodOf(minutes(it.opt("e")) - 1);
        if (b < a) b = a;
        return a == b ? String.valueOf(a) : (a + "–" + b);
    }

    static String slotLabel(int slot) {
        int p = Math.max(0, Math.min(5, slot)) * 2 + 1;
        int m = PERIOD_START[p - 1];
        return p + "–" + (p + 1) + "\n" + hm(m);
    }

    static String clock(Object value) {
        if (value == null) return "";
        if (value instanceof Number) return hm(((Number) value).intValue());
        String s = String.valueOf(value).trim();
        if (s.indexOf(':') >= 0) return s;
        try { return hm(Integer.parseInt(s)); } catch (Exception e) { return s; }
    }

    static String hm(int minutes) {
        int m = Math.max(0, minutes);
        return String.format(Locale.CHINA, "%02d:%02d", m / 60, m % 60);
    }

    /** 取某个日历时刻的「当天第几分钟」。时钟由调用方给出，测试可注入固定时间。 */
    static int minutesOfDay(Calendar c) {
        if (c == null) return 0;
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    static int nowMinutes() {
        return minutesOfDay(Calendar.getInstance());
    }

    static String hhmm() {
        return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date());
    }

    static String ymd(Date d) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(d);
    }

    static JSONObject current(JSONArray items) {
        if (items == null) return null;
        int now = nowMinutes();
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            int s = minutes(it.opt("s")), e = minutes(it.opt("e"));
            if (now >= s && now < e) return it;
        }
        return null;
    }

    static JSONObject next(JSONArray items) {
        if (items == null) return null;
        int now = nowMinutes();
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            if (minutes(it.opt("s")) > now) return it;
        }
        return null;
    }

    static int gapTo(JSONObject it) {
        return it == null ? 9999 : minutes(it.opt("s")) - nowMinutes();
    }

    static int remaining(JSONObject it) {
        if (it == null) return 0;
        return Math.max(0, minutes(it.opt("e")) - nowMinutes());
    }

    static String timeRange(JSONObject it) {
        if (it == null) return "";
        return clock(it.opt("s")) + "–" + clock(it.opt("e"));
    }

    static String place(JSONObject it) {
        return it == null ? "" : it.optString("room", "");
    }

    static String teacher(JSONObject it) {
        return it == null ? "" : it.optString("teacher", "");
    }

    static String name(JSONObject it) {
        return it == null ? "" : it.optString("name", "");
    }

    /**
     * 周视图格子只有三十几 dp 宽，全名会被压成三行、每行断字。这里压到 6 个字以内：
     * 去掉括号补充（「高等数学（上）」→「高等数学」）与「实验 / 上机 / 理论」这类后缀。
     */
    static String shortName(JSONObject it) {
        String n = name(it);
        if (n == null) return "";
        n = n.replaceAll("（[^）]*）", "").replaceAll("\\([^)]*\\)", "");
        String[] suf = {"课程设计", "实验", "上机", "理论"};
        for (String x : suf) {
            if (n.endsWith(x) && n.length() > x.length() + 1) n = n.substring(0, n.length() - x.length());
        }
        n = n.trim();
        return n.length() > 6 ? n.substring(0, 6) : n;
    }

    static String shortPlace(JSONObject it) {
        String p = place(it);
        return p.replace("管理楼", "管").replace("工学馆", "工")
            .replace("综合楼", "综").replace("教学楼", "教")
            .replace("实验楼", "实").replace("图书馆", "图");
    }

    static String joinMeta(JSONObject it) {
        if (it == null) return "";
        String t = timeRange(it), p = place(it);
        return p.length() > 0 ? (t + " · " + p) : t;
    }

    static String joinShortMeta(JSONObject it) {
        if (it == null) return "";
        String t = timeRange(it), p = shortPlace(it);
        return p.length() > 0 ? (t + " · " + p) : t;
    }

    static String statusLabel(JSONArray items, JSONObject cur, JSONObject nxt) {
        if (items == null || items.length() == 0) return "今天没有课";
        if (cur != null) return "正在上课";
        if (nxt != null && gapTo(nxt) <= 45) return "即将上课";
        if (nxt == null) return "今日课程结束";
        return "暂无课程";
    }

    static String statusDetail(JSONObject cur, JSONObject nxt) {
        if (cur != null) return "剩余 " + remaining(cur) + " 分钟";
        if (nxt != null) {
            int g = gapTo(nxt);
            return g <= 45 ? (g + " 分钟后开始") : (clock(nxt.opt("s")) + " 开始");
        }
        return "今天没有更多安排";
    }

    static String nextText(JSONObject nxt, JSONObject tomorrow) {
        if (nxt != null) {
            String p = place(nxt);
            return clock(nxt.opt("s")) + " · " + name(nxt) + (p.length() > 0 ? (" · " + p) : "");
        }
        if (tomorrow != null) {
            return "明天 " + clock(tomorrow.opt("s")) + " · " + name(tomorrow);
        }
        return "今天课程结束";
    }

    static String shortNextText(JSONObject nxt, JSONObject tomorrow) {
        if (nxt != null) {
            String p = shortPlace(nxt);
            return clock(nxt.opt("s")) + " · " + name(nxt) + (p.length() > 0 ? (" · " + p) : "");
        }
        if (tomorrow != null) {
            return "明天 " + clock(tomorrow.opt("s")) + " · " + name(tomorrow);
        }
        return "今天课程结束";
    }

    static int statusBg(JSONObject cur, JSONObject nxt) {
        if (cur != null) return R.drawable.widget_status_class;
        if (nxt != null && gapTo(nxt) <= 45) return R.drawable.widget_status_next;
        return R.drawable.widget_status_none;
    }

    static int statusColor(JSONObject cur, JSONObject nxt) {
        if (cur != null) return R.color.widget_status_class_text;
        if (nxt != null && gapTo(nxt) <= 45) return R.color.widget_status_next_text;
        return R.color.widget_status_none_text;
    }

    static int colorIndex(String s) {
        if (s == null) return 6;
        int h = 0;
        for (int i = 0; i < s.length(); i++) h += s.charAt(i);
        return h % 6;
    }

    static int courseBg(JSONObject it) {
        return courseBg(it, false);
    }

    /** today=true 时返回今天列专用的描边版本，与同色系课程卡区分开。 */
    static int courseBg(JSONObject it, boolean today) {
        if (it == null) return R.drawable.widget_course_none;
        switch (colorIndex(name(it))) {
            case 0: return today ? R.drawable.widget_course_blue_today : R.drawable.widget_course_blue;
            case 1: return today ? R.drawable.widget_course_green_today : R.drawable.widget_course_green;
            case 2: return today ? R.drawable.widget_course_amber_today : R.drawable.widget_course_amber;
            case 3: return today ? R.drawable.widget_course_rose_today : R.drawable.widget_course_rose;
            case 4: return today ? R.drawable.widget_course_teal_today : R.drawable.widget_course_teal;
            case 5: return today ? R.drawable.widget_course_violet_today : R.drawable.widget_course_violet;
            default: return R.drawable.widget_course_none;
        }
    }

    static int accent(JSONObject it) {
        if (it == null) return 0xFF8A97A8;
        int[] c = {0xFF5B7FAF, 0xFF5E9276, 0xFFB58A46, 0xFFB87986, 0xFF5C969D, 0xFF8375B5};
        return c[colorIndex(name(it))];
    }
}

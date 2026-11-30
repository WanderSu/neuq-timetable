package com.neuq.tt;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class TodayWidget extends AppWidgetProvider {
    static final String P = WidgetData.P;
    static final String TICK = "com.neuq.tt.WIDGET_TICK";
    private static final int REQ = 700;

    static void update(Context c, int id) {
        WidgetTrace.add(c, "today.update", "id=" + id + " begin");
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        try {
            m.updateAppWidget(id, safeBuild(c, id));
            WidgetTrace.add(c, "today.update", "id=" + id + " updateAppWidget returned");
        } catch (Throwable t) {
            WidgetTrace.add(c, "today.update", "id=" + id + " FAIL " + t);
        }
    }

    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, TodayWidget.class));
        WidgetTrace.add(c, "today.refresh", "ids=" + ids.length);
        for (int id : ids) update(c, id);
        if (ids.length > 0 || WeekWidget.hasWidgets(c)) schedule(c);
    }

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        WidgetTrace.add(c, "today.onUpdate", "ids=" + (ids == null ? -1 : ids.length));
        if (ids != null) for (int id : ids) {
            try {
                m.updateAppWidget(id, safeBuild(c, id));
                WidgetTrace.add(c, "today.onUpdate", "id=" + id + " updateAppWidget returned");
            } catch (Throwable t) {
                WidgetTrace.add(c, "today.onUpdate", "id=" + id + " FAIL " + t);
            }
        }
        schedule(c);
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) {
        WidgetTrace.add(c, "today.optionsChanged", "id=" + id + " options=" + (o == null ? "null" : o.keySet()));
        try { m.updateAppWidget(id, safeBuild(c, id)); }
        catch (Throwable t) { WidgetTrace.add(c, "today.optionsChanged", "FAIL " + t); }
    }

    @Override public void onEnabled(Context c) {
        WidgetTrace.add(c, "today.onEnabled", "");
        schedule(c);
    }

    @Override public void onDisabled(Context c) {
        WidgetTrace.add(c, "today.onDisabled", "");
        cancelTickIfUnused(c);
    }

    @Override public void onRestored(Context c, int[] oldIds, int[] newIds) {
        WidgetTrace.add(c, "today.onRestored", "old=" + (oldIds == null ? -1 : oldIds.length)
            + " new=" + (newIds == null ? -1 : newIds.length));
        if (newIds != null) for (int id : newIds) update(c, id);
        schedule(c);
    }

    @Override public void onReceive(Context c, Intent in) {
        String a = in == null ? "" : in.getAction();
        WidgetTrace.add(c, "today.onReceive", a);
        if (TICK.equals(a)) {
            refresh(c);
            WeekWidget.refresh(c);
            return;
        }
        super.onReceive(c, in);
    }

    static boolean hasWidgets(Context c) {
        return AppWidgetManager.getInstance(c)
            .getAppWidgetIds(new ComponentName(c, TodayWidget.class)).length > 0;
    }

    static void cancelTickIfUnused(Context c) {
        boolean today = hasWidgets(c), week = WeekWidget.hasWidgets(c);
        WidgetTrace.add(c, "today.cancelTick", "today=" + today + " week=" + week);
        if (today || week) return;
        cancelAlarms(c);
    }

    static void cancelAlarms(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.cancel(tickIntent(c));
    }

    /** 清除全部数据时使用：删快照、把已存在的组件刷新为空态、取消边界闹钟。 */
    static void clear(Context c) {
        c.getSharedPreferences(P, Context.MODE_PRIVATE).edit().remove("data").apply();
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, TodayWidget.class));
        for (int id : ids) update(c, id);
        cancelAlarms(c);
        WidgetTrace.add(c, "today.clear", "ids=" + ids.length);
    }

    static RemoteViews safeBuild(Context c, int id) {
        WidgetTrace.add(c, "today.safeBuild", "id=" + id + " begin");
        try {
            RemoteViews v = build(c, id);
            WidgetTrace.add(c, "today.safeBuild", "id=" + id + " success layout="
                + (v == null ? "null" : v.getLayoutId()));
            return v;
        } catch (Throwable t) {
            WidgetTrace.add(c, "today.safeBuild", "id=" + id + " FAIL " + t);
            Log.e("NEUQ_WIDGET", "today build failed for " + id, t);
            return fallback(c, id);
        }
    }

    private static Bundle options(Context c, int id) {
        Bundle o = AppWidgetManager.getInstance(c).getAppWidgetOptions(id);
        WidgetTrace.add(c, "today.options", "id=" + id + " keys=" + (o == null ? "null" : o.keySet()));
        return o == null ? new Bundle() : o;
    }

    static RemoteViews build(Context c, int id) {
        Bundle o = options(c, id);
        int w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
            o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250));
        int h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
            o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 140));
        if (w <= 0) w = 250;
        if (h <= 0) h = 140;
        boolean small = w < 200 || h < 125;
        boolean medium = !small && h < 205;
        boolean detailed = !small && !medium;

        WidgetData d = WidgetData.load(c);
        WidgetTrace.add(c, "today.build", "id=" + id + " w=" + w + " h=" + h
            + " small=" + small + " medium=" + medium + " valid=" + d.valid()
            + " todayIndex=" + d.todayIndex());
        int layout = small ? R.layout.widget_today_small
            : (medium ? R.layout.widget_today_medium : R.layout.widget_today);
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        WidgetTrace.add(c, "today.build", "layout=" + layout + " created");

        boolean hasToday = d.valid() && d.todayIndex() >= 0;
        JSONArray todayItems = hasToday ? d.items(d.todayIndex()) : new JSONArray();
        JSONObject cur = WidgetData.current(todayItems);
        JSONObject nxt = WidgetData.next(todayItems);
        JSONObject focus = cur != null ? cur : nxt;
        JSONObject tomorrow = d.tomorrowFirst();

        v.setTextViewText(R.id.widget_date, d.dateText());
        v.setTextViewText(R.id.widget_week, d.weekLabel());

        String status = hasToday
            ? WidgetData.statusLabel(todayItems, cur, nxt)
            : "课表待同步";
        v.setTextViewText(R.id.widget_status, status);
        v.setInt(R.id.widget_status, "setBackgroundResource",
            hasToday ? WidgetData.statusBg(cur, nxt) : R.drawable.widget_status_none);
        v.setTextColor(R.id.widget_status, c.getResources().getColor(
            hasToday ? WidgetData.statusColor(cur, nxt) : R.color.widget_status_none_text));

        if (!hasToday) {
            v.setInt(R.id.widget_hero, "setBackgroundResource", R.drawable.widget_course_none);
            v.setInt(R.id.widget_accent, "setBackgroundColor", 0xFF8A97A8);
            v.setTextViewText(R.id.widget_name, d.valid() ? "本周课表待同步" : "还没有课表");
            v.setTextViewText(R.id.widget_meta, d.valid() ? "打开 App 刷新本周" : "登录教务后会自动同步");
            v.setTextViewText(R.id.widget_next, "点开 App 完成一次同步");
            if (detailed) {
                v.setViewVisibility(R.id.widget_list_title, View.GONE);
                v.setViewVisibility(R.id.widget_list, View.GONE);
            }
        } else if (focus == null) {
            v.setInt(R.id.widget_hero, "setBackgroundResource", R.drawable.widget_course_none);
            v.setInt(R.id.widget_accent, "setBackgroundColor", 0xFF8A97A8);
            v.setTextViewText(R.id.widget_name, "今天没有课");
            v.setTextViewText(R.id.widget_meta, "今天没有更多安排");
            v.setTextViewText(R.id.widget_next, WidgetData.nextText(null, tomorrow));
            if (detailed) {
                v.setViewVisibility(R.id.widget_list_title, View.GONE);
                v.setViewVisibility(R.id.widget_list, View.GONE);
            }
        } else {
            v.setInt(R.id.widget_hero, "setBackgroundResource", WidgetData.courseBg(focus));
            v.setInt(R.id.widget_accent, "setBackgroundColor", WidgetData.accent(focus));
            v.setTextViewText(R.id.widget_name, WidgetData.name(focus));
            boolean compact = small || medium;
            v.setTextViewText(R.id.widget_meta,
                compact ? WidgetData.joinShortMeta(focus) : WidgetData.joinMeta(focus));
            v.setTextViewText(R.id.widget_next,
                compact ? WidgetData.shortNextText(nxt, tomorrow) : WidgetData.nextText(nxt, tomorrow));
            if (detailed) {
                v.setTextViewText(R.id.widget_list_title, "今日安排");
            }
        }

        if (detailed) {
            int rows = fillRows(c, v, d, todayItems, focus, h);
            boolean tall = h >= 205 && rows > 0;
            v.setViewVisibility(R.id.widget_list_title, tall ? View.VISIBLE : View.GONE);
            v.setViewVisibility(R.id.widget_list, tall ? View.VISIBLE : View.GONE);
        }

        Intent open = new Intent(c, MainActivity.class);
        open.setAction(Intent.ACTION_MAIN);
        open.addCategory(Intent.CATEGORY_LAUNCHER);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.widget_root,
            PendingIntent.getActivity(c, 10, open, piFlags()));
        WidgetTrace.add(c, "today.build", "id=" + id + " content+click set, hasToday=" + hasToday
            + " focus=" + (focus == null ? "null" : WidgetData.name(focus)));
        return v;
    }

    /** 诊断用：用最小 RemoteViews 覆盖今日组件，判断 Provider 更新与 launcher 渲染是否正常。 */
    static void probe(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, TodayWidget.class));
        WidgetTrace.add(c, "today.probe", "ids=" + ids.length + " begin");
        for (int id : ids) {
            try {
                RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_today_probe);
                v.setTextViewText(R.id.widget_probe_title, "组件渲染正常");
                v.setTextViewText(R.id.widget_probe_sub, "点按打开 App 恢复课表");
                Intent open = new Intent(c, MainActivity.class);
                open.setAction(Intent.ACTION_MAIN);
                open.addCategory(Intent.CATEGORY_LAUNCHER);
                open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                v.setOnClickPendingIntent(R.id.widget_probe_root,
                    PendingIntent.getActivity(c, 10, open, piFlags()));
                m.updateAppWidget(id, v);
                WidgetTrace.add(c, "today.probe", "id=" + id + " probe update returned");
            } catch (Throwable t) {
                WidgetTrace.add(c, "today.probe", "id=" + id + " FAIL " + t);
            }
        }
    }

    private static RemoteViews fallback(Context c, int id) {
        WidgetTrace.add(c, "today.fallback", "id=" + id);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_today_fallback);
        v.setTextViewText(R.id.widget_date, "东秦课表");
        v.setTextViewText(R.id.widget_week, "组件");
        v.setTextViewText(R.id.widget_status, "读取失败");
        v.setTextViewText(R.id.widget_name, "点按打开 App 刷新");
        v.setTextViewText(R.id.widget_meta, "课表数据仍在本机");
        v.setTextViewText(R.id.widget_next, "不会影响已有课程");
        Intent open = new Intent(c, MainActivity.class);
        open.setAction(Intent.ACTION_MAIN);
        open.addCategory(Intent.CATEGORY_LAUNCHER);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.widget_root,
            PendingIntent.getActivity(c, 10, open, piFlags()));
        return v;
    }

    static RemoteViews fallbackForWeek(Context c, int id) {
        RemoteViews v = fallback(c, id);
        v.setTextViewText(R.id.widget_week, "周课表");
        v.setTextViewText(R.id.widget_status, "读取失败");
        v.setTextViewText(R.id.widget_name, "点按打开 App 刷新");
        return v;
    }

    private static int fillRows(Context c, RemoteViews v, WidgetData d, JSONArray items,
                                JSONObject focus, int h) {
        int[] row = {R.id.widget_row1, R.id.widget_row2, R.id.widget_row3};
        int[] time = {R.id.widget_lt1, R.id.widget_lt2, R.id.widget_lt3};
        int[] name = {R.id.widget_ln1, R.id.widget_ln2, R.id.widget_ln3};
        int[] room = {R.id.widget_lr1, R.id.widget_lr2, R.id.widget_lr3};
        List<JSONObject> future = new ArrayList<JSONObject>();
        if (d.valid()) {
            int now = WidgetData.nowMinutes();
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it != null && WidgetData.minutes(it.opt("s")) > now) future.add(it);
            }
        }
        int start = 0;
        int maxRows = h >= 260 ? 3 : 2;
        if (focus != null && !future.isEmpty() && future.get(0) == focus) start = 1;
        for (int i = 0; i < row.length; i++) {
            if (i >= maxRows || i + start >= future.size()) {
                v.setViewVisibility(row[i], View.GONE);
                continue;
            }
            JSONObject it = future.get(i + start);
            v.setViewVisibility(row[i], View.VISIBLE);
            v.setTextViewText(time[i], WidgetData.clock(it.opt("s")));
            v.setTextViewText(name[i], WidgetData.name(it));
            v.setTextViewText(room[i], WidgetData.place(it));
        }
        return Math.max(0, Math.min(maxRows, future.size() - start));
    }

    static void save(Context c, String json) {
        WidgetTrace.add(c, "today.save", "jsonLength=" + (json == null ? -1 : json.length()));
        SharedPreferences sp = c.getSharedPreferences(P, Context.MODE_PRIVATE);
        sp.edit().putString("data", json).apply();
        refresh(c);
        WeekWidget.refresh(c);
        schedule(c);
    }

    static void schedule(Context c) {
        long at = nextBoundary(WidgetData.load(c));
        if (at <= 0) return;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = tickIntent(c);
        am.cancel(pi);
        long now = System.currentTimeMillis();
        if (at < now + 1500) at = now + 60000;
        WidgetTrace.add(c, "today.schedule", "at=" + at);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (Exception e) {
            try { am.set(AlarmManager.RTC_WAKEUP, at, pi); } catch (Exception ignored) {}
        }
    }

    private static PendingIntent tickIntent(Context c) {
        Intent i = new Intent(c, TodayWidget.class).setAction(TICK);
        return PendingIntent.getBroadcast(c, REQ, i, piFlags());
    }

    private static int piFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT
            | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
    }

    /** 只在上下课边界和零点醒来一次；失败就退到 6 小时后，不做轮询。 */
    private static long nextBoundary(WidgetData d) {
        long now = System.currentTimeMillis();
        long best = Long.MAX_VALUE;
        int ti = d.valid() ? d.todayIndex() : -1;
        if (ti >= 0) {
            JSONArray a = d.items(ti), b = d.items(ti + 1);
            best = min(best, boundary(a, d.today, now));
            JSONObject nb = d.day(ti + 1);
            if (nb != null) best = min(best, boundary(b, nb.optString("date"), now));
            String tom = nb == null ? "" : nb.optString("date");
            if (tom.length() > 0) best = min(best, at(tom, "00:05", now));
        }
        if (best == Long.MAX_VALUE) best = now + 6L * 60L * 60L * 1000L;
        return best;
    }

    private static long boundary(JSONArray items, String date, long now) {
        long best = Long.MAX_VALUE;
        if (items == null || date == null || date.length() == 0) return best;
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            best = min(best, at(date, WidgetData.clock(it.opt("s")), now));
            best = min(best, at(date, WidgetData.clock(it.opt("e")), now));
        }
        return best;
    }

    private static long at(String date, String hm, long now) {
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).parse(date + " " + hm);
            long t = d == null ? 0 : d.getTime();
            return t > now + 1500 ? t : Long.MAX_VALUE;
        } catch (Exception e) { return Long.MAX_VALUE; }
    }

    private static long min(long a, long b) { return a < b ? a : b; }
}

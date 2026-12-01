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
            push(m, c, id, safeBuild(c, id));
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
                push(m, c, id, safeBuild(c, id));
                WidgetTrace.add(c, "today.onUpdate", "id=" + id + " updateAppWidget returned");
            } catch (Throwable t) {
                WidgetTrace.add(c, "today.onUpdate", "id=" + id + " FAIL " + t);
            }
        }
        schedule(c);
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) {
        WidgetTrace.add(c, "today.optionsChanged", "id=" + id + " options=" + (o == null ? "null" : o.keySet()));
        try { push(m, c, id, safeBuild(c, id)); }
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
            DaysWidget.refresh(c);
            ExamWidget.refresh(c);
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
        DaysWidget.refresh(c);
        ExamWidget.refresh(c);
        cancelAlarms(c);
        WidgetTrace.add(c, "today.clear", "ids=" + ids.length);
    }

    private static void push(AppWidgetManager m, Context c, int id, RemoteViews v) {
        m.updateAppWidget(id, v);
        try { m.notifyAppWidgetViewDataChanged(id, R.id.widget_list); } catch (Throwable ignored) {}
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
        /* 2x2 也走列表：高度不够时用户仍能上下滑动看后面的课，只是换成紧凑布局。
           只有 1x1 这种连一行都放不下的情况才退回单卡。 */
        boolean small = w < 200 || h < 125;
        boolean tiny = h < 78;

        WidgetData d = WidgetData.load(c);
        WidgetTrace.add(c, "today.build", "id=" + id + " w=" + w + " h=" + h
            + " small=" + small + " valid=" + d.valid() + " todayIndex=" + d.todayIndex());
        return tiny ? buildSmall(c, d) : buildList(c, d, small);
    }

    /** 小尺寸：单卡展示当前/下一节课。 */
    private static RemoteViews buildSmall(Context c, WidgetData d) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_today_small);
        boolean hasToday = d.valid() && d.todayIndex() >= 0;
        JSONArray todayItems = hasToday ? d.items(d.todayIndex()) : new JSONArray();
        JSONObject cur = WidgetData.current(todayItems);
        JSONObject nxt = WidgetData.next(todayItems);
        JSONObject focus = cur != null ? cur : nxt;
        JSONObject tomorrow = d.tomorrowFirst();

        v.setTextViewText(R.id.widget_date, d.dateText());
        v.setTextViewText(R.id.widget_week, d.weekLabel());

        String status = hasToday ? WidgetData.statusLabel(todayItems, cur, nxt) : "课表待同步";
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
        } else if (focus == null) {
            v.setInt(R.id.widget_hero, "setBackgroundResource", R.drawable.widget_course_none);
            v.setInt(R.id.widget_accent, "setBackgroundColor", 0xFF8A97A8);
            v.setTextViewText(R.id.widget_name, "今天没有课");
            v.setTextViewText(R.id.widget_meta, "今天没有更多安排");
            v.setTextViewText(R.id.widget_next, WidgetData.nextText(null, tomorrow));
        } else {
            v.setInt(R.id.widget_hero, "setBackgroundResource", WidgetData.courseBg(focus));
            v.setInt(R.id.widget_accent, "setBackgroundColor", WidgetData.accent(focus));
            v.setTextViewText(R.id.widget_name, WidgetData.name(focus));
            v.setTextViewText(R.id.widget_meta, WidgetData.joinShortMeta(focus));
            v.setTextViewText(R.id.widget_next, WidgetData.shortNextText(nxt, tomorrow));
        }
        v.setOnClickPendingIntent(R.id.widget_root, openApp(c));
        return v;
    }

    /** 一行标题 + 可上下滑动的课程列表；compact 用于 2x2，标题与内边距压缩。 */
    private static RemoteViews buildList(Context c, WidgetData d, boolean compact) {
        RemoteViews v = new RemoteViews(c.getPackageName(),
            compact ? R.layout.widget_today_list_compact : R.layout.widget_today_list);
        String sem = d.sem(), week = d.weekLabel();
        String left = sem.length() > 0 ? sem : "东秦课表";
        if (week.length() > 0 && !week.equals("东秦课表")) left = left + " · " + week;
        v.setTextViewText(R.id.widget_term, left);
        v.setTextViewText(R.id.widget_date, WidgetData.shortNow());
        v.setEmptyView(R.id.widget_list, R.id.widget_empty);
        v.setTextViewText(R.id.widget_empty, emptyText(d));
        v.setRemoteAdapter(R.id.widget_list,
            new Intent(c, TodayWidgetService.class).putExtra("compact", compact));
        v.setPendingIntentTemplate(R.id.widget_list, openApp(c));
        v.setOnClickPendingIntent(R.id.widget_root, openApp(c));
        return v;
    }

    /** 空态文案：优先提示明天第一节课，避免组件只剩一句「没有课」。 */
    private static String emptyText(WidgetData d) {
        if (!d.valid()) return "还没有课表\n打开 App 完成一次同步";
        if (d.todayIndex() < 0) return "本周课表待同步\n打开 App 刷新";
        JSONObject t = d.tomorrowFirst();
        if (t != null) {
            return "今天没有课\n明天 " + WidgetData.timeRange(t) + " " + WidgetData.name(t);
        }
        return "今天没有课";
    }

    private static PendingIntent openApp(Context c) {
        Intent open = new Intent(c, MainActivity.class);
        open.setAction(Intent.ACTION_MAIN);
        open.addCategory(Intent.CATEGORY_LAUNCHER);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, 10, open, piFlags());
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

    static void save(Context c, String json) {
        WidgetTrace.add(c, "today.save", "jsonLength=" + (json == null ? -1 : json.length()));
        SharedPreferences sp = c.getSharedPreferences(P, Context.MODE_PRIVATE);
        sp.edit().putString("data", json).apply();
        refresh(c);
        WeekWidget.refresh(c);
        DaysWidget.refresh(c);
        ExamWidget.refresh(c);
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

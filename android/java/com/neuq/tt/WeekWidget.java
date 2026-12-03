package com.neuq.tt;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

/** 周课表：3 天议程 / 5 列网格 / 7 列网格，均为 RemoteViews。 */
public class WeekWidget extends AppWidgetProvider {
    /** 清除全部数据时使用：周组件读的是同一份快照，刷新为空态并取消边界闹钟。 */
    static void clear(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, WeekWidget.class));
        for (int id : ids) update(c, id);
        TodayWidget.cancelAlarms(c);
        WidgetTrace.add(c, "week.clear", "ids=" + ids.length);
    }

    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, WeekWidget.class));
        WidgetTrace.add(c, "week.refresh", "ids=" + ids.length);
        for (int id : ids) update(c, id);
        TodayWidget.schedule(c);
    }

    static boolean hasWidgets(Context c) {
        return AppWidgetManager.getInstance(c)
            .getAppWidgetIds(new ComponentName(c, WeekWidget.class)).length > 0;
    }

    static void update(Context c, int id) {
        try {
            AppWidgetManager.getInstance(c).updateAppWidget(id, safeBuild(c, id));
            WidgetTrace.add(c, "week.update", "id=" + id + " updateAppWidget returned");
        } catch (Throwable t) {
            WidgetTrace.add(c, "week.update", "id=" + id + " FAIL " + t);
        }
    }

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        WidgetTrace.add(c, "week.onUpdate", "ids=" + (ids == null ? -1 : ids.length));
        if (ids != null) for (int id : ids) update(c, id);
        TodayWidget.schedule(c);
    }

    @Override public void onEnabled(Context c) {
        WidgetTrace.add(c, "week.onEnabled", "");
        TodayWidget.schedule(c);
    }

    @Override public void onDisabled(Context c) {
        WidgetTrace.add(c, "week.onDisabled", "");
        TodayWidget.cancelTickIfUnused(c);
    }

    @Override public void onRestored(Context c, int[] oldIds, int[] newIds) {
        WidgetTrace.add(c, "week.onRestored", "old=" + (oldIds == null ? -1 : oldIds.length)
            + " new=" + (newIds == null ? -1 : newIds.length));
        if (newIds != null) for (int id : newIds) update(c, id);
        TodayWidget.schedule(c);
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) {
        WidgetTrace.add(c, "week.optionsChanged", "id=" + id + " options=" + (o == null ? "null" : o.keySet()));
        update(c, id);
    }

    static RemoteViews safeBuild(Context c, int id) {
        try {
            RemoteViews v = build(c, id);
            WidgetTrace.add(c, "week.safeBuild", "id=" + id + " success layout=" + v.getLayoutId());
            return v;
        } catch (Throwable t) {
            WidgetTrace.add(c, "week.safeBuild", "id=" + id + " FAIL " + t);
            return TodayWidget.fallbackForWeek(c, id);
        }
    }

    static RemoteViews build(Context c, int id) {
        Bundle o = AppWidgetManager.getInstance(c).getAppWidgetOptions(id);
        if (o == null) o = new Bundle();
        int w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
            o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250));
        int h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
            o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 200));
        if (w <= 0) w = 250;
        if (h <= 0) h = 200;
        boolean compact = w < 250 || h < 190;
        boolean large = w >= 330 && h >= 300;

        WidgetData d = WidgetData.load(c);
        boolean ok = d.valid();
        int ti = ok ? d.todayIndex() : -1;
        boolean stale = ok && ti < 0;
        int layout = compact ? R.layout.widget_week_compact
            : (large ? R.layout.widget_week_large : R.layout.widget_week);
        WidgetTrace.add(c, "week.build", "id=" + id + " w=" + w + " h=" + h
            + " compact=" + compact + " large=" + large + " valid=" + ok + " todayIndex=" + ti);
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);

        v.setTextViewText(R.id.widget_week_title, ok && !stale ? d.weekLabel() : "东秦课表");
        v.setTextViewText(R.id.widget_week_range,
            ok && !stale ? d.weekRange() : "打开 App 同步本周课表");
        v.setTextViewText(R.id.widget_week_foot, foot(d, ok, stale, ti, compact, large));

        if (compact) compact(c, v, d, ok, ti, stale, h);
        else grid(c, v, d, ok, ti, stale, large);

        Intent open = new Intent(c, MainActivity.class);
        open.setAction(Intent.ACTION_MAIN);
        open.addCategory(Intent.CATEGORY_LAUNCHER);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.widget_week_root,
            PendingIntent.getActivity(c, 11, open, piFlags()));
        WidgetTrace.add(c, "week.build", "id=" + id + " content+click set");
        return v;
    }

    private static String foot(WidgetData d, boolean ok, boolean stale, int ti,
                               boolean compact, boolean large) {
        if (!ok || stale) return "";
        /* 从「周末几门」换成「本周还剩几门」：用户看组件最想知道的是还有多少课。 */
        int left = 0;
        for (int i = 0; i < 7; i++) {
            JSONArray a = d.items(i);
            if (a == null) continue;
            for (int j = 0; j < a.length(); j++) {
                JSONObject it = a.optJSONObject(j);
                if (it == null) continue;
                if (i > ti || (i == ti && WidgetData.minutes(it.opt("e")) > WidgetData.nowMinutes())) left++;
            }
        }
        return "余 " + left + " 门 · " + WidgetData.hhmm();
    }

    private static void compact(Context c, RemoteViews v, WidgetData d, boolean ok,
                                int ti, boolean stale, int h) {
        int[] row = {R.id.widget_week_kr1, R.id.widget_week_kr2, R.id.widget_week_kr3};
        int[] slot = {R.id.widget_week_ks1, R.id.widget_week_ks2, R.id.widget_week_ks3};
        int[] day = {R.id.widget_week_kd1, R.id.widget_week_kd2, R.id.widget_week_kd3};
        int[] date = {R.id.widget_week_kdate1, R.id.widget_week_kdate2, R.id.widget_week_kdate3};
        int[] course = {R.id.widget_week_kc1, R.id.widget_week_kc2, R.id.widget_week_kc3};
        int[] count = {R.id.widget_week_kcount1, R.id.widget_week_kcount2, R.id.widget_week_kcount3};
        int start = ok ? (ti >= 0 ? ti : 0) : 0;
        int rows = h < 150 ? 2 : 3;
        if (start + rows > 7) rows = 7 - start;

        for (int i = 0; i < row.length; i++) {
            if (!ok || stale || i >= rows) {
                v.setViewVisibility(row[i], View.GONE);
                continue;
            }
            JSONObject dayObj = d.day(start + i);
            if (dayObj == null) {
                v.setViewVisibility(row[i], View.GONE);
                continue;
            }
            v.setViewVisibility(row[i], View.VISIBLE);
            String ymd = dayObj.optString("date", "");
            boolean today = ymd.equals(d.today);
            v.setTextViewText(day[i], today ? "今天" : WidgetData.weekday(start + i));
            v.setInt(day[i], "setBackgroundResource",
                today ? R.drawable.widget_day_today : R.drawable.widget_day);
            v.setTextColor(day[i], c.getResources().getColor(
                today ? R.color.widget_today_text : R.color.widget_title));
            v.setTextViewText(date[i], WidgetData.md(ymd));

            JSONArray items = dayObj.optJSONArray("items");
            int n = items == null ? 0 : items.length();
            if (n == 0) {
                v.setTextViewText(slot[i], "暂无\n课程");
                v.setTextViewText(course[i], "没有课");
                v.setTextColor(course[i], c.getResources().getColor(R.color.widget_muted));
                v.setTextViewText(count[i], "");
            } else {
                JSONObject it = items.optJSONObject(0);
                String room = WidgetData.place(it);
                v.setTextViewText(slot[i], WidgetData.periodText(it) + "\n" + WidgetData.clock(it.opt("s")));
                v.setTextViewText(course[i], WidgetData.name(it)
                    + (room.length() > 0 ? (" · " + room) : ""));
                v.setTextColor(course[i], c.getResources().getColor(R.color.widget_text));
                v.setTextViewText(count[i], n > 1 ? ("+" + (n - 1)) : "");
            }
        }
    }

    private static void grid(Context c, RemoteViews v, WidgetData d, boolean ok,
                             int ti, boolean stale, boolean large) {
        int cols = 7;
        int[] hd = large
            ? new int[]{R.id.widget_week_lh1, R.id.widget_week_lh2, R.id.widget_week_lh3,
                R.id.widget_week_lh4, R.id.widget_week_lh5, R.id.widget_week_lh6, R.id.widget_week_lh7}
            : new int[]{R.id.widget_week_h1, R.id.widget_week_h2, R.id.widget_week_h3,
                R.id.widget_week_h4, R.id.widget_week_h5, R.id.widget_week_h6, R.id.widget_week_h7};
        int[] dt = large
            ? new int[]{R.id.widget_week_ld1, R.id.widget_week_ld2, R.id.widget_week_ld3,
                R.id.widget_week_ld4, R.id.widget_week_ld5, R.id.widget_week_ld6, R.id.widget_week_ld7}
            : new int[]{R.id.widget_week_d1, R.id.widget_week_d2, R.id.widget_week_d3,
                R.id.widget_week_d4, R.id.widget_week_d5, R.id.widget_week_d6, R.id.widget_week_d7};
        int[] slot = large
            ? new int[]{R.id.widget_week_ls1, R.id.widget_week_ls2, R.id.widget_week_ls3,
                R.id.widget_week_ls4, R.id.widget_week_ls5, R.id.widget_week_ls6}
            : new int[]{R.id.widget_week_s1, R.id.widget_week_s2, R.id.widget_week_s3,
                R.id.widget_week_s4, R.id.widget_week_s5, R.id.widget_week_s6};
        int[][] cell = large
            ? new int[][]{
                {R.id.widget_week_lc11, R.id.widget_week_lc12, R.id.widget_week_lc13, R.id.widget_week_lc14,
                    R.id.widget_week_lc15, R.id.widget_week_lc16, R.id.widget_week_lc17},
                {R.id.widget_week_lc21, R.id.widget_week_lc22, R.id.widget_week_lc23, R.id.widget_week_lc24,
                    R.id.widget_week_lc25, R.id.widget_week_lc26, R.id.widget_week_lc27},
                {R.id.widget_week_lc31, R.id.widget_week_lc32, R.id.widget_week_lc33, R.id.widget_week_lc34,
                    R.id.widget_week_lc35, R.id.widget_week_lc36, R.id.widget_week_lc37},
                {R.id.widget_week_lc41, R.id.widget_week_lc42, R.id.widget_week_lc43, R.id.widget_week_lc44,
                    R.id.widget_week_lc45, R.id.widget_week_lc46, R.id.widget_week_lc47},
                {R.id.widget_week_lc51, R.id.widget_week_lc52, R.id.widget_week_lc53, R.id.widget_week_lc54,
                    R.id.widget_week_lc55, R.id.widget_week_lc56, R.id.widget_week_lc57},
                {R.id.widget_week_lc61, R.id.widget_week_lc62, R.id.widget_week_lc63, R.id.widget_week_lc64,
                    R.id.widget_week_lc65, R.id.widget_week_lc66, R.id.widget_week_lc67}
            }
            : new int[][]{
                {R.id.widget_week_c11, R.id.widget_week_c12, R.id.widget_week_c13, R.id.widget_week_c14, R.id.widget_week_c15, R.id.widget_week_c16, R.id.widget_week_c17},
                {R.id.widget_week_c21, R.id.widget_week_c22, R.id.widget_week_c23, R.id.widget_week_c24, R.id.widget_week_c25, R.id.widget_week_c26, R.id.widget_week_c27},
                {R.id.widget_week_c31, R.id.widget_week_c32, R.id.widget_week_c33, R.id.widget_week_c34, R.id.widget_week_c35, R.id.widget_week_c36, R.id.widget_week_c37},
                {R.id.widget_week_c41, R.id.widget_week_c42, R.id.widget_week_c43, R.id.widget_week_c44, R.id.widget_week_c45, R.id.widget_week_c46, R.id.widget_week_c47},
                {R.id.widget_week_c51, R.id.widget_week_c52, R.id.widget_week_c53, R.id.widget_week_c54, R.id.widget_week_c55, R.id.widget_week_c56, R.id.widget_week_c57},
                {R.id.widget_week_c61, R.id.widget_week_c62, R.id.widget_week_c63, R.id.widget_week_c64, R.id.widget_week_c65, R.id.widget_week_c66, R.id.widget_week_c67}
            };

        JSONObject[][] first = new JSONObject[6][cols];
        int[][] extra = new int[6][cols];
        for (int col = 0; col < cols; col++) {
            JSONArray items = ok ? d.items(col) : null;
            int n = items == null ? 0 : items.length();
            for (int i = 0; i < n; i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null) continue;
                int s = WidgetData.slotOf(it);
                if (s < 0 || s > 5) continue;
                if (first[s][col] == null) first[s][col] = it;
                else extra[s][col]++;
            }
        }

        boolean[] todayCols = new boolean[cols];
        for (int col = 0; col < cols; col++) {
            JSONObject dayObj = ok ? d.day(col) : null;
            todayCols[col] = ok && dayObj != null && d.today.equals(dayObj.optString("date"));
            String ymd = dayObj == null ? "" : dayObj.optString("date", "");
            boolean today = ok && ymd.equals(d.today);
            v.setTextViewText(hd[col], WidgetData.weekday(col));
            v.setInt(hd[col], "setBackgroundResource",
                today ? R.drawable.widget_day_today : R.drawable.widget_day);
            v.setTextColor(hd[col], c.getResources().getColor(
                today ? R.color.widget_today_text : R.color.widget_title));
            v.setTextViewText(dt[col], ok ? WidgetData.md(ymd) : "");
            v.setTextColor(dt[col], c.getResources().getColor(
                today ? R.color.widget_title : R.color.widget_muted));
        }

        for (int s = 0; s < 6; s++) {
            v.setTextViewText(slot[s], WidgetData.slotLabel(s));
            for (int col = 0; col < cols; col++) {
                int id = cell[s][col];
                boolean todayCol = todayCols[col];
                if (!ok || stale || first[s][col] == null) {
                    /* 空格子不再完全透明：一层极淡的底让行列结构可见；
                       今天那一列换成更亮的底色，形成一整条“今天”指示带。 */
                    v.setTextViewText(id, "");
                    v.setInt(id, "setBackgroundResource",
                        todayCol ? R.drawable.widget_cell_today : R.drawable.widget_cell_soft);
                    continue;
                }
                JSONObject it = first[s][col];
                /* 小尺寸（4×4 及以下）格子只有 30dp 出头的宽高，名称折成两行后
                   再塞教室就必然溢出，所以只有大尺寸才带教室；多门课合并的 +N
                   一律跟在名称后，避免再占第三行。 */
                String room = large ? WidgetData.shortPlace(it) : "";
                String text = WidgetData.shortName(it);
                if (room.length() > 0) text = text + "\n" + room;
                if (extra[s][col] > 0) text = text + " +" + extra[s][col];
                v.setTextViewText(id, text);
                v.setInt(id, "setBackgroundResource", WidgetData.courseBg(it));
                v.setTextColor(id, c.getResources().getColor(R.color.widget_course_text));
            }
        }
    }

    private static int piFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT
            | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
    }
}

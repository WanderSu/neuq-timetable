package com.neuq.tt;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * 考试倒计时组件（2x2）：显示离最近一场考试还剩多久。
 *
 * <p>圆环规则：剩余 24 小时及以上时是满环（7 天以上自然也是满的），进入最后一天后
 * 按 24 小时线性衰减到 0。中间大数字，右侧小字标单位：不足 24 小时显示小时，
 * 其余显示天数（不足 1 小时显示分钟）。
 */
public class ExamWidget extends AppWidgetProvider {
    private static final long HOUR = 3600_000L;
    private static final long DAY = 24 * HOUR;

    /* ---------------- 生命周期 ---------------- */

    static void update(Context c, int id) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        try {
            m.updateAppWidget(id, build(c));
            WidgetTrace.add(c, "exam.update", "id=" + id);
        } catch (Throwable t) {
            WidgetTrace.add(c, "exam.update", "id=" + id + " FAIL " + t);
        }
    }

    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, ExamWidget.class));
        for (int id : ids) update(c, id);
        WidgetTrace.add(c, "exam.refresh", "ids=" + ids.length);
        TodayWidget.schedule(c);
    }

    static boolean hasWidgets(Context c) {
        return AppWidgetManager.getInstance(c)
            .getAppWidgetIds(new ComponentName(c, ExamWidget.class)).length > 0;
    }

    /** 清空本地数据后重画（此时快照已为空，会显示「暂无待考安排」）。 */
    static void clear(Context c) { refresh(c); }

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        if (ids != null) for (int id : ids) update(c, id);
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) {
        update(c, id);
    }

    @Override public void onReceive(Context c, Intent in) {
        String a = in == null ? "" : in.getAction();
        if (TodayWidget.TICK.equals(a) || Intent.ACTION_TIME_CHANGED.equals(a)
            || Intent.ACTION_TIMEZONE_CHANGED.equals(a) || Intent.ACTION_DATE_CHANGED.equals(a)) {
            refresh(c);
            return;
        }
        super.onReceive(c, in);
    }

    /* ---------------- 数据 ---------------- */

    /** 最近一场考试（按日期+开始时间排序后取第一个未来的）。 */
    static class Next {
        boolean ok;
        String name = "", when = "", room = "";
        long remainMs;
        /** 自然日差（今天 0、明天 1…）：按日历日算，比 remainMs/24h 的整除更符合直觉。 */
        int days;
    }

    static Next nextExam(Context c) {
        Next n = new Next();
        WidgetData d = WidgetData.load(c);
        if (d.root == null) return n;
        JSONArray arr = d.root.optJSONArray("exams");
        if (arr == null || arr.length() == 0) return n;
        long now = System.currentTimeMillis();
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
        long best = Long.MAX_VALUE;
        JSONObject pick = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject e = arr.optJSONObject(i);
            if (e == null) continue;
            String date = e.optString("date", "");
            String start = e.optString("start", "");
            if (date.length() == 0) continue;
            if (start.length() == 0) start = "08:00";
            long at;
            try { at = f.parse(date + " " + start).getTime(); }
            catch (Exception ex) { continue; }
            if (at < now) continue;
            if (at < best) { best = at; pick = e; }
        }
        if (pick == null) return n;
        n.ok = true;
        n.name = pick.optString("name", "");
        n.room = pick.optString("room", "");
        n.remainMs = Math.max(0, best - now);
        n.days = calendarDays(best);
        n.when = formatWhen(best, pick.optString("end", ""));
        return n;
    }

    /**
     * 两个时刻相隔几个自然日：只看日期不看钟点，今天=0、明天=1。
     * 71 小时（今天 20:00 → 后天 19:00 这种跨 3 个日历日）应显示 3 天，而不是整除得到的 2 天。
     */
    static int calendarDays(long at) {
        Calendar a = Calendar.getInstance();
        a.set(Calendar.HOUR_OF_DAY, 0); a.set(Calendar.MINUTE, 0);
        a.set(Calendar.SECOND, 0); a.set(Calendar.MILLISECOND, 0);
        Calendar b = Calendar.getInstance();
        b.setTimeInMillis(at);
        b.set(Calendar.HOUR_OF_DAY, 0); b.set(Calendar.MINUTE, 0);
        b.set(Calendar.SECOND, 0); b.set(Calendar.MILLISECOND, 0);
        return (int) Math.round((b.getTimeInMillis() - a.getTimeInMillis()) / (double) DAY);
    }

    /** "12.24 周四 14:00" 或 "12.24 周四 14:00–16:00"。 */
    private static String formatWhen(long at, String end) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(at);
        String[] wd = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        String s = new SimpleDateFormat("M.d", Locale.CHINA).format(new Date(at))
            + " " + wd[cal.get(Calendar.DAY_OF_WEEK) - 1]
            + " " + new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(at));
        if (end != null && end.length() > 0) s = s + "–" + end;
        return s;
    }

    /* ---------------- 视图 ---------------- */

    static RemoteViews build(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_exam);
        Next n = nextExam(c);

        if (!n.ok) {
            v.setTextViewText(R.id.exam_name, "考试倒计时");
            v.setTextViewText(R.id.exam_num, "—");
            v.setTextViewText(R.id.exam_unit, "");
            v.setTextViewText(R.id.exam_when, "暂无待考安排");
            v.setTextViewText(R.id.exam_room, "");
            v.setImageViewBitmap(R.id.exam_ring, ring(c, 0f, false));
        } else {
            v.setTextViewText(R.id.exam_name, n.name);
            float pct = progress(n.remainMs);
            boolean urgent = n.remainMs < HOUR;
            v.setImageViewBitmap(R.id.exam_ring, ring(c, pct, urgent));
            /* ≥1 天按自然日显示（12/1 20:00 看 12/4 19:00 是 3 天），当天才退回小时/分钟。 */
            v.setTextViewText(R.id.exam_num, n.days >= 1 ? String.valueOf(n.days) : number(n.remainMs));
            v.setTextViewText(R.id.exam_unit, n.days >= 1 ? "天" : unit(n.remainMs));
            v.setTextViewText(R.id.exam_when, n.when);
            v.setTextViewText(R.id.exam_room, n.room);
        }

        PendingIntent open = TodayWidgetService.openApp(c);
        v.setOnClickPendingIntent(R.id.exam_root, open);
        v.setOnClickPendingIntent(R.id.exam_ring, open);
        WidgetTrace.add(c, "exam.build", n.ok ? ("remain=" + n.remainMs / 60000 + "min") : "none");
        return v;
    }

    /**
     * 圆环进度：分两段量程。
     * <ul>
     *   <li>1–7 天：以 7 天为满进度（7 天及以上满环，24 小时时约 14%）</li>
     *   <li>0–24 小时：以 24 小时为满进度（剩 24 小时即满环，向考试时刻衰减到 0）</li>
     * </ul>
     */
    static float progress(long remain) {
        if (remain >= 7 * DAY) return 1f;
        if (remain >= DAY) return remain / (float) (7 * DAY);
        return Math.max(0f, remain / (float) DAY);
    }

    static String number(long remain) {
        if (remain >= DAY) return String.valueOf(remain / DAY);
        if (remain >= HOUR) return String.valueOf(remain / HOUR);
        return String.valueOf(Math.max(0, remain / 60000));
    }

    static String unit(long remain) {
        if (remain >= DAY) return "天";
        if (remain >= HOUR) return "小时";
        return "分钟";
    }

    /** 画圆环：底环 + 进度弧。urgent 时用红色。 */
    private static Bitmap ring(Context c, float pct, boolean urgent) {
        float density = c.getResources().getDisplayMetrics().density;
        int size = Math.max(120, Math.round(104 * density));
        Bitmap bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        float stroke = size * 0.085f;
        float r = (size - stroke) / 2f - size * 0.02f;
        float cx = size / 2f, cy = size / 2f;
        RectF box = new RectF(cx - r, cy - r, cx + r, cy + r);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(stroke);
        p.setColor(0x1F0E2340);
        cv.drawCircle(cx, cy, r, p);

        if (pct > 0f) {
            p.setColor(urgent ? 0xFFD9534F : 0xFF2F6BD8);
            p.setStrokeCap(Paint.Cap.ROUND);
            cv.drawArc(box, -90f, 360f * Math.min(1f, pct), false, p);
        }
        return bm;
    }
}

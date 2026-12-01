package com.neuq.tt;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 考试提醒：按「开考时间 − 提前分钟数」挂精确闹钟，通知走独立渠道，
 * 用户可以单独关掉考试提醒而不影响上课提醒。
 *
 * <p>本版修正：上限 20 → 50；排程前显式判断精确闹钟能力并明确降级；
 * 取消用 FLAG_NO_CREATE；重排时按新序号重新落库，不再出现「存的是 BASE+n++、
 * 重排用 BASE+i」的错位。
 */
public class ExamReminders {
    static final String P = "neuq_exam_reminders";
    private static final int BASE = 6000;
    private static final int MAX = 50;
    private static final long MIN_LEAD = 1000L;
    /** 旧版最多 20 条（6000–6019），扫这一段兜住升级残留。 */
    private static final int LEGACY_SCAN = 20;

    static JSONObject schedule(Context ctx, String json) {
        cancelAll(ctx);
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        JSONArray items = null;
        try {
            items = new JSONObject(json == null ? "{}" : json).optJSONArray("items");
        } catch (Exception ignored) {}
        JSONArray keep = new JSONArray();
        if (items == null || items.length() == 0) {
            sp.edit().putString("list", "[]").apply();
            return status(0);
        }
        Notif.ensureExam(ctx);
        boolean exact = Reminders.canExact(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
        /* 显式绑当前时区，避免设备切换时区后按旧时区解析。 */
        f.setTimeZone(TimeZone.getDefault());
        f.setLenient(false);
        long now = System.currentTimeMillis();
        int n = 0;
        for (int i = 0; i < items.length() && n < MAX; i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            String date = it.optString("date", "");
            String start = it.optString("start", "");
            int lead = it.optInt("lead", 0);
            if (date.length() == 0 || start.length() == 0 || lead <= 0) continue;
            long at;
            try {
                at = f.parse(date + " " + start).getTime() - lead * 60000L;
            } catch (Exception ex) {
                WidgetTrace.add(ctx, "exam.reminders", "bad time " + date + " " + start);
                continue;
            }
            if (at <= now + MIN_LEAD) continue;

            String name = it.optString("name", "考试");
            String room = it.optString("room", "");
            String text = start + (room.length() > 0 ? " · " + room : "") + " · " + leadText(lead) + "后开考";
            String title = "考试提醒：" + name;
            int code = BASE + n;
            if (!set(am, ctx, code, at, title, text, exact)) continue;
            n++;
            try {
                keep.put(new JSONObject().put("code", code).put("at", at)
                    .put("title", title).put("text", text));
            } catch (Exception ignored) {}
        }
        sp.edit().putString("list", keep.toString()).apply();
        WidgetTrace.add(ctx, "exam.reminders", "scheduled=" + n + " exact=" + exact);
        return status(n);
    }

    private static JSONObject status(int count) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            o.put("count", count);
        } catch (Exception ignored) {}
        return o;
    }

    private static String leadText(int lead) {
        if (lead % 60 == 0) return (lead / 60) + " 小时";
        return lead + " 分钟";
    }

    private static boolean set(AlarmManager am, Context ctx, int code, long at,
                               String title, String text, boolean exact) {
        Intent in = new Intent(ctx, ReminderReceiver.class);
        in.putExtra("kind", "exam").putExtra("title", title).putExtra("text", text).putExtra("code", code);
        int pf = PendingIntent.FLAG_UPDATE_CURRENT
            | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi;
        try {
            pi = PendingIntent.getBroadcast(ctx, code, in, pf);
        } catch (Exception e) {
            WidgetTrace.add(ctx, "exam.reminders", "pi FAIL code=" + code);
            return false;
        }
        try {
            if (exact) {
                if (Build.VERSION.SDK_INT >= 23) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
                }
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, at, pi);
            }
            return true;
        } catch (SecurityException e) {
            try {
                if (Build.VERSION.SDK_INT >= 23) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, at, pi);
                }
                WidgetTrace.add(ctx, "exam.reminders", "exactDenied code=" + code);
                return true;
            } catch (Exception ignored) {
                return false;
            }
        } catch (Exception e) {
            WidgetTrace.add(ctx, "exam.reminders", "set FAIL code=" + code + " " + e);
            return false;
        }
    }

    static void cancelAll(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        try {
            JSONArray list = new JSONArray(sp.getString("list", "[]"));
            for (int i = 0; i < list.length(); i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null) continue;
                cancelCode(ctx, am, it.optInt("code", -1));
            }
        } catch (Exception ignored) {}
        for (int code = BASE; code < BASE + LEGACY_SCAN; code++) cancelCode(ctx, am, code);
    }

    private static void cancelCode(Context ctx, AlarmManager am, int code) {
        if (code < 0) return;
        Intent in = new Intent(ctx, ReminderReceiver.class);
        int pf = PendingIntent.FLAG_NO_CREATE
            | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        try {
            PendingIntent pi = PendingIntent.getBroadcast(ctx, code, in, pf);
            if (pi == null) return;
            am.cancel(pi);
            pi.cancel();
        } catch (Exception ignored) {}
    }

    /** 开机或 App 重装后把还没到点的提醒重新挂上（按新序号重新落库）。 */
    static void rescheduleStored(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        boolean exact = Reminders.canExact(ctx);
        long now = System.currentTimeMillis();
        JSONArray keep = new JSONArray();
        int n = 0;
        try {
            JSONArray list = new JSONArray(sp.getString("list", "[]"));
            for (int i = 0; i < list.length() && n < MAX; i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null) continue;
                long at = it.optLong("at", 0);
                if (at <= now + MIN_LEAD) continue;
                int code = BASE + n;
                String title = it.optString("title", "考试提醒");
                String text = it.optString("text", "");
                if (!set(am, ctx, code, at, title, text, exact)) continue;
                n++;
                try {
                    keep.put(new JSONObject().put("code", code).put("at", at)
                        .put("title", title).put("text", text));
                } catch (Exception ignored) {}
            }
            sp.edit().putString("list", keep.toString()).apply();
            WidgetTrace.add(ctx, "exam.reschedule", "count=" + n + " exact=" + exact);
        } catch (Exception e) {
            WidgetTrace.add(ctx, "exam.reschedule", "FAIL " + e);
        }
    }

    static void clearAll(Context ctx) {
        cancelAll(ctx);
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().clear().apply();
    }
}

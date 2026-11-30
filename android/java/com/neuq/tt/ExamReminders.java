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

/**
 * 考试提醒：按「开考时间 − 提前分钟数」挂精确闹钟，通知走独立渠道，
 * 用户可以单独关掉考试提醒而不影响上课提醒。
 */
public class ExamReminders {
    static final String P = "neuq_exam_reminders";
    private static final int BASE = 6000;
    private static final int MAX = 20;

    static void schedule(Context ctx, String json) {
        cancelAll(ctx);
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        JSONArray items = null;
        try {
            items = new JSONObject(json == null ? "{}" : json).optJSONArray("items");
        } catch (Exception ignored) {}
        JSONArray keep = new JSONArray();
        if (items == null || items.length() == 0) {
            sp.edit().putString("list", "[]").apply();
            return;
        }
        Notif.ensureExam(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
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
            try { at = f.parse(date + " " + start).getTime() - lead * 60000L; }
            catch (Exception ex) { continue; }
            if (at < now + 10000L) continue;

            String name = it.optString("name", "考试");
            String room = it.optString("room", "");
            String text = start + (room.length() > 0 ? " · " + room : "") + " · " + leadText(lead) + "后开考";
            String title = "考试提醒：" + name;
            int code = BASE + n++;
            set(am, ctx, code, at, title, text);
            try {
                keep.put(new JSONObject().put("code", code).put("at", at)
                    .put("title", title).put("text", text));
            } catch (Exception ignored) {}
        }
        sp.edit().putString("list", keep.toString()).apply();
        WidgetTrace.add(ctx, "exam.reminders", "scheduled=" + n);
    }

    private static String leadText(int lead) {
        if (lead % 60 == 0) return (lead / 60) + " 小时";
        return lead + " 分钟";
    }

    private static void set(AlarmManager am, Context ctx, int code, long at, String title, String text) {
        Intent in = new Intent(ctx, ReminderReceiver.class);
        in.putExtra("kind", "exam").putExtra("title", title).putExtra("text", text).putExtra("code", code);
        int pf = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, code, in, pf);
        try {
            if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            try {
                if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                else am.set(AlarmManager.RTC_WAKEUP, at, pi);
            } catch (Exception ignored) {}
        } catch (Exception e) {
            try { am.set(AlarmManager.RTC_WAKEUP, at, pi); } catch (Exception ignored) {}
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
        for (int code = BASE; code < BASE + MAX; code++) cancelCode(ctx, am, code);
    }

    private static void cancelCode(Context ctx, AlarmManager am, int code) {
        if (code < 0) return;
        Intent in = new Intent(ctx, ReminderReceiver.class);
        int pf = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, code, in, pf);
        am.cancel(pi);
        pi.cancel();
    }

    /** 开机或 App 重装后把还没到点的提醒重新挂上。 */
    static void rescheduleStored(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        long now = System.currentTimeMillis();
        try {
            JSONArray list = new JSONArray(sp.getString("list", "[]"));
            for (int i = 0; i < list.length(); i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null) continue;
                long at = it.optLong("at", 0);
                if (at < now + 10000L) continue;
                set(am, ctx, it.optInt("code", BASE + i), at,
                    it.optString("title", "考试提醒"), it.optString("text", ""));
            }
        } catch (Exception ignored) {}
    }

    static void clearAll(Context ctx) {
        cancelAll(ctx);
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().clear().apply();
    }
}

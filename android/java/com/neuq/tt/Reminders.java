package com.neuq.tt;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;

public class Reminders {
    static final String P = "neuq_reminders";

    static void schedule(Context ctx, JSONObject o) {
        cancelAll(ctx);
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        boolean on = o.optBoolean("on", false);
        JSONArray items = o.optJSONArray("items");
        JSONArray keep = new JSONArray();
        if (!on || items == null) {
            sp.edit().putBoolean("on", false).putString("list", "[]").apply();
            return;
        }
        Notif.ensure(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        long now = System.currentTimeMillis();
        for (int i = 0; i < items.length() && i < 60; i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            long at = it.optLong("at", 0);
            if (at < now + 10000L) continue;
            String title = it.optString("title", "上课提醒");
            String text = it.optString("text", "");
            int code = 5000 + i;
            set(am, ctx, code, at, title, text);
            try {
                keep.put(new JSONObject().put("code", code).put("at", at)
                    .put("title", title).put("text", text));
            } catch (Exception ignored) {}
        }
        sp.edit().putBoolean("on", true).putString("list", keep.toString()).apply();
    }

    private static void set(AlarmManager am, Context ctx, int code, long at, String title, String text) {
        Intent in = new Intent(ctx, ReminderReceiver.class);
        in.putExtra("title", title).putExtra("text", text).putExtra("code", code);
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
                int code = it.optInt("code", -1);
                if (code < 0) continue;
                cancelCode(ctx, am, code);
            }
        } catch (Exception ignored) {}
        /* 也取消固定范围内的遗留 PendingIntent，防止旧版本列表损坏后残留。 */
        for (int code = 5000; code < 5060; code++) cancelCode(ctx, am, code);
    }

    private static void cancelCode(Context ctx, AlarmManager am, int code) {
        Intent in = new Intent(ctx, ReminderReceiver.class);
        int pf = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, code, in, pf);
        am.cancel(pi);
        pi.cancel();
    }

    /** 清除全部本地数据时使用：取消 AlarmManager + 删除提醒配置。 */
    static void clearAll(Context ctx) {
        cancelAll(ctx);
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().clear().apply();
    }

    /** 开机后把上次 App 存下来的提醒重新挂上（只挂还没到点的） */
    static void rescheduleStored(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        if (!sp.getBoolean("on", false)) return;
        long now = System.currentTimeMillis();
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        try {
            JSONArray list = new JSONArray(sp.getString("list", "[]"));
            for (int i = 0; i < list.length(); i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null) continue;
                long at = it.optLong("at", 0);
                if (at < now + 10000L) continue;
                set(am, ctx, it.optInt("code", 5000 + i), at,
                    it.optString("title", "上课提醒"), it.optString("text", ""));
            }
        } catch (Exception ignored) {}
    }
}

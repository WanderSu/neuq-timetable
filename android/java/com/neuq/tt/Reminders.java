package com.neuq.tt;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 上课提醒。
 *
 * <p>前端把「课程开始时间 − 提前分钟」算成绝对时间传进来，这里只负责挂闹钟。
 * 一节课一条 AlarmManager 精确闹钟，code 固定为 5000 + 序号，最多 {@link #MAX} 条。
 *
 * <p>相对旧实现的关键改动：
 * <ul>
 *   <li>上限 60 → 240：14 天 × 每周 30 节课就顶到 60，尾部课程会被静默丢掉。</li>
 *   <li>挂之前先判断能否精确；不能精确就明确退到 setAndAllowWhileIdle，并把状态回传前端，
 *       不再用 catch 吞掉 SecurityException。</li>
 *   <li>取消用 FLAG_NO_CREATE，取不到就不动，避免旧实现每次「先新建再取消」的空转。</li>
 *   <li>排程结果（条数、下一条时间、精确/通知是否就绪）写回 SharedPreferences，
 *       前端设置页可显示，出问题时不用猜。</li>
 * </ul>
 */
public class Reminders {
    static final String P = "neuq_reminders";
    private static final int BASE = 5000;
    private static final int MAX = 240;
    /**
     * 只跳过「已经过点」的条目。旧版这里留 30 秒缓冲，结果是在课前 30 秒内打开 App
     * 会把即将触发的那条提醒整个撤掉、还不重挂——这正是「课前几分钟收不到」的主因。
     * 保留 1 秒是防止把 at 恰等于 now 的条目挂成立即触发。
     */
    private static final long MIN_LEAD = 1000L;
    /** 旧版最多只挂过 60 条（5000–5059），扫这一段兜住升级残留即可，不必每次扫满 240。 */
    private static final int LEGACY_SCAN = 60;

    /** @return 排程结果 {ok,count,nextAt,exact,notif,clock,clocked} */
    static JSONObject schedule(Context ctx, JSONObject o) {
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        boolean exact = canExact(ctx);
        boolean notif = Notif.ready(ctx);
        cancelAll(ctx);

        /* 系统闹钟式提醒：由前端开关控制，能绕过 Doze 节流 */
        boolean clock = o != null && o.optBoolean("alarmClock", false);
        sp.edit().putBoolean("clock", clock).apply();
        boolean on = o != null && o.optBoolean("on", false);
        JSONArray items = o == null ? null : o.optJSONArray("items");
        JSONArray keep = new JSONArray();
        int n = 0, clocked = 0;
        long nextAt = 0;

        if (!on || items == null) {
            sp.edit().putBoolean("on", false).putString("list", "[]").apply();
            saveStatus(sp, 0, 0, exact, notif, 0);
            return status(0, 0, exact, notif, clock, 0);
        }

        Notif.ensure(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        long now = System.currentTimeMillis();
        for (int i = 0; i < items.length() && n < MAX; i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            long at = it.optLong("at", 0);
            if (at <= now + MIN_LEAD) continue;
            String title = it.optString("title", "上课提醒");
            String text = it.optString("text", "");
            int code = BASE + n;
            int mode = set(am, ctx, code, at, title, text, exact, clock);
            if (mode == 0) continue;
            if (mode == 2) clocked++;
            n++;
            if (nextAt == 0 || at < nextAt) nextAt = at;
            try {
                keep.put(new JSONObject().put("code", code).put("at", at)
                    .put("title", title).put("text", text));
            } catch (Exception ignored) {}
        }

        sp.edit().putBoolean("on", true).putString("list", keep.toString()).apply();
        saveStatus(sp, n, nextAt, exact, notif, clocked);
        WidgetTrace.add(ctx, "reminders.schedule",
            "count=" + n + " clocked=" + clocked + " of " + items.length()
                + " exact=" + exact + " notif=" + notif);
        return status(n, nextAt, exact, notif, clock, clocked);
    }

    private static JSONObject status(int count, long nextAt, boolean exact, boolean notif,
                                     boolean clock, int clocked) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            o.put("count", count);
            o.put("nextAt", nextAt);
            o.put("exact", exact);
            o.put("notif", notif);
            o.put("clock", clock);
            o.put("clocked", clocked);
        } catch (Exception ignored) {}
        return o;
    }

    private static void saveStatus(SharedPreferences sp, int count, long nextAt,
                                   boolean exact, boolean notif, int clocked) {
        sp.edit().putInt("count", count).putLong("nextAt", nextAt)
            .putBoolean("exact", exact).putBoolean("notif", notif)
            .putInt("clocked", clocked).apply();
    }

    /** 前端设置页 / 诊断用：上一次排程的结果。 */
    static String statusJson(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        JSONObject o = new JSONObject();
        try {
            o.put("on", sp.getBoolean("on", false));
            o.put("count", sp.getInt("count", 0));
            o.put("nextAt", sp.getLong("nextAt", 0));
            o.put("exact", sp.getBoolean("exact", canExact(ctx)));
            o.put("notif", sp.getBoolean("notif", Notif.ready(ctx)));
            o.put("clock", sp.getBoolean("clock", false));
            o.put("clocked", sp.getInt("clocked", 0));
        } catch (Exception ignored) {}
        return o.toString();
    }

    /** Android 12+ 精确闹钟是否可用；低于 12 直接视为可用。 */
    static boolean canExact(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) return true;
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            return am != null && am.canScheduleExactAlarms();
        } catch (Exception e) {
            return false;
        }
    }

    /** 0=失败，1=普通精确/不精确闹钟，2=系统闹钟方式（setAlarmClock，状态栏有闹钟图标）。 */
    private static int set(AlarmManager am, Context ctx, int code, long at,
                           String title, String text, boolean exact, boolean clock) {
        Intent in = new Intent(ctx, ReminderReceiver.class);
        in.putExtra("kind", "class")
          .putExtra("title", title)
          .putExtra("text", text)
          .putExtra("code", code);
        int pf = PendingIntent.FLAG_UPDATE_CURRENT
            | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi;
        try {
            pi = PendingIntent.getBroadcast(ctx, code, in, pf);
        } catch (Exception e) {
            WidgetTrace.add(ctx, "reminders.pi", "FAIL code=" + code + " " + e);
            return 0;
        }
        try {
            if (clock && exact) {
                /* setAlarmClock 是系统认可的「闹钟」，不受 Doze 节流，代价是状态栏出现闹钟图标 */
                Intent show = new Intent(ctx, MainActivity.class);
                show.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                PendingIntent showPi;
                try {
                    showPi = PendingIntent.getActivity(ctx, code + 500, show, pf);
                } catch (Exception e) {
                    showPi = pi;
                }
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, showPi), pi);
                return 2;
            }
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
            return 1;
        } catch (SecurityException e) {
            /* 精确闹钟被系统拒绝：明确退到不精确，至少还能响，并留痕。 */
            try {
                if (Build.VERSION.SDK_INT >= 23) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, at, pi);
                }
                WidgetTrace.add(ctx, "reminders.exactDenied", "code=" + code);
                return 1;
            } catch (Exception ignored) {
                return 0;
            }
        } catch (Exception e) {
            WidgetTrace.add(ctx, "reminders.set", "FAIL code=" + code + " " + e);
            return 0;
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
                if (code >= 0) cancelCode(ctx, am, code);
            }
        } catch (Exception ignored) {}
        /* 旧版范围兜底，防止升级后旧列表损坏、残留闹钟到点补发。 */
        for (int code = BASE; code < BASE + LEGACY_SCAN; code++) cancelCode(ctx, am, code);
    }

    private static void cancelCode(Context ctx, AlarmManager am, int code) {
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

    /** 清除全部本地数据时使用：取消 AlarmManager + 删除提醒配置。 */
    static void clearAll(Context ctx) {
        cancelAll(ctx);
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().clear().apply();
    }

    /** 开机 / 覆盖安装 / 改时间 / 改时区后，把还没到点的提醒重新挂上。 */
    static void rescheduleStored(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        if (!sp.getBoolean("on", false)) return;
        boolean exact = canExact(ctx);
        boolean notif = Notif.ready(ctx);
        boolean clock = sp.getBoolean("clock", false);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        long now = System.currentTimeMillis();
        JSONArray keep = new JSONArray();
        int n = 0, clocked = 0;
        long nextAt = 0;
        try {
            /* 先把旧的（含已过期未触发的）全撤掉，避免重编号后残留项立即补发。 */
            cancelAll(ctx);
            JSONArray list = new JSONArray(sp.getString("list", "[]"));
            for (int i = 0; i < list.length() && n < MAX; i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null) continue;
                long at = it.optLong("at", 0);
                if (at <= now + MIN_LEAD) continue;
                String title = it.optString("title", "上课提醒");
                String text = it.optString("text", "");
                int code = BASE + n;
                int mode = set(am, ctx, code, at, title, text, exact, clock);
                if (mode == 0) continue;
                if (mode == 2) clocked++;
                n++;
                if (nextAt == 0 || at < nextAt) nextAt = at;
                try {
                    keep.put(new JSONObject().put("code", code).put("at", at)
                        .put("title", title).put("text", text));
                } catch (Exception ignored) {}
            }
            sp.edit().putString("list", keep.toString()).apply();
            saveStatus(sp, n, nextAt, exact, notif, clocked);
            WidgetTrace.add(ctx, "reminders.reschedule",
                "count=" + n + " clocked=" + clocked + " exact=" + exact);
        } catch (Exception e) {
            WidgetTrace.add(ctx, "reminders.reschedule", "FAIL " + e);
        }
    }
}

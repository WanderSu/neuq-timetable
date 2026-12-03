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
 * <p>「精确闹钟 + 自启动白名单」仍然可能晚到一两分钟，根因不在本应用，而在系统侧：
 * Doze 与国产 ROM 的后台冻结会在闹钟到点时把唤醒压后，进程被冻结时更是要等下次
 * 解冻才执行。能做的不是继续调大提前量，而是给同一时刻加冗余与预热：
 * <ul>
 *   <li>主闹钟（{@link #BASE}）：{@code setAlarmClock}，系统认可的闹钟，优先级最高。</li>
 *   <li>备份闹钟（{@link #ALT}）：同一时刻再挂一条 {@code setExactAndAllowWhileIdle}。
 *       两路走不同的内核队列，其中一路被压后时另一路仍可能准时；先到的那一路发通知，
 *       后到的那一路由 {@link ReminderReceiver} 去重丢弃。</li>
 *   <li>预热闹钟（{@link #WARM}）：课前 90 秒先醒一次，只为把进程从冻结态里拉起来并
 *       重挂主闹钟，不发通知。实测这一步能明显改善「后台很久没打开 App 时到点不响」。</li>
 * </ul>
 *
 * <p>另一个此前被忽略的坑：用户在课前 1～2 分钟切到 App，前端会重排全部提醒，而
 * {@link #schedule} 只跳过「已经过点」的条目——于是那条刚该响的提醒被撤掉且不再挂，
 * 表现为「打开 App 之后就没收到」。现在落在 {@link #LATE_GRACE} 内的条目直接补发。
 */
public class Reminders {
    static final String P = "neuq_reminders";
    /** 主闹钟：setAlarmClock（或精确闹钟降级）。 */
    private static final int BASE = 5000;
    /** 备份闹钟：同一时刻的另一条 API，仅真闹钟模式启用。 */
    private static final int ALT = 7000;
    /** 预热闹钟：课前 90 秒，只唤醒不发通知。 */
    private static final int WARM = 9000;
    private static final int MAX = 240;
    /** 只跳过「已经过点」的条目，避免把 at 恰等于 now 的条目挂成立即触发。 */
    private static final long MIN_LEAD = 1000L;
    /** 预热闹钟提前量：给 ROM 留出解冻与重挂的时间，又不至于早到影响判断。 */
    private static final long WARM_LEAD = 90000L;
    /** 刚过点 3 分钟内重排时不再静默丢弃，直接补发。 */
    private static final long LATE_GRACE = 180000L;
    /**
     * 备份与预热只给「26 小时内」的条目挂。AlarmManager 对每个 UID 的并发闹钟有约
     * 500 条上限，240 条主闹钟再×3 会顶到上限、后段直接抛 SecurityException；
     * 远期条目只有主闹钟，等预热闹钟把自己唤醒的那天再补挂即可。
     */
    private static final long NEAR_WINDOW = 26L * 3600L * 1000L;
    /** 旧版最多只挂过 60 条（5000–5059），扫这一段兜住升级残留即可。 */
    private static final int LEGACY_SCAN = 60;
    private static final String ACT = "com.neuq.tt.REMIND";

    /** @return 排程结果 {ok,count,nextAt,exact,notif,clock,clocked,late} */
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
        int n = 0, clocked = 0, late = 0;
        long nextAt = 0;

        if (!on || items == null) {
            sp.edit().putBoolean("on", false).putString("list", "[]").apply();
            saveStatus(sp, 0, 0, exact, notif, 0);
            return status(0, 0, exact, notif, clock, 0, 0);
        }

        Notif.ensure(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        long now = System.currentTimeMillis();
        for (int i = 0; i < items.length() && n < MAX; i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            long at = it.optLong("at", 0);
            String title = it.optString("title", "上课提醒");
            String text = it.optString("text", "");
            if (at <= now + MIN_LEAD) {
                /* 刚过点却在重排：这条本来该已经响，撤掉就彻底没了，直接补发。 */
                if (at >= now - LATE_GRACE && notif) {
                    /* 用独立的通知 id，避免和紧接着排上的同名条目撞号互相覆盖。 */
                    Notif.show(ctx, title, text + " · 补发", 6000 + late);
                    late++;
                }
                continue;
            }
            int code = BASE + n;
            int mode = arm(ctx, am, code, at, title, text, exact, clock);
            if (mode == 0) continue;
            if (mode == 2) clocked++;
            boolean near = at - now <= NEAR_WINDOW;
            /* 只有真闹钟模式才值得加备份：普通精确闹钟再加一条同样的闹钟没有收益。 */
            boolean hasAlt = near && mode == 2 && armAlt(ctx, am, ALT + n, at, title, text);
            boolean hasWarm = near && armWarm(ctx, am, WARM + n, at - WARM_LEAD, title, text);
            n++;
            if (nextAt == 0 || at < nextAt) nextAt = at;
            try {
                keep.put(new JSONObject().put("code", code).put("at", at)
                    .put("title", title).put("text", text)
                    .put("alt", hasAlt ? (ALT + n - 1) : -1)
                    .put("warm", hasWarm ? (WARM + n - 1) : -1));
            } catch (Exception ignored) {}
        }

        sp.edit().putBoolean("on", true).putString("list", keep.toString()).apply();
        saveStatus(sp, n, nextAt, exact, notif, clocked);
        WidgetTrace.add(ctx, "reminders.schedule",
            "count=" + n + " clocked=" + clocked + " late=" + late + " of " + items.length()
                + " exact=" + exact + " notif=" + notif);
        return status(n, nextAt, exact, notif, clock, clocked, late);
    }

    private static JSONObject status(int count, long nextAt, boolean exact, boolean notif,
                                     boolean clock, int clocked, int late) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            o.put("count", count);
            o.put("nextAt", nextAt);
            o.put("exact", exact);
            o.put("notif", notif);
            o.put("clock", clock);
            o.put("clocked", clocked);
            o.put("late", late);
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

    /** 主闹钟。0=失败，1=普通精确/不精确闹钟，2=系统闹钟方式（setAlarmClock，状态栏有闹钟图标）。 */
    private static int arm(Context ctx, AlarmManager am, int code, long at,
                           String title, String text, boolean exact, boolean clock) {
        PendingIntent pi = pi(ctx, code, "class", at, title, text);
        if (pi == null) return 0;
        try {
            if (clock && exact) {
                /* setAlarmClock 是系统认可的「闹钟」，不受 Doze 节流，代价是状态栏出现闹钟图标 */
                Intent show = new Intent(ctx, MainActivity.class);
                show.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                PendingIntent showPi = PendingIntent.getActivity(ctx, code + 500, show, pf());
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

    /** 备份闹钟：与主闹钟同一时刻，另一条 API。主闹钟被 ROM 压后时它仍可能准时。 */
    private static boolean armAlt(Context ctx, AlarmManager am, int code, long at,
                                  String title, String text) {
        if (code < 0) return false;
        /* 备份闹钟只为绕 Doze 节流，API 23 以下没有这个方法，也就不需要备份。 */
        if (Build.VERSION.SDK_INT < 23) return false;
        PendingIntent pi = pi(ctx, code, "class", at, title, text);
        if (pi == null) return false;
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            return true;
        } catch (Exception e) {
            WidgetTrace.add(ctx, "reminders.alt", "FAIL code=" + code + " " + e);
            return false;
        }
    }

    /**
     * 预热闹钟：课前 90 秒醒一次，只为把进程从冻结态拉起并重挂主闹钟，不发通知。
     * 单独用 setExactAndAllowWhileIdle，不加闹钟图标。
     */
    private static boolean armWarm(Context ctx, AlarmManager am, int code, long at,
                                   String title, String text) {
        if (code < 0 || at <= System.currentTimeMillis() + 500) return false;
        PendingIntent pi = pi(ctx, code, "warm", at, title, text);
        if (pi == null) return false;
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, at, pi);
            }
            return true;
        } catch (Exception e) {
            WidgetTrace.add(ctx, "reminders.warmSet", "FAIL code=" + code + " " + e);
            return false;
        }
    }

    private static int pf() {
        return PendingIntent.FLAG_UPDATE_CURRENT
            | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
    }

    private static PendingIntent pi(Context ctx, int code, String kind, long at,
                                    String title, String text) {
        Intent in = new Intent(ctx, ReminderReceiver.class);
        in.setAction(ACT)
          .putExtra("kind", kind)
          .putExtra("title", title)
          .putExtra("text", text)
          .putExtra("code", code)
          .putExtra("at", at);
        try {
            return PendingIntent.getBroadcast(ctx, code, in, pf());
        } catch (Exception e) {
            WidgetTrace.add(ctx, "reminders.pi", "FAIL code=" + code + " " + e);
            return null;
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
                cancelCode(ctx, am, it.optInt("alt", -1));
                cancelCode(ctx, am, it.optInt("warm", -1));
            }
        } catch (Exception ignored) {}
        /* 旧版范围兜底，防止升级后旧列表损坏、残留闹钟到点补发。 */
        for (int code = BASE; code < BASE + LEGACY_SCAN; code++) cancelLegacy(ctx, am, code);
    }

    private static void cancelCode(Context ctx, AlarmManager am, int code) {
        if (code < 0) return;
        Intent in = new Intent(ctx, ReminderReceiver.class);
        in.setAction(ACT);
        try {
            PendingIntent pi = PendingIntent.getBroadcast(ctx, code, in,
                PendingIntent.FLAG_NO_CREATE
                    | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            if (pi == null) return;
            am.cancel(pi);
            pi.cancel();
        } catch (Exception ignored) {}
    }

    /** 旧版闹钟的 Intent 没有 action，取消时不能带上 action，否则匹配不到。 */
    private static void cancelLegacy(Context ctx, AlarmManager am, int code) {
        Intent in = new Intent(ctx, ReminderReceiver.class);
        try {
            PendingIntent pi = PendingIntent.getBroadcast(ctx, code, in,
                PendingIntent.FLAG_NO_CREATE
                    | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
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
            JSONArray list = new JSONArray(sp.getString("list", "[]"));
            cancelAll(ctx);
            for (int i = 0; i < list.length() && n < MAX; i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null) continue;
                long at = it.optLong("at", 0);
                if (at <= now + MIN_LEAD) continue;
                String title = it.optString("title", "上课提醒");
                String text = it.optString("text", "");
                int code = BASE + n;
                int mode = arm(ctx, am, code, at, title, text, exact, clock);
                if (mode == 0) continue;
                if (mode == 2) clocked++;
                boolean near = at - now <= NEAR_WINDOW;
                boolean hasAlt = near && mode == 2 && armAlt(ctx, am, ALT + n, at, title, text);
                boolean hasWarm = near && armWarm(ctx, am, WARM + n, at - WARM_LEAD, title, text);
                n++;
                if (nextAt == 0 || at < nextAt) nextAt = at;
                try {
                    keep.put(new JSONObject().put("code", code).put("at", at)
                        .put("title", title).put("text", text)
                        .put("alt", hasAlt ? (ALT + n - 1) : -1)
                        .put("warm", hasWarm ? (WARM + n - 1) : -1));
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

    /**
     * 预热闹钟触发时调用：只把还没到点的主/备闹钟按原 code 重挂一遍，
     * 不 cancelAll（否则可能把 90 秒后那条主闹钟一起撤掉）。
     */
    static void warm(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        if (!sp.getBoolean("on", false)) return;
        boolean exact = canExact(ctx);
        boolean clock = sp.getBoolean("clock", false);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        long now = System.currentTimeMillis();
        try {
            JSONArray list = new JSONArray(sp.getString("list", "[]"));
            int n = 0;
            for (int i = 0; i < list.length(); i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null) continue;
                long at = it.optLong("at", 0);
                if (at <= now + MIN_LEAD) continue;
                String title = it.optString("title", "上课提醒");
                String text = it.optString("text", "");
                int code = it.optInt("code", -1);
                if (code < 0) continue;
                int mode = arm(ctx, am, code, at, title, text, exact, clock);
                if (mode == 2) armAlt(ctx, am, it.optInt("alt", -1), at, title, text);
                /* 顺手把下一轮预热补上：预热闹钟每响一次，就为未来 26 小时内的课重挂一次，
                   这样即使几天没打开 App，预热链也不会断。 */
                int warmCode = it.optInt("warm", -1);
                if (warmCode >= 0 && at - now <= NEAR_WINDOW) {
                    armWarm(ctx, am, warmCode, at - WARM_LEAD, title, text);
                }
                if (mode != 0) n++;
            }
            WidgetTrace.add(ctx, "reminders.warm", "rearmed=" + n + " exact=" + exact);
        } catch (Exception e) {
            WidgetTrace.add(ctx, "reminders.warm", "FAIL " + e);
        }
    }
}

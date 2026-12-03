package com.neuq.tt;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * 闹钟到点后的分发点。
 *
 * <p>三条闹钟会落在同一个接收器上，靠 extra 区分：
 * <ul>
 *   <li>{@code kind=warm}：课前 90 秒的预热闹钟，只重挂主闹钟，不发通知；</li>
 *   <li>{@code kind=class}：主闹钟与备份闹钟共用，同一时刻两条里先到的那条发通知，
 *       后到的由 {@link #dedupe} 丢掉，不会连响两次；</li>
 *   <li>{@code kind=exam}：考试提醒。</li>
 * </ul>
 */
public class ReminderReceiver extends BroadcastReceiver {

    /** 同一时刻的重复提醒在这段时间内视为「已经响过」。 */
    private static final long DEDUPE_WINDOW = 300000L;

    @Override public void onReceive(Context c, Intent in) {
        String kind = in == null ? null : in.getStringExtra("kind");
        if ("warm".equals(kind)) {
            WidgetTrace.add(c, "reminder.warm", "t=" + System.currentTimeMillis());
            try { Reminders.warm(c); } catch (Exception e) {
                WidgetTrace.add(c, "reminder.warm", "FAIL " + e);
            }
            return;
        }
        String title = in == null ? null : in.getStringExtra("title");
        String text = in == null ? null : in.getStringExtra("text");
        int id = in == null ? 6000 : in.getIntExtra("code", 6000);
        long at = in == null ? 0 : in.getLongExtra("at", 0);
        long now = System.currentTimeMillis();
        String t = title == null ? "上课提醒" : title;

        /* 迟到留痕：设置页可以直接显示「上次提醒晚了 83 秒」，不用再靠猜。 */
        if (at > 0 && now - at > 60000) {
            WidgetTrace.add(c, "reminder.late", "code=" + id + " delay=" + ((now - at) / 1000) + "s");
        }

        if ("exam".equals(kind)) {
            Notif.showExam(c, t, text == null ? "" : text, id);
            return;
        }
        if (dedupe(c, t, at, now)) {
            WidgetTrace.add(c, "reminder.skip", "dup code=" + id);
            return;
        }
        WidgetTrace.add(c, "reminder.fire", "code=" + id + " kind=" + kind
            + " at=" + at + " delay=" + (at > 0 ? (now - at) / 1000 : -1) + "s");
        Notif.show(c, t, text == null ? "" : text, id);
    }

    /** 同一门课同一时刻只会响一次：主闹钟和备份闹钟都到点时，只让先到的发通知。 */
    private static boolean dedupe(Context c, String title, long at, long now) {
        if (at <= 0) return false;
        SharedPreferences sp = c.getSharedPreferences(Reminders.P, Context.MODE_PRIVATE);
        String key = title + "|" + at;
        String last = sp.getString("lastKey", "");
        long lastTs = sp.getLong("lastTs", 0);
        if (key.equals(last) && now - lastTs < DEDUPE_WINDOW) return true;
        sp.edit().putString("lastKey", key).putLong("lastTs", now).apply();
        return false;
    }
}

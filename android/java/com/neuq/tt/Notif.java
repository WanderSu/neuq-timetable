package com.neuq.tt;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

public class Notif {
    static final String CH = "class_reminder";
    static final String CH_EXAM = "exam_reminder";

    static void ensure(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm.getNotificationChannel(CH) != null) return;
            NotificationChannel ch = new NotificationChannel(CH, "上课提醒", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("按课表在课前提醒，点开回到课表");
            ch.enableVibration(true);
            nm.createNotificationChannel(ch);
        }
    }

    static void show(Context c, String title, String text, int id) {
        ensure(c);
        showIn(c, CH, title, text, id);
    }

    /** 考试提醒单独一个渠道，用户可以只关掉它，不影响上课提醒。 */
    static void ensureExam(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm.getNotificationChannel(CH_EXAM) != null) return;
            NotificationChannel ch = new NotificationChannel(CH_EXAM, "考试提醒", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("考试开始前按设置的时间提醒");
            ch.enableVibration(true);
            nm.createNotificationChannel(ch);
        }
    }

    static void showExam(Context c, String title, String text, int id) {
        ensureExam(c);
        showIn(c, CH_EXAM, title, text, id);
    }

    /**
     * 通知是否可能真的出现：应用通知总开关 + Android 13 的运行时权限。
     * 渠道被单独关闭的情况由 Bridge#notifStatus 单独上报，这里不重复判断。
     */
    static boolean ready(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return false;
        if (Build.VERSION.SDK_INT >= 24 && !nm.areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                if (c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != PackageManager.PERMISSION_GRANTED) {
                    return false;
                }
            } catch (Exception ignored) {}
        }
        return true;
    }

    /** 指定渠道是否还开着（用户在系统设置里关掉渠道时这里为 false）。 */
    static boolean channelOn(Context c, String channel) {
        if (Build.VERSION.SDK_INT < 26) return true;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel ch = nm == null ? null : nm.getNotificationChannel(channel);
        return ch != null && ch.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    private static void showIn(Context c, String channel, String title, String text, int id) {
        if (!ready(c)) {
            /* Android 13 无权限时 notify 不抛异常，只会被系统丢弃，所以必须提前留痕。 */
            WidgetTrace.add(c, "notif.drop", "no permission: " + title);
            return;
        }
        Intent open = new Intent(c, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int pf = PendingIntent.FLAG_UPDATE_CURRENT
            | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(c, 1000 + id, open, pf);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(c, channel) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_stat_class)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(pi);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        try {
            nm.notify(id, b.build());
        } catch (Exception e) {
            WidgetTrace.add(c, "notif.drop", String.valueOf(e));
        }
    }
}

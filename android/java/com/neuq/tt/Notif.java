package com.neuq.tt;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/**
 * 提醒通知。
 *
 * <p>关键点：Android 8 起通知的声音、震动、能否横幅（悬浮）全部由「渠道」决定，而渠道一旦创建，
 * 应用就改不动它的重要级别与声音——系统只认用户后来的修改。所以旧版用 {@code class_reminder}
 * 建过一次无声音的渠道之后，后面再怎么改代码都是静默的。
 *
 * <p>本版把渠道 id 带上版本号（{@code _v2}），让系统重新建一条高优先级、带声音与震动的渠道，
 * 并显式删掉旧渠道，避免用户看到两条同名渠道。
 */
public class Notif {
    static final String CH = "class_reminder_v2";
    static final String CH_EXAM = "exam_reminder_v2";

    /** 旧渠道 id：升级时删除，避免设置页里出现两条同名渠道。 */
    private static final String[] LEGACY = {"class_reminder", "exam_reminder"};

    static void ensure(Context c) {
        ensureChannel(c, CH, "上课提醒", "按课表在课前提醒，点开回到课表");
    }

    private static void ensureChannel(Context c, String id, String name, String desc) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        for (String old : LEGACY) {
            try { nm.deleteNotificationChannel(old); } catch (Exception ignored) {}
        }

        NotificationChannel old = nm.getNotificationChannel(id);
        if (old != null) {
            /* 已存在时系统不再接受重要级别/声音的修改，只能改名字与描述。 */
            try {
                old.setName(name);
                old.setDescription(desc);
                nm.createNotificationChannel(old);
            } catch (Exception ignored) {}
            return;
        }

        NotificationChannel ch = new NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription(desc);
        /* 不显式给声音，渠道默认就是静音——这是「有权限但没声音」的主因。 */
        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        if (sound == null) sound = Settings.System.DEFAULT_NOTIFICATION_URI;
        if (sound != null) {
            ch.setSound(sound, new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build());
        }
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0, 300, 200, 300});
        ch.enableLights(true);
        ch.setLightColor(0xFF3D7EFF);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        ch.setShowBadge(true);
        try { nm.createNotificationChannel(ch); } catch (Exception ignored) {}
    }

    static void show(Context c, String title, String text, int id) {
        ensure(c);
        showIn(c, CH, title, text, id);
    }

    /** 考试提醒单独一个渠道，用户可以只关掉它，不影响上课提醒。 */
    static void ensureExam(Context c) {
        ensureChannel(c, CH_EXAM, "考试提醒", "考试开始前按设置的时间提醒");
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
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(pi);
        if (Build.VERSION.SDK_INT < 26) {
            /* Android 8 以下没有渠道，声音/震动要挂在通知自身，否则同样静默。 */
            b.setPriority(Notification.PRIORITY_HIGH);
            b.setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
            b.setVibrate(new long[]{0, 300, 200, 300});
        }
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        try {
            nm.notify(id, b.build());
        } catch (Exception e) {
            WidgetTrace.add(c, "notif.drop", String.valueOf(e));
        }
    }
}

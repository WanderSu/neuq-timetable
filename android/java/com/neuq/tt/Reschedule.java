package com.neuq.tt;

import android.content.Context;

/**
 * 重排入口。
 *
 * <p>开机、覆盖安装、改时间、改时区、跨天时都要做同一件事：把提醒重新挂上、把组件重新刷一遍。
 * 这段逻辑过去散在 {@link BootReceiver#onReceive} 的七八个 try-catch 里，既看不出「一共有几步」，
 * 也没法在单测里断言「这一步到底跑没跑」。
 *
 * <p>现在收成一处：步骤以 {@link Action} 表示，可被单测替换成计数器；
 * {@link #all(Context)} 按固定顺序执行，单步失败只记日志不影响后续步骤。
 * 行为与改造前一一对应（含 trace 名字），唯一的差别是：不在 {@link #TRIGGERS} 里的 action
 * 不再触发全量重排——原来只要收到广播就重排，等于任何误注册的 action 都能把闹钟整体撤掉重挂。
 */
final class Reschedule {

    /** 一个可执行的重排步骤；允许抛异常，由 {@link #all} 统一兜住。 */
    interface Action {
        void run(Context c) throws Exception;
    }

    /**
     * 会触发重排的广播。与 AndroidManifest 里 BootReceiver 的 intent-filter 保持一致，
     * 单测直接比对这份清单，避免以后加了 action 却忘了在这里登记。
     */
    static final String[] TRIGGERS = {
        "android.intent.action.BOOT_COMPLETED",
        "android.intent.action.MY_PACKAGE_REPLACED",
        "android.intent.action.TIME_SET",
        "android.intent.action.TIMEZONE_CHANGED",
        "android.intent.action.DATE_CHANGED",
        "android.intent.action.QUICKBOOT_POWERON",
        "com.htc.intent.action.QUICKBOOT_POWERON",
        "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
    };

    static boolean triggers(String action) {
        if (action == null) return false;
        for (String t : TRIGGERS) {
            if (t.equals(action)) return true;
        }
        return false;
    }

    /* 这几个字段非 final 是有意的：单测把它们换成计数器，就能断言顺序与次数。 */
    static Action lessons = c -> Reminders.rescheduleStored(c);
    static Action exams = c -> ExamReminders.rescheduleStored(c);
    static Action widgets = c -> {
        TodayWidget.refresh(c);
        WeekWidget.refresh(c);
        DaysWidget.refresh(c);
        ExamWidget.refresh(c);
    };
    static Action widgetSchedule = c -> TodayWidget.schedule(c);

    static void all(Context c) {
        run(c, "boot.reminders", lessons);
        run(c, "boot.exam", exams);
        run(c, "boot.widgets", widgets);
        run(c, "boot.widget", widgetSchedule);
    }

    private static void run(Context c, String tag, Action a) {
        try {
            a.run(c);
        } catch (Exception e) {
            WidgetTrace.add(c, tag, "FAIL " + e);
        }
    }

    /** 单测用：把四个步骤还原成生产实现，避免测试之间互相污染。 */
    static void restoreDefaults() {
        lessons = c -> Reminders.rescheduleStored(c);
        exams = c -> ExamReminders.rescheduleStored(c);
        widgets = c -> {
            TodayWidget.refresh(c);
            WeekWidget.refresh(c);
            DaysWidget.refresh(c);
            ExamWidget.refresh(c);
        };
        widgetSchedule = c -> TodayWidget.schedule(c);
    }

    private Reschedule() {}
}

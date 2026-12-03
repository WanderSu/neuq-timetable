package com.neuq.tt;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机 / 覆盖安装 / 系统时间改变 / 时区改变 / 精确闹钟授权变化时，重排还没到点的提醒。
 *
 * <p>旧版这里四个 try-catch 全部静默吞异常，出问题时没有任何证据；现在每一步都落一行日志。
 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent in) {
        String action = in == null || in.getAction() == null ? "(null)" : in.getAction();
        WidgetTrace.add(c, "boot", action);
        try {
            Reminders.rescheduleStored(c);
        } catch (Exception e) {
            WidgetTrace.add(c, "boot.reminders", "FAIL " + e);
        }
        try {
            ExamReminders.rescheduleStored(c);
        } catch (Exception e) {
            WidgetTrace.add(c, "boot.exam", "FAIL " + e);
        }
        try {
            TodayWidget.refresh(c);
        } catch (Exception e) {
            WidgetTrace.add(c, "boot.today", "FAIL " + e);
        }
        try {
            WeekWidget.refresh(c);
        } catch (Exception e) {
            WidgetTrace.add(c, "boot.week", "FAIL " + e);
        }
        try {
            DaysWidget.refresh(c);
        } catch (Exception e) {
            WidgetTrace.add(c, "boot.days", "FAIL " + e);
        }
        try {
            ExamWidget.refresh(c);
        } catch (Exception e) {
            WidgetTrace.add(c, "boot.examwidget", "FAIL " + e);
        }
        try {
            TodayWidget.schedule(c);
        } catch (Exception e) {
            WidgetTrace.add(c, "boot.widget", "FAIL " + e);
        }
    }
}

package com.neuq.tt;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent in) {
        try { Reminders.rescheduleStored(c); } catch (Exception ignored) {}
        try { ExamReminders.rescheduleStored(c); } catch (Exception ignored) {}
        try { TodayWidget.refresh(c); } catch (Exception ignored) {}
        try { WeekWidget.refresh(c); } catch (Exception ignored) {}
        try { TodayWidget.schedule(c); } catch (Exception ignored) {}
    }
}

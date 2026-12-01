package com.neuq.tt;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent in) {
        String title = in.getStringExtra("title");
        String text = in.getStringExtra("text");
        String kind = in.getStringExtra("kind");
        int id = in.getIntExtra("code", 6000);
        WidgetTrace.add(c, "reminder.fire", "code=" + id + " kind=" + kind + " t=" + System.currentTimeMillis());
        if ("exam".equals(kind)) {
            Notif.showExam(c, title == null ? "考试提醒" : title, text == null ? "" : text, id);
        } else {
            Notif.show(c, title == null ? "上课提醒" : title, text == null ? "" : text, id);
        }
    }
}

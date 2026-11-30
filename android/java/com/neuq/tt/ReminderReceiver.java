package com.neuq.tt;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent in) {
        String title = in.getStringExtra("title");
        String text = in.getStringExtra("text");
        int id = in.getIntExtra("code", 6000);
        Notif.show(c, title == null ? "上课提醒" : title, text == null ? "" : text, id);
    }
}

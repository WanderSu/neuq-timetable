package com.neuq.tt;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 小组件诊断日志：logcat + 本机环形文本，App 内可直接查看/导出。 */
class WidgetTrace {
    static final String SP = "neuq_widget_log";
    static final String KEY = "log";
    static final int MAX = 14000;

    static synchronized void add(Context c, String stage, String msg) {
        String line = new SimpleDateFormat("HH:mm:ss.SSS", Locale.CHINA).format(new Date())
            + "  " + stage + "  " + (msg == null ? "" : msg);
        Log.i("NEUQ_WIDGET", line);
        if (c == null) return;
        try {
            SharedPreferences sp = c.getSharedPreferences(SP, Context.MODE_PRIVATE);
            String old = sp.getString(KEY, "");
            String next = old + line + "\n";
            if (next.length() > MAX) next = next.substring(next.length() - MAX);
            sp.edit().putString(KEY, next).apply();
        } catch (Throwable ignored) {
        }
    }

    static synchronized String read(Context c) {
        if (c == null) return "";
        try {
            return c.getSharedPreferences(SP, Context.MODE_PRIVATE).getString(KEY, "");
        } catch (Throwable e) {
            return "";
        }
    }

    static synchronized void clear(Context c) {
        if (c == null) return;
        try {
            c.getSharedPreferences(SP, Context.MODE_PRIVATE).edit().remove(KEY).apply();
        } catch (Throwable ignored) {
        }
    }
}

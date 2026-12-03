package com.neuq.tt;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机 / 覆盖安装 / 系统时间改变 / 时区改变 / 跨天 / 精确闹钟授权变化时，重排还没到点的提醒。
 *
 * <p>这里只做两件事：记一行「收到了哪个广播」，然后交给 {@link Reschedule#all}。
 * 具体要重排哪几步、失败时怎么记，都在 Reschedule 里，便于单测覆盖。
 *
 * <p>不在 {@link Reschedule#TRIGGERS} 里的 action 直接忽略：旧版收到任何广播都会
 * 撤掉全部闹钟再重挂，等于给误注册的 action 留了一条把提醒整体打乱的路。
 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent in) {
        String action = in == null || in.getAction() == null ? "(null)" : in.getAction();
        WidgetTrace.add(c, "boot", action);
        if (!Reschedule.triggers(action)) {
            WidgetTrace.add(c, "boot.skip", "unregistered action");
            return;
        }
        Reschedule.all(c);
    }
}

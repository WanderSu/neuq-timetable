package com.neuq.tt;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.RemoteViews;

/**
 * 今明两天组件：左列今天、右列明天，各自是可上下滚动的课程列表。
 *
 * <p>两列都是集合型 RemoteViews（ListView），通过 DaysWidgetService 的 day extra 区分，
 * 这样课程多的时候不需要压缩字号也能看全。
 */
public class DaysWidget extends AppWidgetProvider {
    static final String P = WidgetData.P;

    static void update(Context c, int id) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        try {
            m.updateAppWidget(id, build(c));
            WidgetTrace.add(c, "days.update", "id=" + id);
        } catch (Throwable t) {
            WidgetTrace.add(c, "days.update", "id=" + id + " FAIL " + t);
        }
        notifyLists(c, id);
    }

    static void notifyLists(Context c, int id) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        try { m.notifyAppWidgetViewDataChanged(id, R.id.days_list_today); } catch (Throwable ignored) {}
        try { m.notifyAppWidgetViewDataChanged(id, R.id.days_list_tomorrow); } catch (Throwable ignored) {}
    }

    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, DaysWidget.class));
        for (int id : ids) update(c, id);
        WidgetTrace.add(c, "days.refresh", "ids=" + ids.length);
    }

    static boolean hasWidgets(Context c) {
        return AppWidgetManager.getInstance(c)
            .getAppWidgetIds(new ComponentName(c, DaysWidget.class)).length > 0;
    }

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        if (ids != null) for (int id : ids) update(c, id);
        TodayWidget.schedule(c);
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) {
        update(c, id);
    }

    @Override public void onReceive(Context c, Intent in) {
        String a = in == null ? "" : in.getAction();
        if (TodayWidget.TICK.equals(a)) {
            refresh(c);
            return;
        }
        super.onReceive(c, in);
    }

    static RemoteViews build(Context c) {
        WidgetData d = WidgetData.load(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_days);

        String sem = d.sem(), week = d.weekLabel();
        String left = sem.length() > 0 ? sem : "东秦课表";
        if (week.length() > 0 && !"东秦课表".equals(week)) left = left + " · " + week;
        v.setTextViewText(R.id.days_term, left);
        v.setTextViewText(R.id.days_date, WidgetData.shortNow());

        boolean synced = d.valid() && d.todayIndex() >= 0;
        boolean todayEmpty = WidgetData.itemsOn(c, 0).length() == 0;
        boolean tomorrowEmpty = WidgetData.itemsOn(c, 1).length() == 0;

        v.setTextViewText(R.id.days_empty_today,
            !synced ? "课表待同步\n打开 App 刷新" : (todayEmpty ? "没有课" : ""));
        v.setTextViewText(R.id.days_empty_tomorrow,
            !synced ? "课表待同步\n打开 App 刷新" : (tomorrowEmpty ? "没有课" : ""));

        Intent today = new Intent(c, DaysWidgetService.class).putExtra(DaysWidgetService.EXTRA_DAY, 0);
        Intent tomorrow = new Intent(c, DaysWidgetService.class).putExtra(DaysWidgetService.EXTRA_DAY, 1);
        v.setRemoteAdapter(R.id.days_list_today, today);
        v.setRemoteAdapter(R.id.days_list_tomorrow, tomorrow);
        v.setEmptyView(R.id.days_list_today, R.id.days_empty_today);
        v.setEmptyView(R.id.days_list_tomorrow, R.id.days_empty_tomorrow);

        PendingIntent open = TodayWidgetService.openApp(c);
        v.setPendingIntentTemplate(R.id.days_list_today, open);
        v.setPendingIntentTemplate(R.id.days_list_tomorrow, open);
        v.setOnClickPendingIntent(R.id.days_root, open);
        WidgetTrace.add(c, "days.build", "synced=" + synced + " today=" + todayEmpty + " tomorrow=" + tomorrowEmpty);
        return v;
    }
}

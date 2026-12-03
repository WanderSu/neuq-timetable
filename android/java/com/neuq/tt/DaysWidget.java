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
            m.updateAppWidget(id, build(c, id));
            WidgetTrace.add(c, "days.update", "id=" + id);
        } catch (Throwable t) {
            WidgetTrace.add(c, "days.update", "id=" + id + " FAIL " + t);
        }
        notifyLists(c, id);
    }

    static void notifyLists(Context c, int id) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        try { m.notifyAppWidgetViewDataChanged(id, R.id.days_list); } catch (Throwable ignored) {}
    }

    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, DaysWidget.class));
        for (int id : ids) update(c, id);
        WidgetTrace.add(c, "days.refresh", "ids=" + ids.length);
        /* 以前这里只刷新不重挂，用户只放今明组件时闹钟链会断。 */
        TodayWidget.schedule(c);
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

    /**
     * 2×2（窄）时用紧凑布局：边距、字号、行高各收一档，两行课仍能放下并可继续滚动。
     * 注意阈值只看宽度，4×2 常见尺寸高度只有 110dp，按高度判断会把标准布局误判成紧凑。
     */
    static RemoteViews build(Context c, int id) {
        Bundle o = AppWidgetManager.getInstance(c).getAppWidgetOptions(id);
        if (o == null) o = new Bundle();
        int w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
            o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250));
        int h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
            o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110));
        if (w <= 0) w = 250;
        if (h <= 0) h = 110;
        boolean compact = w < 200 || h < 100;

        WidgetData d = WidgetData.load(c);
        RemoteViews v = new RemoteViews(c.getPackageName(),
            compact ? R.layout.widget_days_compact : R.layout.widget_days);

        String sem = d.sem(), week = d.weekLabel();
        String left = sem.length() > 0 ? sem : "东秦课表";
        if (week.length() > 0 && !"东秦课表".equals(week)) left = left + " · " + week;
        v.setTextViewText(R.id.days_term, left);
        v.setTextViewText(R.id.days_date, WidgetData.shortNow());

        boolean synced = d.valid() && d.todayIndex() >= 0;
        v.setTextViewText(R.id.days_empty, synced ? "" : "课表待同步\n打开 App 刷新");
        v.setRemoteAdapter(R.id.days_list,
            new Intent(c, DaysWidgetService.class).putExtra("compact", compact));
        v.setEmptyView(R.id.days_list, R.id.days_empty);

        PendingIntent open = TodayWidgetService.openApp(c);
        /* 列表用可变模板（fill-in 才进得来），列表项自己的点击在 DaysWidgetService 里挂 fill-in */
        v.setPendingIntentTemplate(R.id.days_list, TodayWidgetService.openAppTemplate(c));
        v.setOnClickPendingIntent(R.id.days_root, open);
        /* 空态文字不在集合里，可以直接挂点击，否则「课表待同步」那块点上去没反应 */
        v.setOnClickPendingIntent(R.id.days_empty, open);
        WidgetTrace.add(c, "days.build", "synced=" + synced + " w=" + w + " h=" + h + " compact=" + compact);
        return v;
    }
}

package com.neuq.tt;

import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 今明两天组件的列表数据源。同一份快照、两份列表：day=0 为今天，day=1 为明天，
 * 通过 Intent extra 区分，各自独立滚动。
 */
public class DaysWidgetService extends RemoteViewsService {
    static final String EXTRA_DAY = "day";

    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) {
        int day = intent == null ? 0 : intent.getIntExtra(EXTRA_DAY, 0);
        return new Factory(getApplicationContext(), day);
    }

    static class Factory implements RemoteViewsFactory {
        private final Context c;
        private final int day;
        private JSONArray items = new JSONArray();

        Factory(Context c, int day) { this.c = c; this.day = day; }

        @Override public void onCreate() {}

        @Override public void onDataSetChanged() {
            items = WidgetData.itemsOn(c, day);
            WidgetTrace.add(c, "days.factory", "day=" + day + " rows=" + items.length());
        }

        @Override public void onDestroy() { items = new JSONArray(); }

        @Override public int getCount() { return items.length(); }

        @Override public RemoteViews getViewAt(int i) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) return null;
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_days_row);
            v.setTextViewText(R.id.drow_name, WidgetData.name(it));
            String place = WidgetData.shortPlace(it), time = WidgetData.timeRange(it);
            v.setTextViewText(R.id.drow_meta, place.length() > 0 ? time + " · " + place : time);
            v.setInt(R.id.drow_accent, "setBackgroundColor", WidgetData.accent(it));
            v.setOnClickPendingIntent(R.id.drow_wrap, TodayWidgetService.openApp(c));
            return v;
        }

        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean hasStableIds() { return false; }
    }
}

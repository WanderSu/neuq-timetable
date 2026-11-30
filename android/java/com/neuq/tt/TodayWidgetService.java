package com.neuq.tt;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 今日课表组件的列表数据源。
 *
 * <p>Android 桌面组件本身不支持滑动手势，行内滚动只能靠集合型组件（ListView +
 * RemoteViewsService）。课程多的时候用户可以上下滑动查看当天全部课程，而不是被
 * 布局高度截断。
 */
public class TodayWidgetService extends RemoteViewsService {
    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Factory(getApplicationContext());
    }

    static class Factory implements RemoteViewsFactory {
        private final Context c;
        private JSONArray items = new JSONArray();
        private JSONObject current;

        Factory(Context c) { this.c = c; }

        @Override public void onCreate() {}

        @Override public void onDataSetChanged() {
            items = WidgetData.todayItems(c);
            current = WidgetData.current(items);
            WidgetTrace.add(c, "today.factory", "rows=" + items.length()
                + " current=" + (current == null ? "null" : WidgetData.name(current)));
        }

        @Override public void onDestroy() {
            items = new JSONArray();
            current = null;
        }

        @Override public int getCount() { return items.length(); }

        @Override public RemoteViews getViewAt(int i) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) return null;
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_today_row);
            boolean now = current != null && it == current;

            v.setTextViewText(R.id.row_name, WidgetData.name(it));
            String place = WidgetData.shortPlace(it), time = WidgetData.timeRange(it);
            String meta = place.length() > 0 ? (time + " · " + place) : time;
            if (now) meta = "正在上课 · " + meta;
            v.setTextViewText(R.id.row_meta, meta);
            v.setInt(R.id.row_accent, "setBackgroundColor", WidgetData.accent(it));
            v.setTextColor(R.id.row_name, c.getResources().getColor(
                now ? R.color.widget_title : R.color.widget_text));
            if (now) {
                v.setInt(R.id.row_wrap, "setBackgroundResource", R.drawable.widget_inset);
            }
            v.setOnClickPendingIntent(R.id.row_wrap, openApp(c));
            return v;
        }

        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean hasStableIds() { return false; }
    }

    static PendingIntent openApp(Context c) {
        Intent open = new Intent(c, MainActivity.class);
        open.setAction(Intent.ACTION_MAIN);
        open.addCategory(Intent.CATEGORY_LAUNCHER);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, 12, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}

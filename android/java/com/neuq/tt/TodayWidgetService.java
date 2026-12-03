package com.neuq.tt;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.os.Build;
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
        /* 2x2 用紧凑行布局；同一个组件细节里只会出现一种尺寸，getViewTypeCount 仍为 1。 */
        return new Factory(getApplicationContext(),
            intent != null && intent.getBooleanExtra("compact", false));
    }

    static class Factory implements RemoteViewsFactory {
        private final Context c;
        private final boolean compact;
        private JSONArray items = new JSONArray();
        private JSONObject current;
        private JSONObject next;

        Factory(Context c, boolean compact) { this.c = c; this.compact = compact; }

        @Override public void onCreate() {}

        @Override public void onDataSetChanged() {
            items = WidgetData.todayItems(c);
            current = WidgetData.current(items);
            next = WidgetData.next(items);
            WidgetTrace.add(c, "today.factory", "rows=" + items.length()
                + " compact=" + compact
                + " current=" + (current == null ? "null" : WidgetData.name(current))
                + " next=" + (next == null ? "null" : WidgetData.name(next)));
        }

        @Override public void onDestroy() {
            items = new JSONArray();
            current = null;
            next = null;
        }

        @Override public int getCount() { return items.length(); }

        @Override public RemoteViews getViewAt(int i) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) return null;
            RemoteViews v = new RemoteViews(c.getPackageName(),
                compact ? R.layout.widget_today_row_compact : R.layout.widget_today_row);
            /* 行的样子由 WidgetRow 统一决定（预览页用的是同一份），这里只负责把结果
               画进 RemoteViews——这也正是桌面上和设置页里看起来一样的原因。 */
            WidgetRow.model(c, it, current, next)
                .bind(new Painter.Rv(v), R.id.row_name, R.id.row_meta, R.id.row_accent, R.id.row_wrap);
            /* 集合型组件里行点击必须用 fill-in Intent，配合 RemoteViews 的
               setPendingIntentTemplate 才能生效；直接 setOnClickPendingIntent 在 12+ 上点不开。 */
            v.setOnClickFillInIntent(R.id.row_wrap, new Intent());
            return v;
        }

        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean hasStableIds() { return false; }
    }

    static PendingIntent openApp(Context c) {
        return open(c, 12, false);
    }

    /**
     * 集合视图（ListView）的点击模板。
     *
     * <p>模板必须是 <b>可变</b> PendingIntent：launcher 要把每行的 fill-in intent 合进模板里，
     * 模板若声明 immutable，系统会直接把 fill-in 丢掉，行点击就变成没反应。
     * 这和普通控件的点击不一样，普通控件用 immutable 就够了。
     */
    static PendingIntent openAppTemplate(Context c) {
        return open(c, 15, true);
    }

    private static PendingIntent open(Context c, int req, boolean mutable) {
        Intent open = new Intent(c, MainActivity.class);
        open.setAction(Intent.ACTION_MAIN);
        open.addCategory(Intent.CATEGORY_LAUNCHER);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) {
            flags |= mutable ? PendingIntent.FLAG_MUTABLE : PendingIntent.FLAG_IMMUTABLE;
        } else if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(c, req, open, flags);
    }
}

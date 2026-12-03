package com.neuq.tt;

import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 今明两天课表的列表数据源。
 *
 * <p>整块组件只用一个集合（ListView）：分组标题「今天」「明天」各占一行，课程行跟在
 * 后面。原因是同一个组件里放多个集合视图时，多数 launcher 只渲染第一个，第二列会空白；
 * 单集合既保证兼容性，也保留了上下滑动。
 */
public class DaysWidgetService extends RemoteViewsService {
    private static final int TYPE_SECTION = 0;
    private static final int TYPE_COURSE = 1;
    private static final int TYPE_HINT = 2;

    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Factory(getApplicationContext(),
            intent != null && intent.getBooleanExtra("compact", false));
    }

    static class Row {
        final int type;
        final String text;
        final JSONObject item;

        Row(int type, String text, JSONObject item) {
            this.type = type;
            this.text = text;
            this.item = item;
        }
    }

    static class Factory implements RemoteViewsFactory {
        private final Context c;
        private final boolean compact;
        private final List<Row> rows = new ArrayList<Row>();

        Factory(Context c, boolean compact) { this.c = c; this.compact = compact; }

        @Override public void onCreate() {}

        @Override public void onDataSetChanged() {
            rows.clear();
            WidgetData d = WidgetData.load(c);
            if (!d.valid() || d.todayIndex() < 0) return;
            /* 今天只列还没上完的课；今天全上完时给一句明确提示，而不是和「没课」共用同一句。 */
            JSONArray today = WidgetData.itemsOn(c, 0);
            boolean done = today.length() == 0 && WidgetData.todayItemsAll(c).length() > 0;
            addDay("今天", today, done ? "今天的课都上完了" : "没有课");
            addDay("明天", WidgetData.itemsOn(c, 1), "没有课");
            WidgetTrace.add(c, "days.factory", "rows=" + rows.size());
        }

        private void addDay(String label, JSONArray items, String empty) {
            rows.add(new Row(TYPE_SECTION, label, null));
            if (items.length() == 0) {
                rows.add(new Row(TYPE_HINT, empty, null));
                return;
            }
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it != null) rows.add(new Row(TYPE_COURSE, null, it));
            }
        }

        @Override public void onDestroy() { rows.clear(); }

        @Override public int getCount() { return rows.size(); }

        @Override public int getViewTypeCount() { return 3; }

        @Override public RemoteViews getViewAt(int i) {
            if (i < 0 || i >= rows.size()) return null;
            Row r = rows.get(i);
            if (r.type == TYPE_SECTION) {
                RemoteViews v = new RemoteViews(c.getPackageName(),
                    compact ? R.layout.widget_days_section_compact : R.layout.widget_days_section);
                v.setTextViewText(R.id.dsec_label, r.text);
                /* 分组标题也是列表里的一行，不挂 fill-in 点上去会没反应 */
                v.setOnClickFillInIntent(R.id.dsec_label, new Intent());
                return v;
            }
            if (r.type == TYPE_HINT) {
                RemoteViews v = new RemoteViews(c.getPackageName(),
                    compact ? R.layout.widget_days_hint_compact : R.layout.widget_days_hint);
                v.setTextViewText(R.id.dhint_text, r.text);
                v.setOnClickFillInIntent(R.id.dhint_text, new Intent());
                return v;
            }
            RemoteViews v = new RemoteViews(c.getPackageName(),
                compact ? R.layout.widget_days_row_compact : R.layout.widget_days_row);
            JSONObject it = r.item;
            v.setTextViewText(R.id.drow_name, WidgetData.name(it));
            String place = WidgetData.shortPlace(it), time = WidgetData.timeRange(it);
            v.setTextViewText(R.id.drow_meta, place.length() > 0 ? time + " \u00b7 " + place : time);
            v.setInt(R.id.drow_accent, "setBackgroundColor", WidgetData.accent(it));
            /* 集合里的行不能用 setOnClickPendingIntent（12+ 上会被忽略），
               必须挂 fill-in intent，由 DaysWidget 里的模板合成真正的跳转。 */
            v.setOnClickFillInIntent(R.id.drow_wrap, new Intent());
            return v;
        }

        @Override public RemoteViews getLoadingView() { return null; }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean hasStableIds() { return false; }
    }
}

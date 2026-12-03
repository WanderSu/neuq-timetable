package com.neuq.tt;

import android.content.Context;

import org.json.JSONObject;

/**
 * 今日列表里一行课的样子（名称、副标题、色条、是否高亮）。
 *
 * <p>桌面上的一行由 {@link TodayWidgetService} 用 RemoteViews 画，设置页预览用真实
 * View 画，两边都调用 {@link #model} 拿同一份数据，再各自交给 {@link Painter}。
 * 「正在上课 / 下节课」这类措辞只写在这里一份，避免两边文案漂移。
 */
class WidgetRow {
    String name = "";
    String meta = "";
    int accent = 0xFF8A97A8;
    int nameColor;
    boolean highlight;

    static WidgetRow model(Context c, JSONObject it, JSONObject current, JSONObject next) {
        WidgetRow m = new WidgetRow();
        if (it == null) return m;
        m.name = WidgetData.name(it);
        String place = WidgetData.shortPlace(it), time = WidgetData.timeRange(it);
        m.meta = place.length() > 0 ? (time + " · " + place) : time;
        /* 正在上课与下一节课用同一套强调样式：色条满色、标题加深、行底加浅底，
           区别只在行内前缀，避免 2x2 里两种状态看起来像两个组件。 */
        boolean now = current != null && it == current;
        boolean soon = !now && next != null && it == next;
        if (now) m.meta = "正在上课 · " + m.meta;
        else if (soon) m.meta = "下节课 · " + m.meta;
        m.accent = WidgetData.accent(it);
        m.nameColor = c.getResources().getColor((now || soon)
                ? R.color.widget_title : R.color.widget_text);
        m.highlight = now || soon;
        return m;
    }

    /** 行内四个控件的绑定；id 由调用方给，桌面与预览用的是同一套布局资源。 */
    void bind(Painter p, int nameId, int metaId, int accentId, int wrapId) {
        p.text(nameId, name);
        p.text(metaId, meta);
        p.bgColor(accentId, accent);
        p.color(nameId, nameColor);
        if (highlight) p.bgRes(wrapId, R.drawable.widget_inset);
    }
}

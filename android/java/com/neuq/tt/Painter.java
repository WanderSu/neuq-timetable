package com.neuq.tt;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.ImageView;
import android.widget.RemoteViews;
import android.widget.TextView;

/**
 * 组件渲染的"画笔"抽象。
 *
 * <p>桌面小组件只能通过 RemoteViews 改视图，而设置页里的预览拿到的是真实 View，
 * 两者的 API 完全不同（{@code rv.setTextViewText} vs {@code tv.setText}）。
 * 把「往哪个 id 写什么」抽出来之后，{@link WeekWidget} / {@link TodayWidgetService}
 * 的填充逻辑只写一份，桌面上和预览页里画出来的自然一致；差别只剩画笔实现。
 */
interface Painter {
    void text(int id, CharSequence s);

    void color(int id, int color);

    void bgRes(int id, int res);

    void bgColor(int id, int color);

    void vis(int id, int visibility);

    void img(int id, Bitmap bm);

    /** 桌面组件：所有调用记录进 RemoteViews，等 launcher 自己 apply。 */
    final class Rv implements Painter {
        private final RemoteViews rv;

        Rv(RemoteViews rv) { this.rv = rv; }

        public void text(int id, CharSequence s) { rv.setTextViewText(id, s); }

        public void color(int id, int color) { rv.setTextColor(id, color); }

        public void bgRes(int id, int res) { rv.setInt(id, "setBackgroundResource", res); }

        public void bgColor(int id, int color) { rv.setInt(id, "setBackgroundColor", color); }

        public void vis(int id, int visibility) { rv.setViewVisibility(id, visibility); }

        public void img(int id, Bitmap bm) { rv.setImageViewBitmap(id, bm); }
    }

    /** 预览页：直接改 inflate 出来的真实 View。 */
    final class Real implements Painter {
        private final View root;
        private final Context c;

        Real(View root) { this.root = root; this.c = root.getContext(); }

        private TextView tv(int id) { return (TextView) root.findViewById(id); }

        private View v(int id) { return root.findViewById(id); }

        public void text(int id, CharSequence s) {
            TextView t = tv(id);
            if (t != null) t.setText(s);
        }

        public void color(int id, int color) {
            TextView t = tv(id);
            if (t != null) t.setTextColor(color);
        }

        public void bgRes(int id, int res) {
            View x = v(id);
            if (x != null) x.setBackgroundResource(res);
        }

        public void bgColor(int id, int color) {
            View x = v(id);
            if (x != null) x.setBackgroundColor(color);
        }

        public void vis(int id, int visibility) {
            View x = v(id);
            if (x != null) x.setVisibility(visibility);
        }

        public void img(int id, Bitmap bm) {
            ImageView x = (ImageView) v(id);
            if (x != null) x.setImageBitmap(bm);
        }
    }
}

package com.neuq.tt;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 设置页里的「小组件预览」。
 *
 * <p>这里不画一套示意图，而是把 {@code res/layout/widget_today_list}、
 * {@code widget_week_large}、{@code widget_exam} 原样 inflate，再把桌面组件用的
 * 同一份快照（{@link WidgetData}）和同一套填充代码（{@link WidgetRow}、
 * {@link WeekWidget#renderInto}、{@link ExamWidget#fill}）灌进去。
 * 所以预览和桌面上加进去之后长得一样，改布局也不会两边不一致。
 */
public class WidgetPreviewActivity extends Activity {

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_widget_preview);
        applyInsets();

        WidgetData d = WidgetData.load(this);
        mountToday(d);
        mountWeek(d);
        mountExam();
        /* 今日与考试在桌面上都是 2×2：预览按半屏宽摆放，不被整屏拉成 4×2 的样子 */
        sizeToHalfWidth(R.id.pv_today);
        sizeToHalfWidth(R.id.pv_exam);

        TextView hint = (TextView) findViewById(R.id.pv_hint);
        if (hint != null) {
            hint.setText(d.valid()
                ? "数据来自最近一次同步的快照；桌面上此刻看到的与上面一致。尺寸按 2×2 / 4×4 / 2×2 摆放。"
                : "还没有课表快照：先在 App 里登录同步一次，预览才会有内容。");
        }
    }

    /** 页面是浅色渐变，系统栏图标要压成深色；内容让开状态栏与导航栏，标题不被时间挡住。 */
    private void applyInsets() {
        WindowInsetsController bars = getWindow().getDecorView().getWindowInsetsController();
        if (bars != null) {
            bars.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
        View content = findViewById(android.R.id.content);
        if (content != null) {
            content.setOnApplyWindowInsetsListener((v, ins) -> {
                Insets b = ins.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
                v.setPadding(b.left, b.top, b.right, b.bottom);
                return ins;
            });
        }
    }

    /** 把预览槽位收成两列宽（对应桌面的 2×2），高度沿用布局里的 dp。 */
    private void sizeToHalfWidth(int id) {
        View slot = findViewById(id);
        if (slot == null) return;
        int density = Math.round(getResources().getDisplayMetrics().density);
        int pad = 16 * density;
        ViewGroup.LayoutParams lp = slot.getLayoutParams();
        lp.width = Math.max(0, (getResources().getDisplayMetrics().widthPixels - pad * 2) / 2);
        slot.setLayoutParams(lp);
    }

    /** 今日：inflate 真实列表布局，列表换成普通 adapter，每行仍用 widget_today_row + WidgetRow。 */
    private void mountToday(WidgetData d) {
        FrameLayout slot = (FrameLayout) findViewById(R.id.pv_today);
        View root = getLayoutInflater().inflate(R.layout.widget_today_list, slot, false);
        slot.addView(root);

        Painter p = new Painter.Real(root);
        String left = d.sem();
        if (left.length() == 0) left = "东秦课表";
        String week = d.weekLabel();
        if (week.length() > 0 && !week.equals("东秦课表")) left = left + " · " + week;
        p.text(R.id.widget_term, left);
        p.text(R.id.widget_date, WidgetData.shortNow());

        JSONArray items = WidgetData.todayItems(this);
        ListView lv = (ListView) root.findViewById(R.id.widget_list);
        if (lv != null) lv.setAdapter(new Rows(items, WidgetData.current(items), WidgetData.next(items)));

        TextView empty = (TextView) root.findViewById(R.id.widget_empty);
        if (empty != null) {
            empty.setText(TodayWidget.emptyText(d));
            empty.setVisibility(items.length() == 0 ? View.VISIBLE : View.GONE);
        }
    }

    /** 周：widget_week_large + WeekWidget.renderInto，网格填充代码与桌面组件是同一份。 */
    private void mountWeek(WidgetData d) {
        FrameLayout slot = (FrameLayout) findViewById(R.id.pv_week);
        View root = getLayoutInflater().inflate(R.layout.widget_week_large, slot, false);
        slot.addView(root);
        WeekWidget.renderInto(this, new Painter.Real(root), d, true);
    }

    /** 考试：widget_exam + ExamWidget.fill。 */
    private void mountExam() {
        FrameLayout slot = (FrameLayout) findViewById(R.id.pv_exam);
        View root = getLayoutInflater().inflate(R.layout.widget_exam, slot, false);
        slot.addView(root);
        ExamWidget.fill(new Painter.Real(root), this, ExamWidget.nextExam(this));
    }

    /** 今日列表的行；数据是只读快照，不在这里做局部刷新。 */
    private final class Rows extends BaseAdapter {
        private final JSONArray items;
        private final JSONObject cur;
        private final JSONObject nxt;

        Rows(JSONArray items, JSONObject cur, JSONObject nxt) {
            this.items = items; this.cur = cur; this.nxt = nxt;
        }

        public int getCount() { return items.length(); }

        public Object getItem(int i) { return items.optJSONObject(i); }

        public long getItemId(int i) { return i; }

        public View getView(int i, View reuse, ViewGroup parent) {
            View row = reuse != null ? reuse
                : getLayoutInflater().inflate(R.layout.widget_today_row, parent, false);
            WidgetRow.model(WidgetPreviewActivity.this, items.optJSONObject(i), cur, nxt)
                .bind(new Painter.Real(row), R.id.row_name, R.id.row_meta, R.id.row_accent, R.id.row_wrap);
            return row;
        }
    }
}

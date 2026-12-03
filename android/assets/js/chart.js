/*
 * 东秦课表 · 成绩趋势图（纯函数）
 *
 * 只要每个学期的加权绩点，就能画出折线：纵轴按数据区间自适应（留 35% 余量），
 * 两个点以上才值得画。放在这里而不是 index.html 里，是因为「横轴刻度怎么排、
 * 纵轴从哪开始」这类事最容易画歪，抽出来才能被单测和截图一起盯着。
 */
(function (root, factory) {
  var api = factory();
  if (typeof module === 'object' && module.exports) {
    module.exports = api;
  } else {
    root.NEUQChart = api;
  }
})(this, function () {
  var W = 300, PL = 42, PR = 36, TOP = 16, BASE = 82;

  /**
   * @param items [{t: 学期名, v: 绩点或 null}]
   * @param scale 绩点制（4.0 / 5.0）
   * @param esc   HTML 转义函数（学期名里有中文与空格）
   * @returns SVG 字符串；点数不足 2 时返回空串
   */
  function trendSVG(items, scale, esc) {
    items = items || [];
    if (items.length < 2) return '';
    var e = esc || function (s) { return s; };
    var vals = [];
    for (var i = 0; i < items.length; i++) {
      if (items[i] && items[i].v != null) vals.push(items[i].v);
    }
    var lo, hi;
    if (vals.length) {
      lo = Math.min.apply(null, vals);
      hi = Math.max.apply(null, vals);
    } else {
      lo = 0; hi = scale;
    }
    /* 数据挤在 3.20–3.88 这种窄区间时，不放大就几乎是一条直线，看不出涨跌。 */
    var span0 = Math.max(hi - lo, 0.4);
    lo = Math.max(0, lo - span0 * 0.35);
    hi = Math.min(scale, hi + span0 * 0.35);
    if (hi - lo < 0.4) hi = Math.min(scale, lo + 0.4);

    var n = items.length, stepX = n > 1 ? (W - PL - PR) / (n - 1) : 0;
    function py(v) { return TOP + (1 - (v - lo) / (hi - lo)) * (BASE - TOP); }

    var d = '', dots = '', labels = '';
    for (var k = 0; k < n; k++) {
      var it = items[k];
      var x = PL + stepX * k;
      var short = String(it.t || '').replace(/学年\s*/, ' ').replace(/第/g, '').replace(/学期/g, '');
      labels += '<text x="' + x.toFixed(1) + '" y="96" class="trend-t">' + e(short) + '</text>';
      if (it.v == null) continue;
      var y = py(it.v);
      d += (d ? ' L' : 'M') + x.toFixed(1) + ' ' + y.toFixed(1);
      dots += '<circle cx="' + x.toFixed(1) + '" cy="' + y.toFixed(1) + '" r="3.2" class="trend-dot"/>';
      labels += '<text x="' + x.toFixed(1) + '" y="' + (y - 8).toFixed(1) + '" class="trend-v">' + it.v.toFixed(2) + '</text>';
    }

    return '<svg viewBox="0 0 300 100" role="img" aria-label="学期绩点趋势">' +
      '<line x1="' + PL + '" y1="' + BASE + '" x2="' + (W - PR) + '" y2="' + BASE + '" class="trend-axis"/>' +
      '<path d="' + d + '" class="trend-line"/>' + dots + labels + '</svg>';
  }

  return { trendSVG: trendSVG };
});

/*
 * 「外观设置」里的课表缩影：按当前 CFG 画 5 天的前几节，改一下滑杆就能看到变化。
 *
 * 故意不用主课表的 DOM —— #grid 只有一份、还得跟着周次和滚动，克隆出来既难对齐
 * 又会被布局抢走宽度。这里按同一批参数（格子高度、圆角、透明度、字号、边框、文字色）
 * 重新画一遍，尺度和主课表一致，只是少画几节。
 */
(function (root) {
  function rgba(hex, a) {
    var s = String(hex || '').replace('#', '');
    if (s.length === 3) s = s[0] + s[0] + s[1] + s[1] + s[2] + s[2];
    if (s.length !== 6) return hex;
    var r = parseInt(s.slice(0, 2), 16), g = parseInt(s.slice(2, 4), 16), b = parseInt(s.slice(4, 6), 16);
    return 'rgba(' + r + ',' + g + ',' + b + ',' + a + ')';
  }
  function mix(hex, other, k) {
    var a = String(hex || '').replace('#', ''), b = String(other || '').replace('#', '');
    if (a.length !== 6 || b.length !== 6) return hex;
    var out = '#';
    for (var i = 0; i < 3; i++) {
      var x = parseInt(a.slice(i * 2, i * 2 + 2), 16), y = parseInt(b.slice(i * 2, i * 2 + 2), 16);
      var v = Math.round(x * (1 - k) + y * k);
      out += ('0' + v.toString(16)).slice(-2);
    }
    return out;
  }

  function render(box, o) {
    if (!box) return;
    var cfg = o.cfg || {}, days = o.days || [1, 2, 3, 4, 5], rows = o.rows || 5;
    var periods = o.periods || [], blocks = o.blocks || [], colorOf = o.colorOf || function () { return ['#9DB8E8', '#12233D', '#5E86C8']; };
    var ch = Math.max(30, Math.min(72, cfg.cellH || 46)) * 0.68;
    var head = 20;
    var rad = Math.max(0, Math.min(20, cfg.cellRadius || 0));
    var op = Math.max(20, Math.min(100, cfg.cellOpacity == null ? 100 : cfg.cellOpacity)) / 100;
    var nwOp = Math.max(10, Math.min(100, cfg.nonWeekOpacity == null ? 45 : cfg.nonWeekOpacity)) / 100;
    var font = Math.max(8, Math.min(16, cfg.courseFont || 10));
    var sub = Math.max(7, font - 1);
    var colMap = {};
    for (var i = 0; i < days.length; i++) colMap[days[i]] = i;

    var html = '<div style="display:grid;grid-template-columns:30px repeat(' + days.length + ',minmax(0,1fr));'
      + 'grid-template-rows:' + head + 'px repeat(' + rows + ',' + ch.toFixed(1) + 'px);gap:0 1px;'
      + 'border-radius:10px;overflow:hidden;background:transparent">';
    html += '<div style="grid-row:1;grid-column:1"></div>';
    for (var d = 0; d < days.length; d++) {
      var wd = ['一', '二', '三', '四', '五', '六', '日'][days[d] - 1];
      var dt = o.dates && o.dates[d] ? o.dates[d] : '';
      html += '<div style="grid-row:1;grid-column:' + (d + 2) + ';display:flex;flex-direction:column;align-items:center;justify-content:center;line-height:1.05">'
        + '<b style="font-size:10.5px;font-weight:600;opacity:.86">' + wd + '</b>'
        + (dt ? '<small style="font-size:8.5px;opacity:.6">' + dt + '</small>' : '') + '</div>';
    }
    for (var p = 1; p <= rows; p++) {
      var t0 = periods[p - 1] ? periods[p - 1][0] : '';
      html += '<div style="grid-row:' + (p + 1) + ';grid-column:1;opacity:.6;display:flex;flex-direction:column;align-items:center;justify-content:center;line-height:1.05">'
        + '<b style="font-size:9px;font-weight:600">' + p + '</b>'
        + (cfg.showPeriodTime && t0 ? '<small style="font-size:7.5px;opacity:.85">' + t0 + '</small>' : '') + '</div>';
      html += '<div style="grid-row:' + (p + 1) + ';grid-column:2 / span ' + days.length
        + ';border-bottom:1px solid var(--tt-grid-h,rgba(0,0,0,.06))"></div>';
    }
    for (var k = 0; k < blocks.length; k++) {
      var b = blocks[k];
      if (colMap[b.day] == null) continue;
      if (b.start > rows) continue;
      var span = Math.max(1, Math.min((b.end || b.start) - b.start + 1, rows - b.start + 1));
      var c = colorOf(b.name) || ['#9DB8E8', '#12233D', '#5E86C8'];
      var bg = (String(c[0]).indexOf('gradient') >= 0) ? c[0] : ('linear-gradient(150deg,' + c[0] + 'F2,' + c[0] + '99)');
      var fg = c[1] || '#12233D';
      if (cfg.courseTextMode === 'custom' && cfg.courseTextColor) {
        var base = cfg.courseTextColor;
        if (cfg.courseTextMix) base = mix(base, c[2], 0.45) || base;
        fg = rgba(base, Math.max(0, Math.min(100, cfg.courseTextAlpha == null ? 100 : cfg.courseTextAlpha)) / 100) || base;
      }
      var border = 'border-left:2.5px solid ' + (c[2] || '#5E86C8') + ';';
      if (cfg.cellBorder) {
        var bc = cfg.cellBorderUseColor ? c[2] : (cfg.cellBorderColor || '#000000');
        border = 'border:1px ' + (cfg.cellBorderDashed ? 'dashed' : 'solid') + ' '
          + (rgba(bc, Math.max(0, Math.min(100, cfg.cellBorderAlpha == null ? 100 : cfg.cellBorderAlpha)) / 100) || bc) + ';';
      }
      var info = '';
      if (cfg.teacherInCell && b.teacher && !b.cancelled) info += '<div style="font-size:' + sub + 'px;line-height:1.15;opacity:.92">' + b.teacher + '</div>';
      if (cfg.placeInCell && b.place) info += '<div style="font-size:' + sub + 'px;line-height:1.15;opacity:.92">' + b.place + '</div>';
      if (cfg.timeInCell) {
        var t1 = periods[b.start - 1] ? periods[b.start - 1][0] : '';
        var t2 = periods[Math.min(b.end, 12) - 1] ? periods[Math.min(b.end, 12) - 1][1] : '';
        info += '<div style="font-size:' + sub + 'px;line-height:1.15;opacity:.92">' + t1 + '-' + t2 + '</div>';
      }
      var r1 = b.start + 1, r2 = Math.min(b.start + span, rows + 1) + 1; /* 用行线号，避免超出网格后自动加隐式行把整卡撑高 */
      html += '<div style="grid-row:' + r1 + ' / ' + r2 + ';grid-column:' + (colMap[b.day] + 2)
        + ';position:relative;margin:1px;border-radius:' + rad + 'px;background:' + bg + ';' + border
        + 'opacity:' + (b.nonweek ? nwOp : op) + ';overflow:hidden;padding:3px 3px 2px;'
        + 'display:flex;flex-direction:column;text-align:' + (cfg.textCenterH ? 'center' : 'left') + ';'
        + 'justify-content:' + (cfg.textCenterV ? 'center' : 'flex-start') + ';color:' + fg + '">'
        + '<div style="font-size:' + font + 'px;font-weight:650;line-height:1.14;letter-spacing:-.3px;'
        + 'display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden">' + (b.name || '') + '</div>'
        + info + '</div>';
    }
    html += '</div>';
    box.innerHTML = html;
  }

  var ctx = null;

  /** 接页面上下文：预览容器、当周课块、作息表、当前配置与配色函数都由页面给。 */
  function bind(c) {
    ctx = c;
    var pg = document.getElementById('lookPage');
    var head = document.getElementById('lookHead');
    var back = document.getElementById('lookBack');
    if (head && pg) head.onclick = function () { pg.classList.add('on'); draw(); };
    if (back && pg) back.onclick = function () { pg.classList.remove('on'); };
    window.__backPressed = function () {
      if (pg && pg.classList.contains('on')) { pg.classList.remove('on'); return true; }
      return false;
    };
  }

  function draw() {
    if (!ctx) return;
    var box = ctx.box();
    if (!box) return;
    var r;
    try { r = ctx.build(); } catch (e) { return; }
    var days = ctx.days();
    /* 换掉造型：直接用课表的 .dh 与 .grid，字号、文字色、格子样式全是同一套变量 */
    box.style.setProperty('--tt-days', String(days.length));
    box.innerHTML = '<div class="dh">' + r.dh + '</div><div class="grid">' + r.g + '</div>';
  }

  root.NEUQLookPreview = { render: render, bind: bind, draw: draw };
})(this);

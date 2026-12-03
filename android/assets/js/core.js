/*
 * 东秦课表 · 纯函数核心（不依赖 DOM / localStorage / WebView 桥）
 *
 * 为什么单独成文件：这些判断（连堂合并、版本比较）是最容易算错又最难复现的部分，
 * 放在 4 千多行的 index.html 里只能靠手点验证。抽出来之后 `node --test tools/test`
 * 在 CI 里几秒跑完，改一行就能得到反馈。
 *
 * 加载方式：index.html 在 </head> 前以 <script src="js/core.js"></script> 引入，
 * 全局挂 NEUQCore，并保留 mergeBlocks 的旧名字，原有调用点无需改动。
 */
(function (root, factory) {
  var api = factory();
  if (typeof module === 'object' && module.exports) {
    module.exports = api;
  } else {
    root.NEUQCore = api;
    root.mergeBlocks = api.mergeBlocks;
  }
})(typeof self !== 'undefined' ? self : globalThis, function () {
  'use strict';

  /**
   * 合并相邻的同门课（连堂）。
   *
   * 分组键：课程名 + 课程号 + 教师 + 星期 + 教室（+ 是否停课），
   * 也就是「同一个人、同一门课、同一地点」才算同一门。
   * 合并条件：节次首尾相接（a.start <= cur.end + 1）且周次完全一致。
   *
   * 为什么周次要完全一致：单双周拆开的课看起来连着，实际只上一半周次，
   * 合并后一条提醒会覆盖到没课的那一周。
   */
  function mergeBlocks(list) {
    var groups = {};
    (list || []).forEach(function (a) {
      var k = a.name + '|' + (a.code || '') + '|' + (a.teacher || '') + '|' + a.day + '|' + (a.place || '') + (a.cancelled ? '|C' : '');
      (groups[k] = groups[k] || []).push(a);
    });
    var out = [];
    Object.keys(groups).forEach(function (k) {
      var cur = null;
      groups[k].slice().sort(function (x, y) { return x.start - y.start; }).forEach(function (a) {
        var end = a.start + a.span - 1;
        if (cur && a.start <= cur.end + 1 && cur.weeks.join() === a.weeks.join()) {
          cur.end = Math.max(cur.end, end);
          cur.parts.push(a);
          if (a.manual) cur.manual = true;
          if (a.cancelled) cur.cancelled = true;
        } else {
          cur = {
            name: a.name, code: a.code, teacher: a.teacher, place: a.place, campus: a.campus,
            day: a.day, start: a.start, end: end, parts: [a], manual: !!a.manual,
            weeks: a.weeks, cancelled: !!a.cancelled
          };
          out.push(cur);
        }
      });
    });
    return out;
  }

  return { mergeBlocks: mergeBlocks };
});

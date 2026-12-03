/*
 * 东秦课表 · 纯函数核心（不依赖 DOM / localStorage / WebView 桥）
 *
 * 为什么单独成文件：这些判断（连堂合并、版本比较）是最容易算错又最难复现的部分，
 * 放在 4 千多行的 index.html 里只能靠手点验证。抽出来之后 `node --test tools/test`
 * 在 CI 里几秒跑完，改一行就能得到反馈。
 *
 * 加载方式：index.html 在 </head> 前以 <script src="js/core.js"></script> 引入，
 * 全局挂 NEUQCore，并把 mergeBlocks / parseVer / cmpVer / isBetaVer 挂回旧名字，
 * 原有调用点无需改动。
 */
(function (root, factory) {
  var api = factory();
  if (typeof module === 'object' && module.exports) {
    module.exports = api;
  } else {
    root.NEUQCore = api;
    root.mergeBlocks = api.mergeBlocks;
    root.parseVer = api.parseVer;
    root.cmpVer = api.cmpVer;
    root.isBetaVer = api.isBetaVer;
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

  /* ---------- 版本号解析与比较 ---------- */

  /* 预发布档位：alpha < beta(=test=pre) < rc < 正式版。
     旧实现只记「是不是预发布」，于是 6.4.2-beta2 与 6.4.2-beta1 被判为相等，
     「检查更新」永远提示「已是最新」——发新测试版等于白发。 */
  var PRE_RANK = { alpha: 0, beta: 1, test: 1, pre: 1, rc: 2 };

  /**
   * 解析版本号：`v6.4.2-beta2` → { nums:[6,4,2], pre:'beta', preNum:2, rank:1 }。
   *
   * <p>正式版 rank 记 3，比任何预发布都高；预发布后面没写序号时按 0 算（`beta` == `beta0`）。
   * 解析不了的输入退化成 [0,0,0] 正式版，保证「脏版本号不会让新版看起来更高」。
   */
  function parseVer(v) {
    var raw = String(v == null ? '' : v).replace(/^v/i, '').trim();
    var nums = raw.split(/[-+\s]/)[0].split('.').map(function (x) {
      var n = parseInt(x, 10);
      return isNaN(n) ? 0 : n;
    });
    while (nums.length < 3) nums.push(0);
    var m = /(alpha|beta|rc|test|pre)[\s._-]*(\d*)/i.exec(raw);
    var pre = m ? m[1].toLowerCase() : '';
    var preNum = m && m[2] ? parseInt(m[2], 10) : 0;
    return { raw: raw, nums: nums, pre: pre, preNum: preNum, rank: pre ? PRE_RANK[pre] : 3 };
  }

  /** 版本比较：a>b 返回 1，相等 0，a<b 返回 -1；先比三段数字，再比预发布档位与序号。 */
  function cmpVer(a, b) {
    var A = parseVer(a), B = parseVer(b);
    for (var i = 0; i < 3; i++) {
      var d = (A.nums[i] || 0) - (B.nums[i] || 0);
      if (d) return d > 0 ? 1 : -1;
    }
    if (A.rank !== B.rank) return A.rank > B.rank ? 1 : -1;
    if (A.preNum !== B.preNum) return A.preNum > B.preNum ? 1 : -1;
    return 0;
  }

  /** 版本号里是否带预发布标记（用于推断更新通道）。 */
  function isBetaVer(v) {
    return /[\s._-]*(alpha|beta|rc|test|pre)/i.test(String(v == null ? '' : v));
  }

  return { mergeBlocks: mergeBlocks, parseVer: parseVer, cmpVer: cmpVer, isBetaVer: isBetaVer };
});

/*
 * 东秦课表 · 纯函数核心（不依赖 DOM / localStorage / WebView 桥）
 *
 * 为什么单独成文件：这些判断（连堂合并、版本比较）是最容易算错又最难复现的部分，
 * 放在 4 千多行的 index.html 里只能靠手点验证。抽出来之后 `node --test tools/test`
 * 在 CI 里几秒跑完，改一行就能得到反馈。
 *
 * 加载方式：index.html 在 </head> 前以 <script src="js/core.js"></script> 引入，
 * 全局挂 NEUQCore，并把 mergeBlocks / toMinutes / overlapsMinutes / parseVer / cmpVer /
 * isBetaVer / isNewFramework / pickRelease / targetGpa 挂回旧名字，
 * 原有调用点无需改动。
 */
(function (root, factory) {
  var api = factory();
  if (typeof module === 'object' && module.exports) {
    module.exports = api;
  } else {
    root.NEUQCore = api;
    root.mergeBlocks = api.mergeBlocks;
    root.toMinutes = api.toMinutes;
    root.overlapsMinutes = api.overlapsMinutes;
    root.parseVer = api.parseVer;
    root.cmpVer = api.cmpVer;
    root.isBetaVer = api.isBetaVer;
    root.isNewFramework = api.isNewFramework;
    root.pickRelease = api.pickRelease;
    root.targetGpa = api.targetGpa;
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

  /**
   * 是否属于「新框架」版本（原生重构）。
   *
   * <p>6.5.1 是旧框架（Java 壳 + 单文件 H5）的最后一版，之后只发原生包；
   * 两者包名相同但数据互不兼容，更新提示里必须单独说明。
   */
  function isNewFramework(v) {
    return cmpVer(String(v == null ? '' : v).replace(/^v/i, ''), '6.5.1') > 0;
  }

  /* ---------- 更新通道分流 ---------- */

  /**
   * 从 GitHub releases 列表里挑出目标通道最新的一条，并判断相对当前版本的方向。
   *
   * <p>这段逻辑原来长在 checkUpdate 里，混着按钮状态与提示文案，没法单独验证；
   * 抽出来之后「正式版看到 beta 算不算更新」「beta2 能不能被发现」都能用几条用例锁住。
   *
   * <p>两个通道的语义不对称：
   * <ul>
   *   <li><b>正式通道</b>只认非预发布——测试版用户不该被正式通道往回推；</li>
   *   <li><b>测试通道</b>是「最新的都能拿」，预发布与正式版一起参与比较。
   *       否则一旦把预发布整批删掉（例如测试版合并进正式版），装过测试版的人会看到
   *       「这个仓库还没有测试版」，明明有更新的正式版却升不上去。</li>
   * </ul>
   *
   * @param {Array} list  /releases 返回的数组
   * @param {string} channel  'stable' | 'beta'
   * @param {string} now  当前版本号
   * @returns {{cand: object|null, dir: number, reason: string}}
   *   reason 取值：'no-release'（该通道没有发布）/ 'ok'（有发布，是否需更新看 dir）
   */
  function pickRelease(list, channel, now) {
    var cands = (list || [])
      .filter(function (x) { return x && !x.draft && x.tag_name; })
      .map(function (x) {
        var tag = String(x.tag_name).replace(/^v/i, '');
        var assets = x.assets || [];
        var apk = null;
        for (var i = 0; i < assets.length; i++) {
          if (/\.apk$/i.test(assets[i].name || '')) { apk = assets[i]; break; }
        }
        return { tag: tag, beta: !!x.prerelease || isBetaVer(tag), apk: apk };
      })
      /* 测试通道：全部参与（正式版更新时也能提示）；正式通道：只认非预发布 */
      .filter(function (x) { return channel === 'beta' ? true : !x.beta; })
      .sort(function (a, b) { return cmpVer(b.tag, a.tag); });

    if (!cands.length) return { cand: null, dir: 0, reason: 'no-release' };
    var cand = cands[0];
    return { cand: cand, dir: cmpVer(cand.tag, now), reason: 'ok' };
  }

  /* ---------- 桥接契约 ---------- */

  /**
   * Java 侧 @JavascriptInterface 暴露的方法名清单。
   *
   * <p>两边改名不同步是这个项目最容易踩的坑：Java 方法改名后 JS 调用变成 undefined，
   * 报错只在运行时出现，且往往只在某个不常点的按钮上。Java 侧有单测对着 Bridge 反射校验，
   * 页面启动时用 missingBridge 再验一次，缺谁就在控制台点名。
   *
   * <p>新增桥方法时：先在 Bridge.java 加，再回来补这里，否则 BridgeContractTest 会失败。
   */
  var BRIDGE_METHODS = ['loginForm', 'request', 'savePassword', 'getSavedPassword', 'hasSavedPassword', 'clearSavedPassword', 'logout', 'clearCache', 'clearAllLocalData', 'versionName', 'isSystemDark', 'isReduceMotion', 'setThemeMode', 'setTheme', 'requestNotifPermission', 'isIgnoringBatteryOptimizations', 'requestIgnoreBatteryOptimizations', 'openAutoStartSettings', 'openBatteryOptimizationSettings', 'scheduleReminders', 'remindersStatus', 'scheduleExamReminders', 'testExamNotification', 'notifStatus', 'openNotifSettings', 'config', 'installUpdate', 'openChannelSettings', 'openExactAlarmSettings', 'testNotification', 'updateWidget', 'widgetLog', 'clearWidgetLog', 'probeWidget', 'restoreWidget', 'shareScreenshot', 'exportFile', 'openWidgetPreview', 'createCalendarEvents'];

  /** 返回 bridge 对象上缺失的方法名（空数组表示齐全）。 */
  function missingBridge(api) {
    var miss = [];
    for (var i = 0; i < BRIDGE_METHODS.length; i++) {
      var k = BRIDGE_METHODS[i];
      if (!api || typeof api[k] !== 'function') miss.push(k);
    }
    return miss;
  }


  /**
   * 账号标记：判断本机这份数据属于哪个学号。
   *
   * <p>不存完整学号第二份，也不算敏感信息——只是 FNV-1a 散列，
   * 用来在登录页比对「现在登录的是不是原来那个账号」。
   */
  function ownerTag(sid) {
    var s = String(sid == null ? '' : sid).trim();
    if (!s) return '';
    var h = 2166136261;
    for (var i = 0; i < s.length; i++) {
      h ^= s.charCodeAt(i);
      h = (h * 16777619) >>> 0;
    }
    return 'o' + h.toString(36);
  }

  /** `"09:05"` → 545（分钟）。格式不对返回 null，宁可判不出冲突也不误报。 */
  function toMinutes(hhmm) {
    var m = /^([0-9]{1,2}):([0-9]{2})$/.exec(String(hhmm == null ? '' : hhmm).trim());
    if (!m) return null;
    var h = +m[1], mi = +m[2];
    if (h > 24 || mi > 59) return null;
    return h * 60 + mi;
  }

  /**
   * 半开区间判重：`[a.s, a.e)` 与 `[b.s, b.e)`。
   * 首尾相接（a.e === b.s）不算冲突——9:35 下课、9:35 开始的考试是连着的。
   */
  function overlapsMinutes(a, b) {
    if (!a || !b) return false;
    if (a.s == null || a.e == null || b.s == null || b.e == null) return false;
    return a.s < b.e && b.s < a.e;
  }

  /**
   * 目标绩点反推：已修 C 学分、绩点积分 P，再修 E 学分要达到 target，
   * 剩余这些学分平均需要多少绩点；以及「就算全拿满分」能到多少。
   * 只是线性外推，不含重修覆盖与政策变化。
   */
  function targetGpa(credits, points, extra, target, scale) {
    var c = +credits || 0, p = +points || 0, e = +extra || 0;
    var t = +target, sc = +scale || 5;
    if (e <= 0 || !isFinite(t)) return null;
    var total = c + e;
    var need = (t * total - p) / e;
    return {
      need: need,
      reachable: need <= sc + 1e-9,
      ceiling: total > 0 ? (p + e * sc) / total : null,
      current: c > 0 ? p / c : null,
      raise: c > 0 ? need > p / c : true
    };
  }

  return {
    targetGpa: targetGpa,
    toMinutes: toMinutes,
    overlapsMinutes: overlapsMinutes,
    ownerTag: ownerTag,
    mergeBlocks: mergeBlocks,
    parseVer: parseVer,
    cmpVer: cmpVer,
    isBetaVer: isBetaVer,
    isNewFramework: isNewFramework,
    pickRelease: pickRelease,
    BRIDGE_METHODS: BRIDGE_METHODS,
    missingBridge: missingBridge
  };
});

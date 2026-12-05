/*
 * 「写好日程」的两颗按钮：课程一份、考试一份，各写各的。
 *
 * 页面算好一条条具体事件（schedule.js 的 calendarEvents），这里只负责按 kind 拆开、
 * 调原生、把结果写回对应那行的说明文字。拆成外部脚本是为了 index.html 不继续变长。
 */
(function (root) {
  function bind(dep) {
    var $ = dep.$, acts = dep.acts, db = dep.db, periods = dep.periods;
    var btnC = $('#meCalCourseBtn'), btnE = $('#meCalExamBtn');
    var outC = $('#meCalCourse'), outE = $('#meCalExam');
    var pending = 'course';

    function say(out, txt) { if (out) out.textContent = txt; }

    window.__calDone = function (raw) {
      var r = {};
      try { r = typeof raw === 'string' ? JSON.parse(raw) : (raw || {}); } catch (e) {}
      var kind = r.kind || pending;
      var btn = kind === 'exam' ? btnE : btnC;
      var out = kind === 'exam' ? outE : outC;
      if (btn) { btn.disabled = false; btn.textContent = '写入'; }
      if (r.needPerm) { say(out, '需要「日历」权限，点允许后会自动接着写'); return; }
      if (r.ok) {
        say(out, '已写入 ' + r.count + ' 条到「' + (r.cal || '系统日历') + '」' + (r.removed ? '，替换上次 ' + r.removed + ' 条' : ''));
      } else {
        say(out, r.msg || '没写进去，请检查日历权限');
      }
    };

    function write(kind, btn, out) {
      var Neuq = dep.getNeup && dep.getNeup();
      if (!Neuq || typeof Neuq.createCalendarEvents !== 'function') { say(out, '这个功能只在 App 里能用'); return; }
      var D = db() || {};
      var all = (root.NEUQSched && root.NEUQSched.calendarEvents)
        ? root.NEUQSched.calendarEvents(acts(), D.exams || [], new Date(), (D.base || {}).week1, periods, 30)
        : [];
      var ev = all.filter(function (e) { return e.kind === kind; });
      if (!ev.length) { say(out, kind === 'exam' ? '未来 30 天没有考试' : '未来 30 天没有课程'); return; }
      pending = kind;
      if (btn) { btn.disabled = true; btn.textContent = '写入中…'; }
      say(out, '正在写 ' + ev.length + ' 条…');
      try { Neuq.createCalendarEvents(JSON.stringify({ kind: kind, events: ev })); }
      catch (e) { if (btn) { btn.disabled = false; btn.textContent = '写入'; } say(out, '调用失败：' + e); }
    }

    if (btnC) btnC.onclick = function () { write('course', btnC, outC); };
    if (btnE) btnE.onclick = function () { write('exam', btnE, outE); };
  }
  root.NEUQCalendarUI = { bind: bind };
})(this);

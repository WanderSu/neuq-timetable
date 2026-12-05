/*
 * 东秦课表 · 统一日程模型（纯函数）
 *
 * 课程和考试本来是两套数据：课程按「星期几 + 第几节 + 周次」，考试按「日期 + 时刻」。
 * 判冲突、课表叠加考试、以后做日程提醒都要先把它们换算到同一套坐标，所以换算逻辑
 * 集中在这里，而不是继续散在 index.html 里各写一份。
 *
 * 依赖全部从参数传入（periods 作息表、toMin 解析 "08:00"），不读全局、不碰 DOM，
 * 因此 node --test 可以直接调用。
 */
(function (root, factory) {
  var api = factory();
  if (typeof module === 'object' && module.exports) {
    module.exports = api;
  } else {
    root.NEUQSched = api;
  }
})(this, function () {
  var DAY = 86400000;

  function ymdToDate(s) {
    var a = String(s == null ? '' : s).split('-');
    if (a.length !== 3) return null;
    var y = +a[0], m = +a[1], d = +a[2];
    if (!y || !m || !d) return null;
    return new Date(y, m - 1, d);
  }

  function monday(d) {
    var x = new Date(d.getFullYear(), d.getMonth(), d.getDate());
    var w = (x.getDay() + 6) % 7;
    x.setDate(x.getDate() - w);
    return x;
  }

  /** 某一天属于第几教学周（week1 是第 1 周的周一）。日期不合法返回 0。 */
  function weekOfDate(dateStr, week1Str) {
    var d = ymdToDate(dateStr), w1 = ymdToDate(week1Str);
    if (!d || !w1) return 0;
    return Math.floor((monday(d) - monday(w1)) / (7 * DAY)) + 1;
  }

  /** 分钟 → 第几节；落在课间时归上一节。 */
  function slotOfMin(m, periods, toMin) {
    if (m == null) return 1;
    for (var p = 1; p <= periods.length; p++) {
      var s = toMin(periods[p - 1][0]), e = toMin(periods[p - 1][1]);
      if (m >= s && m < e) return p;
    }
    var r = 1;
    for (var q = 1; q <= periods.length; q++) {
      if (m >= toMin(periods[q - 1][0])) r = q;
    }
    return r;
  }

  /** "08:00-09:35"：一节连堂课的起止时间。 */
  function periodRange(start, span, periods) {
    var last = Math.min(start + (span || 1) - 1, periods.length);
    return periods[start - 1][0] + '-' + periods[last - 1][1];
  }

  /**
   * 某一周的全部安排：课程按周次过滤，考试按日期换算成「星期几 + 起止分钟」。
   * 返回的 exam 带 day / s / e2，和课程的 start / span 是同一套网格坐标。
   */
  function schedule(courses, exams, week, week1, periods, toMin) {
    var out = { courses: [], exams: [] };
    courses = courses || [];
    exams = exams || [];
    for (var i = 0; i < courses.length; i++) {
      var a = courses[i];
      if (a.weeks && a.weeks.indexOf(week) >= 0) out.courses.push(a);
    }
    if (!week1) return out;
    for (var j = 0; j < exams.length; j++) {
      var e = exams[j];
      if (!e || !e.date) continue;
      if (weekOfDate(e.date, week1) !== week) continue;
      var s = toMin(e.start);
      if (s == null) continue;
      var d = ymdToDate(e.date);
      out.exams.push({
        id: e.id, name: e.name, date: e.date, start: e.start, end: e.end,
        room: e.room || '', type: e.type || '',
        day: (d.getDay() === 0 ? 7 : d.getDay()),
        s: s,
        e2: Math.max(toMin(e.end) || 0, s + 1)
      });
    }
    return out;
  }

  /**
   * 时间冲突：考试 vs 课程、考试 vs 考试。
   * 只判断时间是否重叠，不判断是否需要冲突提示（那是页面的事）。
   */
  function conflicts(exams, courses, week1, periods, toMin, overlaps) {
    var out = [];
    exams = exams || [];
    courses = courses || [];
    if (!week1) return out;
    for (var i = 0; i < exams.length; i++) {
      var e = exams[i];
      if (!e || !e.date) continue;
      var es = toMin(e.start);
      if (es == null) continue;
      var ee = Math.max(toMin(e.end) || 0, es + 1);
      var wk = weekOfDate(e.date, week1);
      var d = ymdToDate(e.date);
      var dow = (d.getDay() === 0 ? 7 : d.getDay());
      for (var j = 0; j < courses.length; j++) {
        var a = courses[j];
        if (a.day !== dow || !a.weeks || a.weeks.indexOf(wk) < 0) continue;
        var cs = toMin(periods[a.start - 1][0]);
        var ce = toMin(periods[Math.min(a.start + (a.span || 1) - 1, periods.length) - 1][1]);
        if (overlaps({ s: es, e: ee }, { s: cs, e: ce })) {
          out.push({
            kind: 'course', id: e.id, name: e.name, date: e.date,
            mine: e.start + '-' + (e.end || ''),
            other: a.name + '（' + periodRange(a.start, a.span, periods) + '）'
          });
        }
      }
    }
    for (var p = 0; p < exams.length; p++) {
      for (var q = p + 1; q < exams.length; q++) {
        var A = exams[p], B = exams[q];
        if (!A || !B || A.date !== B.date) continue;
        var as = toMin(A.start), ae = Math.max(toMin(A.end) || 0, as + 1);
        var bs = toMin(B.start), be = Math.max(toMin(B.end) || 0, bs + 1);
        if (as == null || bs == null) continue;
        if (overlaps({ s: as, e: ae }, { s: bs, e: be })) {
          out.push({
            kind: 'exam', id: A.id, name: A.name, date: A.date,
            mine: A.start + '-' + (A.end || ''), other: B.name
          });
        }
      }
    }
    return out;
  }

  /**
   * 课表里考试优先：把与考试同一节次的课块裁到不重叠的那一段。
   * 完全被盖住的课块返回时丢掉，剩下的带上新的起止节次（gs / ge）。
   */
  function trimToExams(blocks, ranges) {
    var out = [];
    blocks = blocks || [];
    ranges = ranges || [];
    for (var i = 0; i < blocks.length; i++) {
      var b = blocks[i];
      var gs = b.start, ge = b.end, skip = false;
      for (var k = 0; k < ranges.length; k++) {
        var x = ranges[k];
        if (x.day !== b.day || b.end < x.s || x.e < b.start) continue;
        if (b.start >= x.s && b.end <= x.e) { skip = true; break; }
        if (b.start < x.s) ge = Math.min(ge, x.s - 1);
        else if (b.end > x.e) gs = Math.max(gs, x.e + 1);
      }
      if (!skip && gs <= ge) out.push({ block: b, gs: gs, ge: ge });
    }
    return out;
  }

  /** "08:00" → 当天毫秒时间戳；格式不对返回 null。 */
  function at(day, hhmm) {
    var m = /^([0-9]{1,2}):([0-9]{2})$/.exec(String(hhmm == null ? '' : hhmm).trim());
    if (!m) return null;
    var h = +m[1], mi = +m[2];
    if (h > 23 || mi > 59) return null;
    return new Date(day.getFullYear(), day.getMonth(), day.getDate(), h, mi).getTime();
  }

  /**
   * 把课表与考试摊平成「一条条具体的系统日历事件」。
   *
   * <p>课程只展开 from 起的 horizonDays 天（默认 30 天）——一学期两百多条会把日历塞满，
   * 也没人翻到第十二周去看。考试同样只看未来这段。
   *
   * @param {Date} today          从哪天开始算（页面传 new Date()）
   * @param {string} week1        第 1 周周一的 "YYYY-MM-DD"
   * @param {Array} periods       作息表 [[起,止],…]
   * @returns {Array<{kind,title,loc,desc,startMs,endMs,alarm}>}
   */
  function calendarEvents(courses, exams, today, week1, periods, horizonDays) {
    var out = [];
    courses = courses || [];
    exams = exams || [];
    periods = periods || [];
    var days = horizonDays == null ? 30 : horizonDays;
    if (!periods.length) return out;
    var t0 = new Date(today.getFullYear(), today.getMonth(), today.getDate()).getTime();
    var t1 = t0 + days * DAY;
    var w1 = week1 ? ymdToDate(week1) : null;

    if (w1) {
      for (var i = 0; i < courses.length; i++) {
        var c = courses[i];
        if (!c || !c.weeks || !c.day) continue;
        var lastSlot = Math.min(c.start + (c.span || 1) - 1, periods.length);
        var pStart = periods[c.start - 1], pEnd = periods[lastSlot - 1];
        if (!pStart || !pEnd) continue;
        for (var k = 0; k < c.weeks.length; k++) {
          var w = c.weeks[k];
          var d = new Date(w1.getTime() + (w - 1) * 7 * DAY + (c.day - 1) * DAY);
          var st = at(d, pStart[0]), en = at(d, pEnd[1]);
          if (st == null || en == null || en <= st) continue;
          if (st < t0 || st > t1) continue;
          out.push({
            kind: 'course',
            title: c.name || '课程',
            loc: c.place || '',
            desc: (c.teacher ? '教师 ' + c.teacher + ' · ' : '') + '第 ' + w + ' 周',
            startMs: st,
            endMs: en,
            alarm: 10
          });
        }
      }
    }

    for (var j = 0; j < exams.length; j++) {
      var e = exams[j];
      if (!e || !e.date) continue;
      var ed = ymdToDate(e.date);
      if (!ed) continue;
      var s2 = at(ed, e.start), e2 = at(ed, e.end);
      if (s2 == null) continue;
      if (e2 == null || e2 <= s2) e2 = s2 + 90 * 60000;
      if (s2 < t0 || s2 > t1) continue;
      out.push({
        kind: 'exam',
        title: (e.name || '考试') + ' 考试',
        loc: e.room || '',
        desc: e.type || '考试',
        startMs: s2,
        endMs: e2,
        alarm: 60
      });
    }

    out.sort(function (a, b) { return a.startMs - b.startMs; });
    return out;
  }

  return {
    calendarEvents: calendarEvents,
    trimToExams: trimToExams,
    ymdToDate: ymdToDate,
    monday: monday,
    weekOfDate: weekOfDate,
    slotOfMin: slotOfMin,
    periodRange: periodRange,
    schedule: schedule,
    conflicts: conflicts
  };
});

const test = require('node:test');
const assert = require('node:assert');
const S = require('../../android/assets/js/schedule.js');
const { toMinutes, overlapsMinutes } = require('../../android/assets/js/core.js');

const PERIODS = [
  ['08:00', '08:45'], ['08:50', '09:35'], ['10:05', '10:50'], ['10:55', '11:40'],
  ['14:00', '14:45'], ['14:50', '15:35'], ['16:05', '16:50'], ['16:55', '17:40'],
  ['18:40', '19:25'], ['19:30', '20:15'], ['20:25', '21:10'], ['21:15', '22:00']
];
const WEEK1 = '2026-09-07'; // 周一

test('weekOfDate：以 week1 为第 1 周的周一', () => {
  assert.equal(S.weekOfDate('2026-09-07', WEEK1), 1);
  assert.equal(S.weekOfDate('2026-09-13', WEEK1), 1);
  assert.equal(S.weekOfDate('2026-09-14', WEEK1), 2);
  assert.equal(S.weekOfDate('2026-12-15', WEEK1), 15);
  assert.equal(S.weekOfDate('bad', WEEK1), 0);
});

test('schedule：考试换算成星期与分钟，课程按周次过滤', () => {
  const courses = [
    { name: 'A', day: 2, start: 1, span: 2, weeks: [15, 16] },
    { name: 'B', day: 3, start: 1, span: 2, weeks: [3] }
  ];
  const exams = [{ id: 'e1', name: '高数', date: '2026-12-15', start: '09:00', end: '11:00', room: '工学馆A301', type: '期末考试' }];
  const r = S.schedule(courses, exams, 15, WEEK1, PERIODS, toMinutes);
  assert.equal(r.courses.length, 1);
  assert.equal(r.courses[0].name, 'A');
  assert.equal(r.exams.length, 1);
  assert.equal(r.exams[0].day, 2);
  assert.equal(r.exams[0].s, 540);
  assert.equal(r.exams[0].e2, 660);
  assert.equal(r.exams[0].room, '工学馆A301');   // 课表考试块要显示教室与类型
  assert.equal(r.exams[0].type, '期末考试');
});

test('conflicts：考试与课程重叠才算，首尾相接不算', () => {
  const courses = [
    { name: '程序设计', day: 2, start: 1, span: 2, weeks: [15] },      // 08:00-09:35
    { name: '线代', day: 2, start: 3, span: 2, weeks: [15] }            // 10:05-11:40
  ];
  const exams = [{ id: 'e1', name: '高数', date: '2026-12-15', start: '09:35', end: '11:35' }];
  const cf = S.conflicts(exams, courses, WEEK1, PERIODS, toMinutes, overlapsMinutes);
  assert.equal(cf.length, 1);
  assert.equal(cf[0].kind, 'course');
  assert.match(cf[0].other, /线代/);
});

test('conflicts：两场考试同一天时间重叠', () => {
  const exams = [
    { id: 'a', name: 'A', date: '2026-12-20', start: '09:00', end: '11:00' },
    { id: 'b', name: 'B', date: '2026-12-20', start: '10:00', end: '12:00' }
  ];
  const cf = S.conflicts(exams, [], WEEK1, PERIODS, toMinutes, overlapsMinutes);
  assert.equal(cf.length, 1);
  assert.equal(cf[0].kind, 'exam');
});

test('trimToExams：被考试完全覆盖的课块丢弃，部分覆盖的裁到剩余节次', () => {
  const blocks = [
    { name: 'X', day: 2, start: 1, end: 2 },
    { name: 'Y', day: 2, start: 3, end: 4 },
    { name: 'Z', day: 3, start: 1, end: 2 }
  ];
  const ranges = [{ day: 2, s: 2, e: 3 }];
  const out = S.trimToExams(blocks, ranges);
  assert.equal(out.length, 3);
  assert.equal(out[0].block.name, 'X');
  assert.equal(out[0].ge, 1);   // 1-2 被裁到只剩第 1 节
  assert.equal(out[1].block.name, 'Y');
  assert.equal(out[1].gs, 4);   // 3-4 被裁到只剩第 4 节
  assert.equal(out[2].block.name, 'Z');

  // 完全落在考试区间内的课块直接不画
  const covered = S.trimToExams([{ name: 'W', day: 2, start: 2, end: 3 }], ranges);
  assert.equal(covered.length, 0);
});

/* ---------- calendarEvents：把课表摊平成系统日历事件 ---------- */

test('calendarEvents：课程按周次展开，超出范围的不写', () => {
  const today = new Date(2026, 9, 19); // 2026-10-19 周一，第 7 周
  const courses = [{ name: '高数', code: 'M1', day: 2, start: 2, span: 3, weeks: [7, 8, 9, 10, 11, 12], place: 'A203', teacher: '张' }];
  const out = S.calendarEvents(courses, [], today, WEEK1, PERIODS, 30);
  assert.equal(out.length, 5); // 第 11 周 11-17 在内，第 12 周 11-24 已超出 30 天
  assert.equal(out[0].kind, 'course');
  assert.equal(out[0].title, '高数');
  assert.equal(out[0].loc, 'A203');
  assert.equal(out[0].alarm, 10);
  const d0 = new Date(out[0].startMs);
  assert.equal(d0.getMonth(), 9);
  assert.equal(d0.getDate(), 20); // 周二
  assert.equal(d0.getHours(), 8);
  assert.equal(d0.getMinutes(), 50); // 第 2 节开始
  const e0 = new Date(out[0].endMs);
  assert.equal(e0.getHours(), 11);
  assert.equal(e0.getMinutes(), 40); // 2-4 三节连上
});

test('calendarEvents：考试带 60 分钟提醒，缺结束时间补 90 分钟', () => {
  const today = new Date(2026, 9, 19);
  const exams = [
    { name: '高数期末', date: '2026-11-05', start: '14:00', end: '15:35', room: 'B101', type: '闭卷' },
    { name: '随堂', date: '2026-11-06', start: '10:00', room: 'C2', type: '随堂' }
  ];
  const out = S.calendarEvents([], exams, today, WEEK1, PERIODS, 30);
  const ex = out.filter(x => x.kind === 'exam');
  assert.equal(ex.length, 2);
  assert.equal(ex[0].alarm, 60);
  assert.equal(ex[0].loc, 'B101');
  assert.equal(ex[0].title, '高数期末 考试');
  assert.equal((ex[1].endMs - ex[1].startMs) / 60000, 90);
});

test('calendarEvents：结果按开始时间排序', () => {
  const today = new Date(2026, 9, 19);
  const courses = [
    { name: '晚课', day: 5, start: 9, span: 2, weeks: [7] },
    { name: '早课', day: 1, start: 1, span: 2, weeks: [8] }
  ];
  const out = S.calendarEvents(courses, [], today, WEEK1, PERIODS, 30);
  assert.equal(out.length, 2);
  assert.ok(out[0].startMs < out[1].startMs);
  assert.equal(out[0].title, '晚课'); // 10-23 周五 18:40，早于 10-26 周一
});

test('calendarEvents：没有 week1 或作息表时返回空', () => {
  const today = new Date(2026, 9, 19);
  const c = [{ name: 'X', day: 1, start: 1, span: 2, weeks: [7] }];
  assert.deepEqual(S.calendarEvents(c, [], today, '', PERIODS, 30), []);
  assert.deepEqual(S.calendarEvents(c, [], today, WEEK1, [], 30), []);
});

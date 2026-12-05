const test = require('node:test');
const assert = require('node:assert/strict');
const snap = require('./fixtures/widget-snapshot.json');

/**
 * 这张表复刻的是 WidgetData.java 的读取规则，不是「猜字段」：
 * weekNo 先 days[0].w 再回落 root.week；todayIndex 严格比较 date 字符串；
 * pending 用 e > now；ExamWidget 取「开始时间不早于现在」的最近一场。
 * 规则改了这里的断言也失效，所以它和契约文档必须成对维护。
 */

const HHMM = /^\d{1,2}:\d{2}$/;
const YMD = /^\d{4}-\d{2}-\d{2}$/;

function toMin(value) {
  const m = /^([0-9]{1,2}):([0-9]{2})$/.exec(String(value == null ? '' : value).trim());
  return m ? Number(m[1]) * 60 + Number(m[2]) : 0; // WidgetData.minutes() 解析失败按 0
}

function weekNo(s) {
  const d = s.days && s.days[0];
  const w = d ? Number(d.w) || 0 : 0;
  return w || Number(s.week) || 0;
}

function todayIndex(s, today) {
  if (!Array.isArray(s.days)) return -1;
  return s.days.findIndex((d) => d && d.date === today);
}

function itemsOf(s, i) {
  const d = s.days && s.days[i];
  return d && Array.isArray(d.items) ? d.items : [];
}

function pending(items, nowMin) {
  return items.filter((it) => toMin(it.e) > nowMin);
}

function nearestExam(s, nowMs) {
  if (!Array.isArray(s.exams) || s.exams.length === 0) return null;
  let best = Infinity;
  let pick = null;
  for (const e of s.exams) {
    if (!e || typeof e.date !== 'string' || e.date.length === 0) continue;
    const start = typeof e.start === 'string' && e.start.length ? e.start : '08:00';
    const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(e.date);
    const t = /^([0-9]{1,2}):([0-9]{2})$/.exec(start);
    if (!m || !t) continue;
    const at = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]), Number(t[1]), Number(t[2])).getTime();
    if (at < nowMs) continue;
    if (at < best) { best = at; pick = e; }
  }
  return pick;
}

const clone = () => JSON.parse(JSON.stringify(snap));

test('契约：根字段类型齐全（含 total / sid 两个保留字段）', () => {
  assert.equal(typeof snap.week, 'number');
  assert.equal(typeof snap.total, 'number');
  assert.equal(typeof snap.sem, 'string');
  assert.equal(typeof snap.sid, 'string');
  assert.ok(Array.isArray(snap.days));
  assert.ok(Array.isArray(snap.exams));
});

test('契约：days 固定 14 项、从周一开始、日期连续、w 与根 week 一致', () => {
  assert.equal(snap.days.length, 14);
  assert.match(snap.days[0].date, YMD);
  assert.equal(snap.days[0].date, '2025-12-01'); // 周一
  for (let i = 1; i < snap.days.length; i++) {
    const prev = new Date(snap.days[i - 1].date + 'T00:00:00');
    const cur = new Date(snap.days[i].date + 'T00:00:00');
    assert.equal((cur - prev) / 86400000, 1, `days[${i}] 日期不连续`);
  }
  assert.equal(snap.days[0].w, snap.week);
  assert.equal(snap.days[7].w, snap.week + 1);
});

test('契约：items 字段齐全、HH:mm 格式、按 s 升序', () => {
  for (const d of snap.days) {
    assert.ok(Array.isArray(d.items), `${d.date} items 必须是数组`);
    let last = -1;
    for (const it of d.items) {
      assert.match(it.s, HHMM);
      assert.match(it.e, HHMM);
      assert.equal(typeof it.name, 'string');
      assert.equal(typeof it.room, 'string');
      assert.equal(typeof it.teacher, 'string');
      const at = toMin(it.s);
      assert.ok(at >= last, `${d.date} items 未按 s 升序`);
      last = at;
    }
  }
});

test('契约：exams 字段齐全且按 date+start 升序', () => {
  let last = '';
  for (const e of snap.exams) {
    assert.equal(typeof e.name, 'string');
    assert.match(e.date, YMD);
    assert.match(e.start, HHMM);
    assert.match(e.end, HHMM);
    assert.equal(typeof e.room, 'string');
    const key = e.date + ' ' + e.start;
    assert.ok(key >= last, 'exams 未按 date+start 升序');
    last = key;
  }
});

test('消费者：weekNo 优先 days[0].w，缺失回落 root.week，再缺为 0', () => {
  assert.equal(weekNo(snap), 12);
  const a = clone(); delete a.days[0].w;
  assert.equal(weekNo(a), 12);
  const b = clone(); delete b.days[0].w; delete b.week;
  assert.equal(weekNo(b), 0);
});

test('消费者：今日列表只留未结束的课（进行中的课仍在）', () => {
  const i = todayIndex(snap, '2025-12-01');
  assert.equal(i, 0);
  const now = 8 * 60 + 30; // 08:30
  const list = pending(itemsOf(snap, i), now);
  assert.deepEqual(list.map((x) => x.name), ['高等数学(上)', '大学英语']);
  // notifications：07:00–07:45 的晨读已结束，被过滤
  assert.ok(!list.some((x) => x.name === '晨读'));
});

test('消费者：缺失 e 的条目按 0 处理，今日列表被过滤、不抛异常', () => {
  const s = clone();
  delete s.days[0].items[1].e; // 高数
  const list = pending(itemsOf(s, 0), 8 * 60 + 30);
  assert.deepEqual(list.map((x) => x.name), ['大学英语']);
});

test('消费者：日期格式坏掉时 todayIndex=-1，组件走空态而不崩溃', () => {
  const s = clone();
  s.days[0].date = '2025/12/01';
  assert.equal(todayIndex(s, '2025-12-01'), -1);
});

test('消费者：周日（days[6]）的「明天」能拿到下周周一（days[7]）', () => {
  const s = clone();
  const i = todayIndex(s, '2025-12-07');
  assert.equal(i, 6);
  const tomorrow = i < 0 ? [] : itemsOf(s, i + 1);
  assert.deepEqual(tomorrow.map((x) => x.name), ['数据结构']);
});

test('消费者：考试取「开始时间不早于现在」的最近一场', () => {
  const now = new Date(2025, 11, 1, 8, 30).getTime();
  const pick = nearestExam(snap, now);
  assert.equal(pick.name, '大学物理');
  const after = new Date(2025, 11, 21, 0, 0).getTime();
  assert.equal(nearestExam(snap, after).name, '线性代数');
  assert.equal(nearestExam(snap, new Date(2025, 11, 25, 0, 0).getTime()), null);
});

test('缺失默认：删 days 即视为无数据（valid=false 的等价条件）', () => {
  const s = clone();
  delete s.days;
  assert.equal(s.days === undefined || s.days === null || s.days.length === 0, true);
  assert.equal(todayIndex(s, '2025-12-01'), -1);
});

test('缺失默认：删 exams 走无考试占位', () => {
  const s = clone();
  delete s.exams;
  assert.equal(nearestExam(s, Date.now()), null);
});

const test = require('node:test');
const assert = require('node:assert/strict');
const { mergeBlocks, ownerTag, toMinutes, overlapsMinutes, targetGpa } = require('../../android/assets/js/core.js');

/** 造一条课：默认周一下午第一节、单周内、正常上课 */
function mk(over) {
  return Object.assign({
    name: '高等数学', code: 'MATH101', teacher: '张老师', place: '综合楼302',
    campus: '本部', day: 1, start: 1, span: 1, weeks: [1, 2, 3], cancelled: false,
  }, over || {});
}

test('连续两节同一门课合并成一块，只提醒一次', () => {
  const out = mergeBlocks([mk({ start: 1 }), mk({ start: 2 })]);
  assert.equal(out.length, 1);
  assert.equal(out[0].start, 1);
  assert.equal(out[0].end, 2);
  assert.equal(out[0].parts.length, 2);
});

test('连续两节不同课程分开，各提醒一次', () => {
  const out = mergeBlocks([mk({ start: 1 }), mk({ start: 2, name: '大学物理', code: 'PHYS101', teacher: '李老师' })]);
  assert.equal(out.length, 2);
});

test('同一门课不连续（第 1、3 节）不合并', () => {
  const out = mergeBlocks([mk({ start: 1 }), mk({ start: 3 })]);
  assert.equal(out.length, 2);
});

test('跨天不合并', () => {
  const out = mergeBlocks([mk({ start: 1, day: 1 }), mk({ start: 1, day: 2 })]);
  assert.equal(out.length, 2);
});

test('周次不同不合并（单双周拆课不能并成一条提醒）', () => {
  const out = mergeBlocks([mk({ start: 1, weeks: [1, 2] }), mk({ start: 2, weeks: [3, 4] })]);
  assert.equal(out.length, 2);
});

test('已停课的相邻课不并入正常课', () => {
  const out = mergeBlocks([mk({ start: 1 }), mk({ start: 2, cancelled: true })]);
  assert.equal(out.length, 2);
});

test('教室不同不合并（换了教室就不是同一节连堂）', () => {
  const out = mergeBlocks([mk({ start: 1 }), mk({ start: 2, place: '工学馆101' })]);
  assert.equal(out.length, 2);
});

test('span>1 的块与下一节首尾相接时继续合并', () => {
  const out = mergeBlocks([mk({ start: 1, span: 2 }), mk({ start: 3 })]);
  assert.equal(out.length, 1);
  assert.equal(out[0].end, 3);
});

test('空课表返回空数组', () => {
  assert.deepEqual(mergeBlocks([]), []);
  assert.deepEqual(mergeBlocks(null), []);
});

test('ownerTag：同一学号稳定，不同学号不同', () => {
  assert.equal(ownerTag('2026112345'), ownerTag('2026112345'));
  assert.notEqual(ownerTag('2026112345'), ownerTag('2026112346'));
  assert.equal(ownerTag(''), '');
});

test('toMinutes：合法与非法格式', () => {
  assert.equal(toMinutes('09:05'), 545);
  assert.equal(toMinutes('8:00'), 480);
  assert.equal(toMinutes('9:5'), null);
  assert.equal(toMinutes(''), null);
});

test('overlapsMinutes：半开区间，首尾相接不算冲突', () => {
  const a = { s: toMinutes('08:00'), e: toMinutes('09:35') };
  assert.equal(overlapsMinutes(a, { s: toMinutes('09:00'), e: toMinutes('11:00') }), true);
  assert.equal(overlapsMinutes(a, { s: toMinutes('09:35'), e: toMinutes('11:35') }), false);
  assert.equal(overlapsMinutes(a, { s: toMinutes('10:05'), e: toMinutes('11:40') }), false);
  assert.equal(overlapsMinutes(null, a), false);
});

test('targetGpa：剩余学分需要多少绩点', () => {
  const r = targetGpa(41, 3.76 * 41, 20, 3.8, 5);
  assert.ok(Math.abs(r.need - 3.882) < 0.01);
  assert.equal(r.reachable, true);
  assert.ok(r.raise);
});

test('targetGpa：目标高到不可能时给出上限', () => {
  const r = targetGpa(41, 3.76 * 41, 20, 4.5, 5);
  assert.equal(r.reachable, false);
  assert.ok(Math.abs(r.ceiling - 4.166) < 0.01);
});

test('targetGpa：已经高于目标时不需要拉分', () => {
  const r = targetGpa(41, 3.9 * 41, 10, 3.6, 5);
  assert.equal(r.raise, false);
});

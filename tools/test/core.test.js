const test = require('node:test');
const assert = require('node:assert/strict');
const { mergeBlocks } = require('../../android/assets/js/core.js');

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

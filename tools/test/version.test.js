const test = require('node:test');
const assert = require('node:assert/strict');
const { parseVer, cmpVer, isBetaVer, isNewFramework } = require('../../android/assets/js/core.js');

/* 这组用例守的是「新测试版能被老测试版发现」：
   旧实现只记 pre=true/false，6.4.2-beta2 与 6.4.2-beta1 被判为相等，
   检查更新永远回「已是最新」，发版等于白发。 */

test('同号 beta 之间比较序号：beta2 比 beta1 新', () => {
  assert.equal(cmpVer('6.4.2-beta2', '6.4.2-beta1'), 1);
  assert.equal(cmpVer('6.4.2-beta1', '6.4.2-beta2'), -1);
});

test('beta 序号按数值比，不是按字符串比', () => {
  assert.equal(cmpVer('6.4.2-beta10', '6.4.2-beta9'), 1);
  assert.equal(cmpVer('6.4.2-beta2', '6.4.2-beta2'), 0);
});

test('正式版高于同号任何预发布', () => {
  assert.equal(cmpVer('6.4.2', '6.4.2-beta2'), 1);
  assert.equal(cmpVer('6.4.2-beta2', '6.4.2'), -1);
  assert.equal(cmpVer('6.4.2-rc1', '6.4.2-beta3'), 1);
  assert.equal(cmpVer('6.4.2-beta1', '6.4.2-alpha1'), 1);
});

test('三段数字优先于预发布档位', () => {
  assert.equal(cmpVer('6.4.1', '6.4.2-beta1'), -1);
  assert.equal(cmpVer('6.5.0-beta1', '6.4.2'), 1);
  assert.equal(cmpVer('6.4.2', '6.4.2'), 0);
});

test('v 前缀与大小写都能吃', () => {
  assert.equal(cmpVer('v6.4.2-beta2', 'V6.4.2-beta1'), 1);
  assert.equal(cmpVer('v6.4.2', '6.4.2'), 0);
});

test('预发布没写序号按 0 算', () => {
  assert.equal(cmpVer('6.4.2-beta', '6.4.2-beta0'), 0);
  assert.equal(cmpVer('6.4.2-beta', '6.4.2-beta1'), -1);
});

test('脏版本号不会显得更新', () => {
  assert.equal(cmpVer('', '6.4.2'), -1);
  assert.equal(cmpVer(null, '6.4.2-beta1'), -1);
  assert.equal(cmpVer('abc', '0.0.0'), 0);
  assert.equal(cmpVer('6.4.2', 'abc'), 1);
});

test('parseVer 拆出数字段与预发布档位', () => {
  const a = parseVer('v6.4.2-beta2');
  assert.deepEqual(a.nums.slice(0, 3), [6, 4, 2]);
  assert.equal(a.pre, 'beta');
  assert.equal(a.preNum, 2);
  assert.equal(a.rank, 1);

  const stable = parseVer('6.4.2');
  assert.equal(stable.pre, '');
  assert.equal(stable.rank, 3);

  const dirty = parseVer('not-a-version');
  assert.deepEqual(dirty.nums.slice(0, 3), [0, 0, 0]);
});

test('isBetaVer 认得预发布标记', () => {
  assert.equal(isBetaVer('6.4.2-beta2'), true);
  assert.equal(isBetaVer('6.4.2-rc1'), true);
  assert.equal(isBetaVer('6.4.2'), false);
  assert.equal(isBetaVer(''), false);
  assert.equal(isBetaVer(null), false);
});

/* 6.5.1 是旧框架最后一版；它之后的任何版本都来自原生重构，数据不兼容，
   更新提示必须单独说明。6.5.1 自己与更早版本不算新框架。 */
test('只有 6.5.1 之后的版本才算新框架', () => {
  assert.equal(isNewFramework('6.5.1'), false);
  assert.equal(isNewFramework('v6.5.1'), false);
  assert.equal(isNewFramework('6.5.1-beta6'), false);
  assert.equal(isNewFramework('6.5.0'), false);
  assert.equal(isNewFramework('6.5.2'), true);
  assert.equal(isNewFramework('v7.0.0'), true);
  assert.equal(isNewFramework('7.0.0-beta1'), true);
  assert.equal(isNewFramework(''), false);
  assert.equal(isNewFramework(null), false);
});

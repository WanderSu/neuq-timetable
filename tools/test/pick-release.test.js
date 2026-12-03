const test = require('node:test');
const assert = require('node:assert/strict');
const { pickRelease } = require('../../android/assets/js/core.js');

/* pickRelease 是「检查更新」的分流核心。这组用例守两件事：
   1. 正式通道不会被预发布污染；
   2. 测试通道在预发布被整批删掉后（测试版合并进正式版就是这么做的），
      装过测试版的人仍然能被提示升级到更新的正式版。 */

function rel(tag, opts) {
  const o = opts || {};
  return {
    tag_name: tag,
    prerelease: !!o.pre,
    draft: !!o.draft,
    assets: o.noApk ? [] : [{ name: 'app-release.apk', size: 1234, browser_download_url: 'https://example.invalid/' + tag + '.apk' }],
  };
}

test('正式通道忽略预发布', () => {
  const list = [rel('6.5.0', { }), rel('6.5.1-beta1', { pre: true })];
  const r = pickRelease(list, 'stable', '6.4.0');
  assert.equal(r.cand.tag, '6.5.0');
  assert.equal(r.dir, 1);
});

test('测试通道：有更新的预发布时优先预发布', () => {
  const list = [rel('6.5.0'), rel('6.5.1-beta1', { pre: true })];
  const r = pickRelease(list, 'beta', '6.5.0');
  assert.equal(r.cand.tag, '6.5.1-beta1');
  assert.equal(r.dir, 1);
});

test('测试通道：预发布全删掉后仍能拿到更新的正式版', () => {
  const list = [rel('6.5.0'), rel('6.4.0')];
  const r = pickRelease(list, 'beta', '6.5.0-beta4');
  assert.equal(r.cand.tag, '6.5.0');
  assert.equal(r.dir, 1);
});

test('测试通道：没有预发布也没有更新时不会假报更新', () => {
  const list = [rel('6.5.0')];
  const r = pickRelease(list, 'beta', '6.5.0');
  assert.equal(r.cand.tag, '6.5.0');
  assert.equal(r.dir, 0);
});

test('预发布序号按数值排序（beta10 比 beta9 新）', () => {
  const list = [rel('6.5.1-beta9', { pre: true }), rel('6.5.1-beta10', { pre: true })];
  const r = pickRelease(list, 'beta', '6.5.0');
  assert.equal(r.cand.tag, '6.5.1-beta10');
});

test('草稿与没有 tag 的条目被跳过', () => {
  const list = [rel('6.6.0', { draft: true }), { name: 'no tag' }, rel('6.5.0')];
  assert.equal(pickRelease(list, 'stable', '6.4.0').cand.tag, '6.5.0');
});

test('没有发布时返回 no-release 而不是 null 崩溃', () => {
  assert.deepEqual(pickRelease([], 'beta', '6.5.0'), { cand: null, dir: 0, reason: 'no-release' });
  assert.deepEqual(pickRelease(null, 'stable', '6.5.0'), { cand: null, dir: 0, reason: 'no-release' });
  assert.deepEqual(pickRelease([rel('6.6.0', { draft: true })], 'stable', '6.5.0'),
    { cand: null, dir: 0, reason: 'no-release' });
});

test('发布没有 APK 资产时仍然选中，由页面提示去 Release 下载', () => {
  const r = pickRelease([rel('6.6.0', { noApk: true })], 'stable', '6.5.0');
  assert.equal(r.cand.tag, '6.6.0');
  assert.equal(r.cand.apk, null);
  assert.equal(r.dir, 1);
});

test('v 前缀与 beta 标签都能识别通道', () => {
  const list = [rel('v6.6.0-beta1')];
  const r = pickRelease(list, 'stable', '6.5.0');
  assert.equal(r.reason, 'no-release');
  assert.equal(pickRelease(list, 'beta', '6.5.0').cand.tag, '6.6.0-beta1');
});

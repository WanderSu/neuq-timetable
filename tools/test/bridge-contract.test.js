const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { BRIDGE_METHODS } = require('../../android/assets/js/core.js');

const JAVA = path.join(__dirname, '../../android/java/com/neuq/tt/Bridge.java');
const CONTRACT = path.join(__dirname, '../../android/java/com/neuq/tt/BridgeContract.java');

/** Bridge.java 上真正挂了 @JavascriptInterface 的方法名 */
function bridgeMethods() {
  const src = fs.readFileSync(JAVA, 'utf8');
  const out = [];
  const re = /@JavascriptInterface\s*\n\s*public\s+[\w<>\[\]\.]+\s+(\w+)\s*\(/g;
  let m;
  while ((m = re.exec(src))) out.push(m[1]);
  return out;
}

/** BridgeContract.METHODS 里的字符串清单 */
function contractMethods() {
  const src = fs.readFileSync(CONTRACT, 'utf8');
  const start = src.indexOf('METHODS = {');
  const end = src.indexOf('};', start);
  const body = src.slice(start, end);
  const out = [];
  const re = /"(\w+)"/g;
  let m;
  while ((m = re.exec(body))) out.push(m[1]);
  return out;
}

const uniq = (a) => [...new Set(a)].sort();

test('JS 侧的桥方法清单与 Bridge.java 的注解方法一致', () => {
  assert.deepEqual(uniq(BRIDGE_METHODS), uniq(bridgeMethods()));
});

test('Java 侧契约清单与 Bridge.java 的注解方法一致', () => {
  assert.deepEqual(uniq(contractMethods()), uniq(bridgeMethods()));
});

test('清单本身没有重复项', () => {
  /* Bridge.java 里同名方法是合法重载（shareScreenshot 有 String 与 byte[] 两个版本），
     所以这里只校验「清单」不重复，重载由 Java 侧的 Set 去重后比对。 */
  assert.equal(BRIDGE_METHODS.length, new Set(BRIDGE_METHODS).size);
  const c = contractMethods();
  assert.equal(c.length, new Set(c).size);
});

test('桥方法数量在合理区间（防止解析失配把测试变成空转）', () => {
  const b = bridgeMethods();
  assert.ok(b.length >= 30, `只解析到 ${b.length} 个桥方法，正则可能没对上源码格式`);
  assert.ok(b.length <= 80, `解析到 ${b.length} 个桥方法，可能有重复计数`);
});

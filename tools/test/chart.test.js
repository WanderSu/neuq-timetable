const test = require('node:test');
const assert = require('node:assert');
const C = require('../../android/assets/js/chart.js');

test('trendSVG：少于两个学期不画', () => {
  assert.equal(C.trendSVG([{ t: '25-26 第1学期', v: 3.2 }], 5, s => s), '');
});

test('trendSVG：两个学期画出折线、点与数值', () => {
  const svg = C.trendSVG([{ t: '25-26 第1学期', v: 3.2 }, { t: '25-26 第2学期', v: 3.88 }], 5, s => s);
  assert.match(svg, /class="trend-line"/);
  assert.match(svg, /3\.20/);
  assert.match(svg, /3\.88/);
  assert.match(svg, /viewBox="0 0 300 100"/);
});

test('trendSVG：全部缺值时不产出折线', () => {
  const svg = C.trendSVG([{ t: 'a', v: null }, { t: 'b', v: null }], 5, s => s);
  assert.ok(!svg.includes('trend-line') || svg.includes('d=""'));
});

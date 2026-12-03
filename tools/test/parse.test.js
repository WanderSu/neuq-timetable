const test = require('node:test');
const assert = require('node:assert');
const P = require('../../android/assets/js/parse.js');

/* ---- 课表：教务用 new TaskActivity(...) 拼出每个课次 ---- */
const GRID_HTML = `
<script>
var courseName = '高等数学(上)';
var teachers = [{name:"王立新",id:"1001"}];
var actTeachers = [{name:"王立新"}];
new TaskActivity("高等数学(上)", +"(MATH101)", "A301(学校本部)", "1111111111111111111111",
   index = 0*unitCount+0, index = 0*unitCount+1);
</script>`;

/* ---- 网格 title：课程(代码) (教师) / (周次,教室(校区)) ---- */
const TITLE_HTML = `<div title="数据结构(202301) (刘芳)
(3-14,信息楼机房3(新校区))"></div>`;

test('parseGrid：课程名/代码/教室/校区/星期/节次/周次', () => {
  const acts = P.parseGrid(GRID_HTML);
  assert.equal(acts.length, 1);
  const a = acts[0];
  assert.equal(a.name, '高等数学(上)');
  assert.equal(a.code, 'MATH101');
  assert.equal(a.place, 'A301');
  assert.equal(a.campus, '学校本部');
  assert.equal(a.day, 1);
  assert.equal(a.start, 1);
  assert.equal(a.span, 2);
  assert.deepEqual(a.weeks.slice(0, 3), [1, 2, 3]);
  assert.equal(a.teacher, '王立新');
});

test('parseGrid：同一天两个 index 合成 span=2，星期按 0 基 +1', () => {
  const html = GRID_HTML.replace(/index = 0\*unitCount\+0, index = 0\*unitCount\+1/,
    'index = 3*unitCount+4, index = 3*unitCount+5');
  const a = P.parseGrid(html)[0];
  assert.equal(a.day, 4);
  assert.equal(a.start, 5);
  assert.equal(a.span, 2);
});

test('parseGrid：没有 index 或没有周次的记录不产出', () => {
  assert.equal(P.parseGrid(`<script>var courseName='X';new TaskActivity("X")</script>`).length, 0);
});

test('parseTitleDetails：从 title 里取代码、教师、周次、教室与校区', () => {
  const d = P.parseTitleDetails(TITLE_HTML);
  assert.equal(d.length, 1);
  assert.equal(d[0].code, '202301');
  assert.equal(d[0].teacher, '刘芳');
  assert.equal(d[0].place, '信息楼机房3');
  assert.equal(d[0].campus, '新校区');
  assert.deepEqual(d[0].weeks, [3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14]);
});

test('parseWeeks：区间、单双周与逗号列表', () => {
  assert.deepEqual(P.parseWeeks('1-4'), [1, 2, 3, 4]);
  assert.deepEqual(P.parseWeeks('2-8双'), [2, 4, 6, 8]);
  assert.deepEqual(P.parseWeeks('3-9单'), [3, 5, 7, 9]);
  assert.deepEqual(P.parseWeeks('1,3,5'), [1, 3, 5]);
  assert.deepEqual(P.parseWeeks(''), []);
});

test('decodeEnt / stripHtml：实体与标签', () => {
  assert.equal(P.decodeEnt('A&amp;B&nbsp;C'), 'A&B C');
  assert.equal(P.stripHtml('<b> 高数 </b>\n期终'), '高数 期终');
});

/* ---- 考试表 ---- */
const EXAM_HTML = `<table><thead><tr><td>课程名称</td><td>考试日期</td><td>考试时间</td></tr></thead><tbody>
<tr><td>MATH101</td><td>高等数学(上)</td><td>期末考试</td><td>2026-12-15</td>
<td>09:00~11:00</td><td>A301</td><td>12</td><td>正常</td><td></td></tr>
<tr><td>PHYS101</td><td>大学物理(上)</td><td>期末考试</td><td>2026-12-18</td>
<td>14：00-16：00</td><td>地点未安排</td><td></td><td>正常</td><td></td></tr>
</tbody></table>`;

test('parseExamTable：日期、时段、教室、未安排地点', () => {
  const list = P.parseExamTable(EXAM_HTML);
  assert.equal(list.length, 2);
  assert.equal(list[0].date, '2026-12-15');
  assert.equal(list[0].start, '09:00');
  assert.equal(list[0].end, '11:00');
  assert.equal(list[0].room, 'A301');
  assert.equal(list[1].room, '');
  assert.equal(list[1].start, '14:00');  // 全角冒号也要能认
});

test('parseExamTable：找不到考试表就返回空', () => {
  assert.equal(P.parseExamTable('<table><tr><td>成绩</td></tr></table>').length, 0);
});

test('parseExamBatches：select 里的批次 id 与名称', () => {
  const html = `<select name="examBatch.id"><option value="b1">2026-2027学年 期末</option>
<option value="b2">2025-2026学年 期末</option></select>`;
  const b = P.parseExamBatches(html);
  assert.equal(b.length, 2);
  assert.equal(b[0].id, 'b1');
  assert.equal(b[1].name, '2025-2026学年 期末');
});

/* ---- 空教室 ---- */
const ROOM_HTML = `<tbody>
<tr><td>1</td><td>A301</td><td>工学馆</td><td>学校本部</td><td>普通教室</td><td>60</td></tr>
<tr><td>2</td><td>腾讯会议</td><td>线上</td><td>学校本部</td><td>平台</td><td>0</td></tr>
<tr><td>3</td><td>篮球场</td><td>体育场</td><td>学校本部</td><td>户外</td><td>0</td></tr>
</tbody>`;

test('parseRoomRows：过滤线上平台与户外场地', () => {
  const rows = P.parseRoomRows(ROOM_HTML);
  assert.equal(rows.length, 1);
  assert.deepEqual(rows[0], { name: 'A301', building: '工学馆', campus: '学校本部', type: '普通教室', cap: 60 });
});

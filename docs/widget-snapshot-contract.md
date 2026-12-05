# 桌面组件快照契约（迁移期冻结）

四个桌面组件（今日 / 今明两天 / 周课表 / 考试倒计时）不读业务库，只读一份快照。重构期间**这份格式冻结**，直到组件自身完成迁移。本文以 `index.html:4148` 的 `snapshot()`（生产端）与 `WidgetData.java`、四个 Widget、两个 Service（消费端）的实际读取为准，不是按字段名猜的。

## 1. 存储位置

| 项 | 值 |
| --- | --- |
| SharedPreferences 文件 | `neuq_widget`（`WidgetData.P`） |
| 唯一键 | `data`（字符串，整段 JSON） |
| 写入方 | 旧版：H5 `snapshot()` → `Neuq.updateWidget(JSON.stringify(sn))`；新版：`WidgetSnapshotWriter` 写同一份 |
| 读取方 | `WidgetData.load()`（`WidgetData.java:27`） |

## 2. 完整 JSON 结构

```json
{
  "week": 12,
  "total": 18,
  "sem": "2025-2026-1",
  "sid": "2023110101",
  "days": [
    { "date": "2025-12-01", "w": 12, "items": [
      { "s": "08:00", "e": "08:45", "name": "高等数学(上)", "room": "A301", "teacher": "王立新" }
    ]},
    { "date": "2025-12-02", "w": 12, "items": [] },
    "… 共 14 项，days[0..6] 本周，days[7..13] 下周 …"
  ],
  "exams": [
    { "name": "大学物理", "date": "2025-12-20", "start": "09:00", "end": "11:00", "room": "B205" }
  ]
}
```

生产端事实：`days` 固定 14 项（从本周一算起两周）；超出 `total` 的那一周 `items` 为空数组；`items` 按 `s` 升序；`exams` 只含今天及以后的考试，按 `date + start` 升序。

## 3. 字段契约

### 3.1 根字段

| 路径 | 类型 | 必需 | 缺失 / 非法时的行为 | 读取方 |
| --- | --- | --- | --- | --- |
| `week` | Int | 是 | `weekNo()` 先读 `days[0].w`，为 0 时回落此值；两处都缺 → 0，标题显示「东秦课表」 | TodayWidget、WeekWidget（经 `weekNo/weekRange`） |
| `total` | Int | 是 | 当前消费端**未读取**（无 `optInt("total")`）。必须保留，供后续「第 w / total 周」与阶段 1+ 使用；删除属破坏契约 | 无（保留字段） |
| `sem` | String | 是（可空串） | 缺失 → `sem()` 返回 `""`，标题右侧不显示学期标签 | TodayWidget、WeekWidget、DaysWidget |
| `sid` | String | 是（可空串） | 当前消费端**未读取**；用于账号诊断与「快照属于哪个学号」的排查，必须保留 | 无（保留字段） |
| `days` | Array\<Day\> | **是** | 缺失、非数组或长度 0 → `valid()=false`，四个组件全部走空态（「课表待同步」） | 全部 |
| `exams` | Array\<Exam\> | 是（可为空数组） | 缺失 → `ExamWidget` 返回空 `Next`，显示无考试占位 | ExamWidget |

### 3.2 `days[]`

| 路径 | 类型 | 必需 | 缺失 / 非法时的行为 | 读取方 |
| --- | --- | --- | --- | --- |
| `date` | `yyyy-MM-dd` | 是 | 与「今天」严格字符串比较（`WidgetData.ymd()`）；格式不符 → `todayIndex()=-1` → 今日/今明两天为空，周课表仍可按列渲染 | TodayWidget、TodayWidgetService、DaysWidget、DaysWidgetService、WidgetPreviewActivity |
| `w` | Int | 是 | `weekNo()` 优先取 `days[0].w`；缺失按 0 处理，再回落根 `week` | TodayWidget、WeekWidget |
| `items` | Array\<Item\> | 是（可为空） | 缺失 → `items(i)` 返回空数组，该天显示空 | TodayWidget、WeekWidget、DaysWidget |

`days` 长度必须 14：`days[0..6]` 被 `WeekWidget` 按列 0–6 读取（`WeekWidget.java:213` 的 `d.day(col)`），`weekRange()` 取 `day(0)` 与 `day(6)`；`days[7..13]` 供「明天」跨周与两日组件使用。

### 3.3 `items[]`

| 路径 | 类型 | 必需 | 缺失 / 非法时的行为 | 读取方 |
| --- | --- | --- | --- | --- |
| `s` | `HH:mm` | 是 | 用于排序、时长、当前课判定；`minutes()` 解析失败按 0 处理 | 全部课表类组件 |
| `e` | `HH:mm` | 是 | `pending()` 用 `e > now` 判断「还没上完」；缺失/非法按 0 → 今日列表里被过滤掉（明天列表不受影响） | TodayWidget、DaysWidget（offset=0） |
| `name` | String | 是（可空串） | 缺失 → `""`，列表出现空标题行；不崩溃 | 全部 |
| `room` | String | 是（可空串） | 缺失 → `""`，副标题只显示教师 | 全部 |
| `teacher` | String | 是（可空串） | 缺失 → `""`，副标题只显示教室 | 全部 |

### 3.4 `exams[]`

| 路径 | 类型 | 必需 | 缺失 / 非法时的行为 | 读取方 |
| --- | --- | --- | --- | --- |
| `name` | String | 是（可空串） | 缺失 → `""` | ExamWidget |
| `date` | `yyyy-MM-dd` | 是 | 与 `start` 拼成 `yyyy-MM-dd HH:mm` 解析；不可解析 → 该条跳过 | ExamWidget |
| `start` | `HH:mm` | 是（可空串） | 空 → 按 `08:00` 参与排序（`ExamWidget.java:117` 附近逻辑） | ExamWidget |
| `end` | `HH:mm` | 是（可空串） | 空 → 「进行中」判定退化为按开始时间 | ExamWidget |
| `room` | String | 是（可空串） | 缺失 → `""` | ExamWidget |

## 4. 兼容规则

1. 字段名、时间格式（`HH:mm`）、日期格式（`yyyy-MM-dd`）**一个都不能改**：`WidgetData` 用 `SimpleDateFormat("HH:mm")` 与字符串比较解析，格式变了组件静默变空。
2. 可以新增字段（`optXxx` 忽略未知键）；**不能删除或重命名**任何上表字段，包括当前未被读取的 `total`、`sid`。
3. `days` 必须 14 项且从本周一开始；`week` 与 `days[0].w` 必须一致。只写「当天 + 次日」不满足周课表与跨周两日视图，属破坏契约。
4. `data` 为空串、整串 JSON 解析失败、或 `days` 为空，都等价于「无数据」——迁移后必须保证有数据时这三项都成立。
5. 整段 JSON 建议控制在 100 KB 以内（14 天 × 每天 ≤ 12 条的量级约 10–40 KB），避免 RemoteViews 跨进程传输过大。

## 5. 自动化检查（结构化，不靠 grep 字段名）

`tools/test/widget-snapshot.test.js` 用真实形状的样本做两件事，CI 的 JS 测试步骤会自动跑到：

1. **契约校验**：`tools/test/fixtures/widget-snapshot.json` 必须含全部必需字段与正确类型/格式，`days` 14 项、`date` 连续递增、`w` 与根 `week` 一致、`items` 按 `s` 升序、`exams` 按 `date+start` 升序。
2. **消费者语义对拍**：用与 `WidgetData` 相同的规则（`weekNo` 回落、`todayIndex` 匹配、`pending` 的 `e > now`、`ExamWidget` 的最近考试选取）跑样本，断言「今日第 1 节在上课中」「已下课的课不在今日列表」「明天跨周仍能取到」等行为。
3. **缺失字段默认行为**：对样本做删字段变体（删 `days`、删 `e`、删 `exams`、改坏 `date`），断言解析不抛异常且落到上文规定的空态。

`tools/arch-check.sh` 只在 `WidgetSnapshotWriter.kt` 存在时调用该测试并额外检查 writer 源码是否写死 `neuq_widget` / `data`；阶段 0 没有 writer，输出「未生效（阶段 3 生效）」，不算「通过」。

阶段 3 必须用真机快照替换样本：`tools/baseline/collect-device.sh` 增加 `adb shell run-as com.neuq.tt cat shared_prefs/neuq_widget.xml`（debug 包），把真实 `data` 落到 `tools/test/fixtures/widget-snapshot.real.json` 再跑同一测试。

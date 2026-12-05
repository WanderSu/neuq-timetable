# 数据迁移方案（localStorage → Room + DataStore）

> 目标：老用户从 6.5.1-beta6 直接覆盖升级到原生版，**课程、成绩、考试、手动调课、外观设置一条不丢**，且随时可回退。
> 本文只讲数据；结构见 `ARCHITECTURE.md`，阶段安排见 `REFACTOR_PLAN.md`。

## 1. 旧数据现在存在哪儿

| 键 | 内容 | 写入点 |
| --- | --- | --- |
| `neuq_app_v1` | 整个业务库 `DB`：`owner`、`base`、`sid`、`std`（成绩）、`cls`、`courses`（当前学期课表单元）、`ids`、`semis`、`grades`、`byTerm`（按学期存 `manual`/`hidden`/`exams`）、`calendarAnchor`、`hidden`、`manual`、`exams`、`examSync`、`lastChanges`、`schemaV:2`、`parseV:6`、`authOut` | `persistDB()`，`index.html:1989` |
| `neuq_cfg_v1` | 37 个外观 / 提醒字段（`CFG_DEF`，`index.html:1678`） | 设置项变更时写 |
| `neuq_app_bak_<tag>` | 换学号前的整库备份；`_sid` 后缀存对应学号 | `index.html:4771` |
| `neuq_seen_ver` | 已读过的版本号，用于「更新说明」只弹一次 | `index.html:3259` |

桌面组件不读 localStorage，而是读 SharedPreferences 里的一份快照（`WidgetData.load()`）。

## 2. 最容易踩的坑：localStorage 绑在端口上

这一点必须先说清楚，否则迁移一定读不到数据。

现在的页面不是 `file://` 打开，而是 `web.loadUrl("http://127.0.0.1:" + port + "/index.html")`（`MainActivity.java:179`），`port` 由 `LocalServer.start()` 在 **8791–8795 里挑第一个空闲端口**。浏览器按 **scheme + host + port 三元组** 划分 localStorage，所以：

> 旧数据实际存在 `http://127.0.0.1:8791`（或 8792/8793/8794/8795）这个 origin 下，
> 换一个端口、或换成 `file://`，读到的都是**另一份空的 localStorage**。

推论：

1. 迁移不能靠「解析 leveldb 文件」，也不能 `file://` 打开读 —— 必须用 WebView 在**同一个 origin** 下读。
2. 因为端口不固定，迁移时要**逐个端口试**：在 8791–8795 依次起最小静态服务，逐个 `loadUrl` 后读 localStorage，读到非空即命中。
3. 迁移完成后要把命中的 origin 记进 DataStore（`legacyOrigin`），出问题时能追溯。

## 3. 迁移版保留的最小 WebView

阶段 3–5 期间保留一个**不带业务逻辑**的 WebView，只干一件事：读旧存储。

```html
<!-- assets/legacy/reader.html -->
<script>
  var out = {};
  for (var i = 0; i < localStorage.length; i++) {
    var k = localStorage.key(i);
    if (k === 'neuq_app_v1' || k === 'neuq_cfg_v1' || k === 'neuq_seen_ver' || k.indexOf('neuq_app_bak_') === 0) {
      out[k] = localStorage.getItem(k);
    }
  }
  LegacyBridge.deliver(JSON.stringify(out));
</script>
```

```kotlin
// 只暴露一个方法，读完即弃
class LegacyBridge(private val onData: (String) -> Unit) {
    @JavascriptInterface fun deliver(json: String) = onData(json)
}

object LegacyOriginScanner {
    private const val PORTS = 8791..8795
    fun readAll(context: Context): LegacyPayload? = PORTS.firstNotNullOfOrNull { port ->
        runCatching {
            LegacyHttpServer.startOn(port)          // 只服务 /legacy/reader.html
            WebView(context).apply {
                settings.javaScriptEnabled = true
                addJavascriptInterface(LegacyBridge { ... }, "LegacyBridge")
                loadUrl("http://127.0.0.1:$port/legacy/reader.html")
            }
        }.getOrNull()
    }
}
```

读完立刻 `destroy()` 这个 WebView，并把 `legacyOrigin` 落到 DataStore。**不要**在这条通道上加任何业务方法，它是临时脚手架，阶段 6 删除。

## 4. 表结构映射

### 4.1 `terms`（学期）

| DB 字段 | 列 | 说明 |
| --- | --- | --- |
| `base.semId` | `id`（主键） | 缺失时用 `base.term` |
| `base.term` | `name` | 如「2025-2026-1」 |
| `base.week1` | `week1` | 第 1 周周一（`YYYY-MM-DD`） |
| `base.totalWeeks` | `totalWeeks` | 默认 20 |
| `base.curWeek` | `lastWeek` | 上次停留的周次 |
| — | `active` | 当前激活学期，全库唯一 |

### 4.2 `courses`（课表单元，来自 `courses[]`）

`id`、`termId`、`name`、`code`、`teacher`、`room`（对应 `place`）、`campus`、`day`（1–7）、`start`（1–12）、`span`（连堂节数）、`weeksRaw`（原始周次串，如 `1-15,17`）、`weeksExpanded`（展开后的周次列表，便于查询）。

注意 `weeks` 在旧库里可能是字符串也可能是已展开数组，迁移时统一展开成 `List<Int>` 再入库，原串保留一列做对账。

### 4.3 `grades`（成绩，来自 `std[]`）

`id`、`termId`、`name`、`credit`、`raw`（`final` 或 `score` 原文，可能是「优秀」「合格」）、`cat`、`status`、`excluded`（是否计入，由 `gradeExcluded` 判定）、`gpRounded`（`courseGp` 结果，4 位或 2 位小数）。

**`gpRounded` 一定要存**：两套规则的取整不同（17 号 4 位、16 号 2 位），迁移后算出来必须和旧版显示完全一致，存下来便于逐行对账。

### 4.4 `exams`（考试，来自 `exams[]`）

`id`、`termId`、`name`、`type`（期末/期中/随堂/补考）、`date`、`start`、`end`、`room`、`note`、`src`（`jw` 教务同步 / `manual` 手动）。

### 4.5 `manual_changes`（补课/调课/停课）与 `hidden_cells`（隐藏格）

旧库是 `manual[]` 与 `hidden[]` 两个自由结构数组，按 `semId` 分批落库：

- `manual_changes`: `id`、`termId`、`kind`（add/move/cancel）、`name`、`teacher`、`room`、`day`、`start`、`span`、`weeksRaw`、`note`
- `hidden_cells`: `id`、`termId`、`day`、`start`、`span`

迁移规则：带 `semId` 且不等于当前学期的条目进 `byTerm[<semId>]`，其余归当前学期——这与 `migrateTermData()` 的现有语义保持一致，**不做任何「顺手清理」**。

### 4.6 `meta`（单行）

`schemaV`（旧库是 2，新库从 7 起记，避免与新 schema 混淆）、`parseV`、`authOut`、`calendarAnchor`（转成 `term` + `week1` 两列）、`lastChangesTs`、`lastChangesJson`、`legacyOrigin`、`migratedAt`。

```sql
CREATE TABLE terms (id TEXT PRIMARY KEY, name TEXT NOT NULL, week1 TEXT, totalWeeks INTEGER NOT NULL DEFAULT 20,
                    lastWeek INTEGER NOT NULL DEFAULT 1, active INTEGER NOT NULL DEFAULT 0);
CREATE TABLE courses (id INTEGER PRIMARY KEY AUTOINCREMENT, termId TEXT NOT NULL, name TEXT NOT NULL, code TEXT,
                      teacher TEXT, room TEXT, campus TEXT, day INTEGER NOT NULL, start INTEGER NOT NULL,
                      span INTEGER NOT NULL DEFAULT 1, weeksRaw TEXT, weeksExpanded TEXT);
CREATE TABLE grades (id INTEGER PRIMARY KEY AUTOINCREMENT, termId TEXT NOT NULL, name TEXT NOT NULL, credit REAL,
                     raw TEXT, cat TEXT, status TEXT, excluded INTEGER NOT NULL DEFAULT 0, gpRounded REAL);
CREATE TABLE exams (id TEXT PRIMARY KEY, termId TEXT NOT NULL, name TEXT NOT NULL, type TEXT, date TEXT NOT NULL,
                    start TEXT, end TEXT, room TEXT, note TEXT, src TEXT);
CREATE TABLE manual_changes (id INTEGER PRIMARY KEY AUTOINCREMENT, termId TEXT NOT NULL, kind TEXT NOT NULL,
                    name TEXT, teacher TEXT, room TEXT, day INTEGER, start INTEGER, span INTEGER, weeksRaw TEXT, note TEXT);
CREATE TABLE hidden_cells (id INTEGER PRIMARY KEY AUTOINCREMENT, termId TEXT NOT NULL, day INTEGER NOT NULL,
                    start INTEGER NOT NULL, span INTEGER NOT NULL DEFAULT 1);
CREATE INDEX idx_courses_term ON courses(termId, day, start);
CREATE INDEX idx_grades_term ON grades(termId);
CREATE INDEX idx_exams_term ON exams(termId, date);
```

## 5. 37 个设置项的落点（DataStore）

| 组 | 字段 | 类型 |
| --- | --- | --- |
| 主题 | `theme` | String（auto/light/dark） |
| 提醒 | `remind`、`alarmClock` | Boolean |
| 提醒 | `lead` | Int（分钟） |
| 网格 | `showSat`、`showSun`、`showNonWeek`、`gridLines`、`showExams` | Boolean |
| 尺寸 | `cellH`、`cellRadius` | Int |
| 透明度 | `cellOpacity`、`nonWeekOpacity` | Int（0–100） |
| 字体 | `courseFont`、`headFont` | Int |
| 显示 | `showPeriodTime`、`timeInCell`、`placeInCell`、`teacherInCell` | Boolean |
| 对齐 | `textCenterH`、`textCenterV` | Boolean |
| 边框 | `cellBorder`、`cellBorderColor`、`cellBorderAlpha`、`cellBorderUseColor`、`cellBorderDashed` | Boolean / String / Int |
| 背景 | `bgMode`、`bgColor`、`bgImage`、`bgMask`、`cardAlpha` | String / Int |
| 文字色 | `uiTextColor`、`timeTextColor`、`courseTextColor` | String（空 = 跟随主题） |
| 文字色 | `courseTextMode`、`courseTextAlpha`、`courseTextMix` | String / Int / Boolean |

约定：

- 键名与旧 `CFG` 字段**一一对应**，方便对账和排查。
- `bgImage` 若为 `data:` URL（用户在设置里选图会转 data URL），先落文件到 `filesDir/background.<ext>` 再存路径，避免 DataStore 里塞几 MB 字符串。
- 迁移后旧键原样保留（只读），直到用户在新版本里手动「清除数据」。

## 6. 迁移流程（首次启动）

```
1. 看 DataStore.migratedAt → 非空则跳过
2. LegacyOriginScanner.readAll(8791..8795)
     ├─ 读到 neuq_app_v1 → 解析 JSON
     ├─ 读到 neuq_cfg_v1 → 解析 JSON
     ├─ 读到 neuq_app_bak_* → 原样暂存（不解析）
     └─ 全部为空 → 视为新装，初始化空库，标记 migratedAt
3. 校验（见第 7 节），任一硬校验失败 → 中止，保留旧键，提示「数据未迁移，可回退旧版本」
4. 单事务写入 Room + DataStore
5. 写 WidgetSnapshotWriter（旧快照格式），触发一次组件刷新
6. DataStore 写 migratedAt / legacyOrigin / schemaV=7
7. 弹出「已迁移 N 门课、M 条成绩、K 场考试」的一次性提示
```

事务边界很重要：Room 的 `runInTransaction {}` 内完成所有表，DataStore 的写入放在事务提交之后（DataStore 不支持跨存储事务）。若 DataStore 写入失败而 Room 已提交，第 1 步会因为 `migratedAt` 为空而重跑——所以迁移必须是**幂等**的：写入前按 `termId` 清空目标表再插，或使用 `INSERT OR REPLACE` 加稳定主键。

## 7. 校验规则

| 级别 | 规则 | 失败处理 |
| --- | --- | --- |
| 硬 | `courses` 条数与旧库一致 | 中止 |
| 硬 | `std` 条数与 `grades` 条数一致 | 中止 |
| 硬 | `owner`（学号哈希）与旧库一致 | 中止 |
| 硬 | 当前学期在 `terms` 中存在且 `week1` 有效 | 中止 |
| 硬 | 用同一套规则复算 GPA，与旧库 `grades` 加权结果差的绝对值 ≤ 1e-6 | 中止 |
| 软 | `byTerm` 里每个学期的 `exams` / `manual` 条数一致 | 记录日志，允许继续 |
| 软 | `exams` 里 `date` 全部可解析 | 记录并跳过异常行 |

「中止」意味着不删旧数据、不标 `migratedAt`，用户可回退旧版本继续用——这是整套方案的安全阀。

## 8. 回退与共存

- 旧键（`neuq_app_v1` / `neuq_cfg_v1` / `neuq_app_bak_*`）在阶段 3–5 期间**一律不删**。
- 阶段 5 结束、正式版发布满一个版本周期后，才在「清除数据」里一并清理；也可保留备份键，只清主键。
- 用户回退到旧 APK 后，旧版读到的仍是原来那份 localStorage，行为不变（因为 origin 未变；前提是迁移版不修改 localStorage 内容——迁移只读）。
- 若迁移版曾写入过 localStorage（例如为了标记），必须先确认不会让旧版解析失败；建议**完全不写**，标记只落 DataStore。

## 9. 桌面组件的过渡

`WidgetData.load()` 读 SharedPreferences 快照（`WidgetData.java:27`）。迁移时由 `WidgetSnapshotWriter` 按**完全相同的键与取值格式**写一份，四个组件与 `WidgetRow` / `Painter` 无需改动即可继续工作。

需要逐字段确认的：课程名、副标题（教师/教室）、色条索引、是否高亮、考试圆环的天/小时两段量程、空数据占位文案。任何一处格式变化都会表现为组件「变空白」或「错行」，所以这一项要纳入阶段 3 的验收，而不是等阶段 5。

## 10. 覆盖安装与签名

- 保持 `applicationId = "com.neuq.tt"`、`versionCode` 递增（6.5.1-beta6 是 60512，原生首发继续往上加）。
- 签名证书必须是同一把（SHA-256 `1a3328e4…dd358`），否则无法覆盖安装，用户需要卸载重装，等于丢数据。
- 首次打开原生版时如果检测到 `legacyOrigin` 为空、旧库也为空，按新装处理——不要误判成「迁移失败」反复弹窗。

## 11. 验收用例（必须真机跑）

1. **单学期普通用户**：旧版 3 门课、2 场考试、无手动改动 → 升级后条数、GPA、周次全对。
2. **多学期用户**：`byTerm` 里有 2–3 个历史学期 → 切学期后历史成绩与学期绩点趋势图一致。
3. **重度改课用户**：有 manual 补课、调课、停课与隐藏格 → 课表显示与旧版逐格一致。
4. **换过账号**：存在 `neuq_app_bak_<tag>` → 备份列表可见、能恢复。
5. **外观重度定制**：背景图 + 自定义文字色 + 非默认格子高度 → 令牌映射后视觉一致（允许玻璃质感差异，需人工确认）。
6. **组件**：升级后不重启也能看到今日课表组件正确；跨天后高亮切换正常。
7. **回退**：卸载原生版装回旧版 → 数据仍在（验证迁移只读）。
8. **端口占用**：手动占住 8791，让旧版跑在 8792，再升级 → 扫描能命中 8792。

第 8 条最容易漏，也最能验证第 2 节的判断是否落地。

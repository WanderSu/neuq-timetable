# 数据迁移方案（localStorage → Room + DataStore）

> 目标：老用户从 6.5.1-beta6 直接覆盖升级到原生版，**课程、成绩、考试、手动调课、外观设置一条不丢**，且随时可回退。
> 本文只讲数据；结构见 `ARCHITECTURE.md`，阶段安排见 `REFACTOR_PLAN.md`。
> 文中的 Kotlin 片段均为**伪代码**，用于说明时序与边界，不能直接编译；真实实现按阶段 3 落地。

## 1. 旧数据现在存在哪儿

### 1.1 localStorage 键（按代码枚举，非推测）

| 键 | 内容 | 写入点 |
| --- | --- | --- |
| `neuq_app_v1` | 整个业务库 `DB`（结构见 1.2） | `persistDB()`，`index.html:1992` |
| `neuq_cfg_v1` | 37 个外观 / 提醒字段（`CFG_DEF`，`index.html:1677`） | 设置项变更时写 |
| `neuq_app_bak_<tag>` | 换学号前的整库备份（JSON 文本），`<tag>` 为 `DB.owner` 或旧学号的 `ownerTag` | `backupAccount()`，`index.html:4770` |
| `neuq_app_bak_<tag>_sid` | 该备份对应的学号**明文** | 同上，`index.html:4772` |
| `neuq_seen_ver` | 已读过的版本号，用于「更新说明」只弹一次 | `index.html:3259` |
| `neuq_had_pwd` | `'1'`，表示曾经保存过密码 | `index.html:2080` |
| `neuq_pwd` | 旧版可能残留的明文密码；登录页进入时会 `removeItem` | 不在迁移范围 |
| `neuq_dev_widget` | 开发调试用的组件快照（`index.html:4569`） | 不在迁移范围 |

安全边界：`neuq_pwd` **不读取、不迁移、不落盘、不写日志**；`neuq_had_pwd` 只迁移布尔语义（决定登录页是否显示「已保存密码」）。迁移完成后旧 origin 上的键全部保留（只读原则），密码残留由用户在旧版退出登录时清除，迁移器不主动改写 localStorage。

### 1.2 `DB` 顶层字段（`index.html:4830` 构造处 + 运行期写入）

`owner`（`'o' + FNV-1a32(sid) 的 36 进制`，`core.js:186`）、`sid`（学号明文）、`base{term, week1, curWeek, totalWeeks, semId, semName}`、`std[]`（**当前活动学期**的成绩）、`cls`、`courses[]`（当前学期课表单元）、`ids[]`、`semis[]`、`grades`（原始成绩批次）、`byTerm{}`（按学期：`term/week1/curWeek/totalWeeks/std/manual/hidden/exams/examSync/estimated`）、`schemaV:2`、`parseV:6`、`authOut`、`calendarAnchor{term,week1}`、`hidden[]`、`manual[]`、`exams[]`、`examSync`、`lastChanges`。

`std[]` 与 `byTerm[semId].std` 的关系是迁移里最容易出错的地方，单独见第 6 节。

## 2. 最容易踩的坑：localStorage 绑在端口上

页面不是 `file://` 打开，而是 `web.loadUrl("http://127.0.0.1:" + port + "/index.html")`（`MainActivity.java:179`），`port` 由 `LocalServer.start()` 在 **8791–8795** 里挑第一个能 bind 的端口（`LocalServer.java:18`）。浏览器按 **scheme + host + port** 划分 localStorage：

> 旧数据存在 `http://127.0.0.1:8791`（或 8792–8795）中的某一个 origin 下；
> 换端口读到的就是另一份空存储。

`tools/baseline/origin-probe.js` 的实测结论：

| 场景 | 结果 |
| --- | --- |
| 8791 写 → 8791 读 | 命中 |
| 8791 写 → 8792 读 | `null`（互不可见） |
| 同一 origin 不同路径 | 共享 |
| 两个端口各写一份 | 各自独立，互不覆盖 |
| 8796–8798 | `LocalServer.start()` 不尝试 |
| 8799（五端口全占用时的回落值） | **没有服务监听，`ERR_CONNECTION_REFUSED`** |

由此得到三条硬结论：

1. 迁移必须在**同一 origin 下用 WebView 读**，不能解析 leveldb、不能 `file://`。
2. **必须扫全部五个端口**，不能「第一个读到非空就停」。理由：用户可能在 8791 装过、后来 8791 被占用改用 8792，又在 8792 重新登录同步——两个 origin 都可能各有一份有效数据；提前停止会静默丢掉另一份。
3. 五端口全空才是「新装」；命中 8799 视为旧版自身故障，不是数据来源，只记录不读取。

## 3. 旧数据采集器（临时脚手架，阶段 6 删除）

要求：只读、不写 localStorage；一个端口一个 WebView；无论成功、空、异常都要记录该 origin 的结论。

```kotlin
// ⚠️ 伪代码：只表示时序，不可直接编译。真实实现必须满足下列线程与资源约束。
data class OriginDump(
    val origin: String,                 // http://127.0.0.1:8791
    val keys: Map<String, String>,      // 键 → 原始字符串（含 bak），空则空 map
    val error: String?                  // 超时 / 页面加载失败 / JS 异常
)

suspend fun collectAll(context: Context): List<OriginDump> = withContext(Dispatchers.Main) {
    (8791..8795).map { port ->
        val server = LegacyHttpServer.startOn(port)      // 新写：只服务 /legacy/reader.html，可 stop()
        if (server == null) return@map OriginDump(originOf(port), emptyMap(), "port_busy")
        val web = WebView(context)                       // WebView 只能在主线程创建
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true            // 缺这一行，localStorage 恒为空
        web.settings.allowFileAccess = false
        val result = CompletableDeferred<Map<String, String>>()
        web.addJavascriptInterface(object {
            @JavascriptInterface fun deliver(json: String) {
                // 回调运行在 JavaBridge 线程，不能直接碰 UI/Deferred 之外的共享状态
                result.complete(parseSafely(json))
            }
        }, "LegacyBridge")
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                // 页面加载完再读，避免脚本早于 DOM/存储初始化
                view.evaluateJavascript(READER_SCRIPT, null)
            }
        }
        val timeout = launch { delay(3_000); result.completeExceptionally(Timeout()) }
        web.loadUrl("http://127.0.0.1:$port/legacy/reader.html")
        val keys = runCatching { withTimeout(3_500) { result.await() } }.getOrElse {
            emptyMap<String, String>().also { /* 记 error=it */ }
        }
        timeout.cancel()
        // 释放顺序固定：解绑接口 → 断页面 → destroy → 关端口
        web.removeJavascriptInterface("LegacyBridge")
        web.loadUrl("about:blank")
        web.destroy()                                     // 主线程；此后该实例不可再用
        server.stop()
        OriginDump(originOf(port), keys, null)
    }
}
```

`reader.html` 只做一件事：把白名单键原样回传，不解析、不写回。

```html
<script>
  var out = {};
  for (var i = 0; i < localStorage.length; i++) {
    var k = localStorage.key(i);
    if (k === 'neuq_app_v1' || k === 'neuq_cfg_v1' || k === 'neuq_seen_ver'
        || k === 'neuq_had_pwd' || k.indexOf('neuq_app_bak_') === 0) {
      out[k] = localStorage.getItem(k);
    }
  }
  LegacyBridge.deliver(JSON.stringify(out));
</script>
```

生命周期要点（缺一条就会卡死或泄漏）：

1. **WebView 只在主线程创建、加载、销毁**；`LegacyBridge.deliver` 在 JavaBridge 线程回调，必须切回主线程再完成 `Deferred` / 更新状态。
2. **必须等 `onPageFinished` 再读**；`loadUrl` 返回不等于页面可执行。
3. **每个端口独立超时（3 秒级）**；超时、加载失败、JS 异常都归入该 origin 的 `error`，继续下一个端口，不整体失败。
4. **每端口一个 WebView 实例**，读完立即 `removeJavascriptInterface → about:blank → destroy()`；不要复用实例跨端口，避免 origin 切换后残留会话。
5. **`LocalServer` 没有 `stop()`**（现实现只有 `start()`，端口线程是 daemon、随进程结束）。采集器必须自带可关闭的 `LegacyHttpServer`，否则五个端口会一直占着，反而让旧版下次启动落到 8799。
6. 进程被杀导致采集中断：不写任何 localStorage，下次启动重跑；`migratedAt` 只在全部成功后写入。

## 4. 五个 origin 的合并规则

采集结果不是「取第一个非空的」，而是**全部落盘、逐份登记、再合并**。

### 4.1 登记

每个 origin 生成一条 `migration_sources` 记录：

| 列 | 含义 |
| --- | --- |
| `origin` | `http://127.0.0.1:8791` … `8795` |
| `collectedAt` | 采集时间 |
| `hasApp` / `hasCfg` | 是否读到主库 / 配置 |
| `ownerTag` | 主库 `DB.owner`（无主库为空） |
| `sidMasked` | 学号末四位（不存明文） |
| `schemaV` / `parseV` / `ts` | 主库内的版本与时间戳 |
| `courseCount` / `gradeCount` / `examCount` | 内容摘要（解析后计数，解析失败记 -1） |
| `error` | 超时 / 端口占用 / 解析失败 |

同时把每个 origin 的**原始键值整包**写到 `filesDir/legacy/<port>.json`（迁移前备份，见 4.3）。

### 4.2 去重与冲突

- 判重键：`ownerTag + sid + sha256(neuq_app_v1 原文)`。三条都相同 → 同一份数据，只保留一条，记录合并来源。
- 同一 `ownerTag` 但内容不同（`ts` 不同或条目数不同）→ **冲突**，写入 `migration_conflicts`（origin A/B、字段差异摘要、各自 ts），处理策略：
  1. 默认取 `ts` 较新者作为主数据；
  2. 较旧的一份**不丢弃**，转成 `account_backups` 一条（`note='migration-conflict'`）；
  3. 首次启动的迁移结果页明确列出「发现 N 份不同版本，已采用较新的一份，旧版本保留在备份」。
- 不同 `ownerTag`（两个学号）→ 不是冲突，各自建立 `account_profiles`，当前活动账号取最近 `ts`。
- `neuq_cfg_v1` 冲突：取与主数据同 origin 的配置；其余配置整包进备份，不合并字段（避免半新半旧）。

### 4.3 迁移前备份（强制）

1. 每个非空 origin 的原始键值 → `filesDir/legacy/<port>.json`，只读副本，迁移后保留到阶段 6。
2. 合并后的「主数据 + 所有备份键」→ `filesDir/legacy/merged.json`，含 sha256 清单。
3. 备份写失败即中止迁移（不允许在无备份的情况下写新库）。

**不允许静默覆盖**：任何被舍弃的版本都必须能在备份里找回，并在 UI 里说明。

### 4.4 失败恢复

- 采集阶段失败：不写库、不写 `migratedAt`，下次启动重跑；旧版仍可正常使用。
- 写入阶段失败（Room 事务回滚）：新库清空，`migratedAt` 不写，提示「数据未迁移，可继续用旧版」；原始备份仍在 `filesDir/legacy/`。
- 标记阶段失败（Room 已提交、DataStore 未写）：重跑时按稳定主键 `INSERT OR REPLACE` 幂等重建，不产生重复。
- 用户主动回退：卸载原生版装回旧版，localStorage 未被改写，数据原样可读。

## 5. 表结构映射

### 5.1 `terms`（学期）

| DB 字段 | 列 | 说明 |
| --- | --- | --- |
| `base.semId` | `id`（主键） | 缺失时用 `base.term` |
| `base.term` / `semName` | `name` | 如「2025-2026-1」 |
| `base.week1` | `week1` | 第 1 周周一（`YYYY-MM-DD`） |
| `base.totalWeeks` | `totalWeeks` | 快照里默认 18，迁移取实际值 |
| `base.curWeek` | `lastWeek` | 上次停留的周次 |
| — | `active` | 当前激活学期，全库唯一 |

### 5.2 `courses`（课表单元，来自 `courses[]`）

`id`、`termId`、`name`、`code`、`teacher`、`room`（对应 `place`）、`campus`、`day`（1–7）、`start`（1–12）、`span`（连堂节数）、`weeksRaw`、`weeksExpanded`。

`weeks` 在旧库可能是字符串也可能已展开，统一展开成 `List<Int>` 入库，原串保留一列对账。

### 5.3 `grades`（成绩）

`id`、`termId`、`name`、`credit`、`raw`（`final` 或 `score` 原文，「优秀」「合格」等）、`cat`、`status`、`excluded`、`gpRounded`。

`gpRounded` 必存：两套规则取整不同（2025 级 4 位、2019–2024 级 2 位），迁移后逐行对账。

**`termId` 的来源见第 6 节**，不能一律按当前学期填。

### 5.4 `exams`（考试）

`id`、`termId`、`name`、`type`、`date`、`start`、`end`、`room`、`note`、`src`（`jw` / `manual`）。旧库 `exams[]` 有 `id` 时直接沿用，作为幂等主键。

### 5.5 `manual_changes` 与 `hidden_cells`

- `manual_changes`: `id`、`termId`、`kind`（add/move/cancel）、`name`、`teacher`、`room`、`day`、`start`、`span`、`weeksRaw`、`note`
- `hidden_cells`: `id`、`termId`、`day`、`start`、`span`

归属规则：`byTerm[<semId>]` 里的进对应学期；顶层 `manual[]` / `hidden[]` 只归当前学期（`termKey()`）。带 `semId` 且不等于当前学期的条目进对应学期，与 `migrateTermData()` 现有语义一致，不做「顺手清理」。

### 5.6 `meta`（单行）与迁移辅助表

`meta`：`schemaV`（新库从 7 起记）、`parseV`、`authOut`、`calendarAnchor`（`term` + `week1` 两列）、`lastChangesTs`、`lastChangesJson`、`legacyOrigin`（合并时主数据来源）、`legacyOriginsJson`（全部来源）、`migratedAt`。

```sql
CREATE TABLE terms (id TEXT PRIMARY KEY, name TEXT NOT NULL, week1 TEXT, totalWeeks INTEGER NOT NULL DEFAULT 18,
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
CREATE TABLE account_profiles (ownerTag TEXT PRIMARY KEY, sidMasked TEXT, label TEXT, lastActiveAt TEXT,
                    legacyOrigin TEXT, createdAt TEXT NOT NULL);
CREATE TABLE account_backups (id INTEGER PRIMARY KEY AUTOINCREMENT, ownerTag TEXT, sidMasked TEXT,
                    createdAt TEXT NOT NULL, sourceOrigin TEXT, note TEXT, payload TEXT NOT NULL);
CREATE TABLE migration_sources (origin TEXT PRIMARY KEY, collectedAt TEXT NOT NULL, hasApp INTEGER NOT NULL,
                    hasCfg INTEGER NOT NULL, ownerTag TEXT, sidMasked TEXT, schemaV INTEGER, parseV INTEGER,
                    ts INTEGER, courseCount INTEGER, gradeCount INTEGER, examCount INTEGER, error TEXT);
CREATE TABLE migration_conflicts (id INTEGER PRIMARY KEY AUTOINCREMENT, ownerTag TEXT, originA TEXT, originB TEXT,
                    diffSummary TEXT, resolvedBy TEXT, createdAt TEXT NOT NULL);
CREATE INDEX idx_courses_term ON courses(termId, day, start);
CREATE INDEX idx_grades_term ON grades(termId);
CREATE INDEX idx_exams_term ON exams(termId, date);
```

## 6. 成绩与学期归属（迁移不能只读顶层 `std`）

旧版是「顶层 `std` = 当前学期，`byTerm[semId].std` = 各学期副本」的双写结构：

1. `persistDB()` 每次都调 `stashActiveTerm()`（`index.html:1981`）：把顶层 `base/std/manual/hidden/exams/examSync` 复制进 `byTerm[termKey()]`，`termKey = base.semId || base.term`。
2. `loadSemester(id)`（`index.html:2634`）先把当前学期 stash 一次，再从 `byTerm[id]` 取数据，最后把 `t.*` 覆盖到顶层——`DB.std = t.std`，历史学期数据不会出现在顶层。

因此迁移规则必须是：

1. **学期集合以 `byTerm` 的键为准**；每个学期的成绩从 `byTerm[k].std` 取。只迁顶层 `std` 会把历史学期成绩整段丢掉。
2. `active = base.semId || base.term`；若 `byTerm` 没有该键但顶层 `std` 非空，用顶层 `std` 建该学期，`termId = active`。
3. 两者都有时逐条比对（`name + credit + raw + cat`）：
   - 完全一致 → 视为同一份，只入库一次；
   - 不一致 → **以顶层为准**（用户最后一次同步写的是顶层），把 `byTerm[active]` 的不同版本写入 `migration_conflicts` 与 `account_backups`，不静默丢弃。
4. 旧成绩没有稳定 id，去重键用 `termId + name + credit + raw`；同一学期内重名同分的两条课按出现序号加 `dedupOrdinal`，避免误合并。
5. `manual` / `hidden` / `exams` 同样按 `byTerm` 展开；顶层只归 `active`。`exams` 有 `id` 时优先用 `id` 去重。
6. 校验时必须**逐学期**对账：`byTerm[k].std` 条数 == `grades where termId=k` 条数；`active` 的顶层副本与 `byTerm[active]` 的一致性差异只允许出现在 `migration_conflicts` 有记录的情况下。

## 7. 账号与备份

### 7.1 旧版真实行为

- `ownerTag(sid)` = `'o' + FNV-1a32(sid.trim()) 的 36 进制`（`core.js:186`），只做账号区分，不可逆。
- `backupAccount(tag, sid)`：`neuq_app_bak_<tag>` 存**整库 DB 的 JSON 原文**，`neuq_app_bak_<tag>_sid` 存**学号明文**；`tag` 取 `DB.owner`，无则 `ownerTag(旧学号)`。
- `listBaks()` 扫描所有 `neuq_app_bak_` 前缀且不以 `_sid` 结尾的键（`index.html:4763`）。
- 恢复：先把当前库备份成 `neuq_app_bak_<owner||'cur'>`，再把 `neuq_app_v1` 覆盖为选中备份，**随后删除该备份键与 `_sid`**（`index.html:4288`）——**一次性消费式恢复**，恢复完这份备份就没了。
- 没有独立的「删除备份」入口；换账号时在登录弹窗里先备份再 `fresh` 登录。

### 7.2 新库设计

- `account_profiles(ownerTag PK, sidMasked, label, lastActiveAt, legacyOrigin, createdAt)`：一个学号一条，`sidMasked` 只存末四位。
- `account_backups(id, ownerTag, sidMasked, createdAt, sourceOrigin, note, payload)`：`payload` 存整库 JSON 原文，支持导出；旧 `neuq_app_bak_*` 全部转成这里的一行（`sid` 明文不落库，只保留末四位）。
- 学号明文只留在 Keystore 加密的登录凭据里，不进 Room、不进日志、不进快照。

生命周期：

| 动作 | 行为 |
| --- | --- |
| 切换账号 | 先把当前库写一条 `account_backups(note='switch')`，再载入目标 profile；**不删除**任何旧备份 |
| 恢复备份 | 先把当前库写一条 `note='before-restore'`，再载入选中备份；**不删除**选中备份（与旧版「消费式」不同，明确记录此差异） |
| 删除备份 | 仅用户显式确认后删除单条，不做批量清理 |
| 迁移失败回滚 | 从 `filesDir/legacy/merged.json` 还原旧库；旧 localStorage 始终未被改写，可直接回退旧版 |

差异说明：旧版恢复即删除，用户误恢复一次就永久失去那份备份；新版改为保留，代价是备份会累积，用「删除备份」显式管理。迁移文档与设置页文案都要写清这一点。

## 8. 37 个设置项的落点（DataStore）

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

约定：键名与旧 `CFG` 一一对应；`bgImage` 为 `data:` URL 时先落文件到 `filesDir/background.<ext>` 再存路径；旧键迁移后原样保留（只读），直到用户手动「清除数据」。

## 9. 迁移流程（首次启动）

```
1. DataStore.migratedAt 非空 → 跳过
2. collectAll()：8791–8795 逐端口采集，每次结果都登记（空/超时也算）
3. 全部为空 → 新装：初始化空库，写 migratedAt，不弹迁移结果
4. 原始整包落盘 filesDir/legacy/<port>.json + merged.json（写失败即中止）
5. 合并：按 ownerTag+sid+hash 去重；不同版本记冲突并保留旧份为备份
6. 解析与校验（第 10 节），任一硬校验失败 → 中止，保留旧键
7. Room 单事务写入 terms/courses/grades/exams/manual/hidden/account_*（按学期展开，见第 6 节）
8. 事务提交后写 DataStore（37 项 + migratedAt / legacyOrigins / schemaV=7）
9. WidgetSnapshotWriter 写旧格式快照，触发四个组件刷新
10. 弹一次「已迁移 N 门课、M 条成绩、K 场考试；来源 origin 为 …；发现 X 处版本冲突」
```

幂等：写入前按 `termId` 清空目标表再插，或 `INSERT OR REPLACE` + 稳定主键；`migratedAt` 最后写。

## 10. 校验规则

| 级别 | 规则 | 失败处理 |
| --- | --- | --- |
| 硬 | 每个非空 origin 的原始备份文件存在且 sha256 匹配 | 中止 |
| 硬 | `courses` 条数与主数据一致 | 中止 |
| 硬 | **逐学期** `grades` 条数与 `byTerm[k].std` 一致 | 中止 |
| 硬 | `owner`（`ownerTag`）与主数据一致 | 中止 |
| 硬 | 当前学期在 `terms` 中存在且 `week1` 有效 | 中止 |
| 硬 | 用同一套规则复算 GPA，与旧版加权结果差 ≤ 1e-6 | 中止 |
| 硬 | 所有 `neuq_app_bak_*` 都已转成 `account_backups`，条数一致 | 中止 |
| 软 | 每个学期 `exams` / `manual` 条数一致 | 记日志，继续 |
| 软 | `exams.date` 全部可解析 | 跳过异常行并记录 |
| 软 | 多 origin 冲突已记录且旧份可寻回 | 记日志，继续 |

「中止」= 不删旧数据、不写 `migratedAt`，用户可回退旧版本。

## 11. 回退与共存

- 旧键在阶段 3–5 期间一律不删；迁移只读，不写 localStorage（标记只落 DataStore）。
- 用户回退旧 APK：origin 未变、数据未动，行为不变。
- 新版「清除数据」只清 Room/DataStore 与备份表，不碰旧 localStorage，直到阶段 6。
- `filesDir/legacy/` 的备份保留到阶段 6 结束。

## 12. 桌面组件快照

`WidgetData.load()` 读 SharedPreferences `neuq_widget` 的 `data` 键。迁移后由 `WidgetSnapshotWriter` 按 `docs/widget-snapshot-contract.md` 的完整字段契约写同一份；四组件与 `WidgetRow` / `Painter` 零改动。快照不是「只存今明两天」，而是 H5 现在的 14 天（两周）结构：`days[0..6]` 本周、`days[7..13]` 下周，`ExamWidget` 另读根 `exams[]`。

## 13. 覆盖安装与签名

- `applicationId = "com.neuq.tt"`、`versionCode` 递增（beta6 是 60512）。
- 同一签名证书（SHA-256 `1a3328e4…dd358`），否则无法覆盖安装。
- 首次打开若 `legacyOrigins` 为空且五个端口都空 → 按新装处理，不反复弹「迁移失败」。

## 14. 验收用例（必须真机跑）

1. 单学期普通用户：3 门课、2 场考试、无手动改动 → 条数、GPA、周次全对。
2. 多学期用户：`byTerm` 有 2–3 个历史学期 → 切学期后历史成绩、绩点趋势一致（验证第 6 节）。
3. 重度改课用户：manual 补/调/停课与隐藏格 → 逐格一致。
4. 换过账号：存在 `neuq_app_bak_<tag>` → 备份列表可见、可恢复、恢复后原备份仍在（新版语义）。
5. 外观重度定制：背景图 + 自定义文字色 + 非默认格子高度 → 视觉一致（玻璃差异人工确认）。
6. 组件：升级后不重启也正确；跨天高亮切换正常。
7. 回退：卸载原生版装回旧版 → 数据仍在。
8. 端口占用：手动占 8791，旧版跑 8792，再升级 → 扫到 8792。
9. **双 origin**：8791 与 8792 各有一份不同数据 → 两份都被登记，较新者生效，另一份在备份里可查。
10. **8799 回落**：五端口全被占用时旧版会落到 8799（无服务）→ 迁移器记录该情况并提示「未找到可读数据」，不误判为新装丢掉数据。

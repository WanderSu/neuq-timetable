# 重构计划（H5 → Kotlin + Compose）

> 原则：**先建基线，再迁纯逻辑，最后迁界面与系统能力。**任何阶段都不允许出现「新架构跑不起来、旧版本又不能回退」的状态。
> 结构说明见 `ARCHITECTURE.md`，数据搬迁细则见 `MIGRATION.md`。

## 1. 迁移原则

1. **业务规则先测后迁**。`core.js` / `schedule.js` / `parse.js` 里已经被 59 条用例覆盖的判断（连堂合并、周次展开、考试覆盖课程时的裁剪、30 天窗口、目标绩点反推），先迁测试再迁实现。
2. **同一输入，两边输出必须逐字段相等**。迁移期保留 JS 实现作为「参照实现」，用同一份演示数据对拍（parity 测试），不一致就是缺陷，不是「四舍五入差异」。
3. **不追求一次性替换**。WebView 与 Compose 可以共存若干阶段；删除 H5 是最后一步，不是第一步。
4. **界面形态沿用现有产品决策**。五个 tab 的信息结构、外观设置「上固定预览 + 下滚动设置」、考试叠在课表上、版本旁「正式版 / 测试版」按已装版本判断——这些是经过多轮验收的结论，不在重构中重新发明。
5. **每个阶段独立可构建、可安装、可回退**。

## 2. 现状 → 新位置对照表

### 2.1 前端

| 现有 | 行数 | 新位置 |
| --- | --- | --- |
| `assets/index.html` 页面与交互 | 5,003 | `feature/*`（Compose 页面）、`core/designsystem` |
| `assets/index.html` 的 `DB` / `CFG` 与持久化 | 含在上面 | `core/database`、`core/datastore`、`data/local` |
| `assets/js/core.js`（连堂合并、分钟换算、重叠分钟、版本比较、目标绩点） | 249 | `domain/calculator/{ScheduleCalculator,Versioning,GradeCalculator}` |
| `assets/js/schedule.js`（周次、周一锚点、节次换算、冲突、`calendarEvents`） | 259 | `domain/calculator/{ScheduleCalculator,SlotMath}`、`domain/usecase/BuildCalendarEvents` |
| `assets/js/parse.js`（课表格子、周次、实体解码、考试批次 / 表格、空教室行） | 209 | `data/remote/{GridParser,ExamParser,RoomParser}` |
| `assets/js/chart.js`（学期绩点趋势 SVG） | 67 | `domain/calculator/TrendCalculator` + `feature/grades/TrendChart`（Canvas 绘制） |
| `assets/js/calendar-ui.js`（两颗写入按钮、结果回写） | 51 | `feature/settings` 的日程卡片 + `platform/calendar/CalendarWriter` |
| `assets/js/look-preview.js`（外观页课表缩略预览） | 131 | `feature/settings/AppearancePreview`（复用同一套网格组件） |
| `assets/js/changelog.js`（版本更新记录） | 205 | `assets/changelog.json` 或 `res/raw/changelog.json`（只读资源） |

### 2.2 原生（26 个类 / 5,144 行）

| 现有类 | 行数 | 新位置 |
| --- | --- | --- |
| `MainActivity` + `LocalServer` | 312 + — | `MainActivity.kt`（单 Activity，删除 LocalServer） |
| `Bridge` / `BridgeContract` | 1,000 | 拆成 `data/repository/*`、`platform/*`，桥层整体消失 |
| `CookieJar` | — | `core/network/PersistentCookieJar` |
| `SecureStore` | — | `core/network`（Keystore 逻辑保留，改 Kotlin） |
| `CalendarExport` | — | `platform/calendar/CalendarWriter` |
| `Reminders` / `ExamReminders` / `ReminderReceiver` / `BootReceiver` / `Reschedule` | 418 + — | `platform/reminder/*` |
| `Notif` / `PowerSettings` | — | `platform/reminder/Notif`、`platform/PowerSettings` |
| `TodayWidget` / `DaysWidget` / `WeekWidget` / `ExamWidget` / `*Service` / `WidgetPreviewActivity` | 434 + 258 + 238 + — | 第一阶段**不动**，只换数据源 |
| `WidgetData` / `WidgetRow` / `Painter` / `WidgetTrace` | 418 | `platform/widget/*`（保留快照格式） |
| `ExportProvider` | — | `platform/export/FileProvider` |

## 3. 功能验收基线（重构后必须逐项对齐）

| # | 模块 | 验收点 |
| --- | --- | --- |
| 1 | 课表 | 7×12 网格、左右滑切周/点周次、点课程看详情（教师、教室、周次）、手动补课/调课/停课、隐藏非本周、周六周日开关、考试叠层显示（教室 + 考试类型） |
| 2 | 空教室 | 选日期与节次，按楼栋 / 类型 / 容量筛选，结果按楼栋分组 |
| 3 | 成绩 | 学分加权 GPA、加权均分、分数段统计、学期绩点趋势、目标绩点反推（含「全满分也只能到多少」）、两套绩点规则按年级切换（2025 级 17 号 / 2019–2024 级 16 号） |
| 4 | 考试 | 教务同步、手动添加期中/随堂/补考、与课程冲突时的裁剪、倒计时 |
| 5 | 提醒 | 上课提醒（精确闹钟）、系统闹钟模式、考试提醒（提前 1 小时）、开机重排、时区变化重排、通知渠道 |
| 6 | 桌面组件 | 今日 / 今明两天 / 周课表 / 考试倒计时四种，正在上的课高亮，圆环量程 1–7 天与 0–24 小时 |
| 7 | 数据 | 本地存储、按学号隔离、换账号前备份与恢复、清除数据 |
| 8 | 外观 | 浅色/深色/跟随系统、背景纯色或图片（含遮罩）、卡片不透明度、圆角、格子高度、界面文字色、表头字号、字体居中、边框 |
| 9 | 其他 | ICS 导出、写系统日历（课程 / 考试分开）、分享本周长图、版本更新（正式 / 测试通道）、更新说明 |

## 4. 阶段划分

每阶段结束都要：`assembleRelease` 出包 → 真机装一次 → 记录 APK 体积与启动时间 → 一个 commit。

### 阶段 0 · 基线（规模 S，0.5 天）

- 建分支 `native-compose`，从 `main`（6.5.1-beta6）切出。
- 打 tag `pre-native-baseline`，保留可回退点。
- 固定基线数字：APK 349,988 B、签名 SHA-256、JS 59 条 / Java 31 条测试、`index.html` 5,003 行、桥方法 39 个（40 个注解入口）。
- 原计划冻结演示数据 `db2.json`（12 门课、5 场考试）与两份教务页面 HTML 样本；核实后确认这两个文件当前不在仓库，阶段 0 只登记缺失。
- 导出桥方法清单到 `docs/bridge-inventory.md`（已完成：39 个名字 / 40 个入口，含参数、返回、JS 调用行）。

**样本现状（核实结论）**：`db2.json` 与两份教务 HTML 样本**不在当前仓库**（`tools/test/` 只有 7 个测试脚本，无数据夹具）。阶段 0 不伪造样本；阶段 2 开工首日从真机导出并脱敏后放入 `tools/parity/fixtures/`，在此之前对拍只能用 `tools/test/` 里的既有夹具，验收不得写「样本已入库」。

**验收**：`main` 可构建；基线文档有具体数字；`tools/arch-check.sh` 本地与 CI 输出一致；样本缺失已记录并挂到阶段 2。

### 阶段 1 · Compose 骨架（规模 M，3–5 天）

- `gradle/libs.versions.toml` + Compose 编译器插件 + Room/KSP/DataStore 依赖。
- `core/designsystem`：`AppTokens`、`GlassCard`、`GridCell`，把 37 个外观项映射成令牌。
- `AppNavHost` + 五个 tab + 底部导航；页面先用假数据渲染课表网格。
- 深色 / 浅色 / 跟随系统三态切换。
- 同一阶段把 CI 架构检查切到严格模式（`ARCH_STRICT=1`）：包一旦出现，依赖方向检查即生效，不再输出「未生效」。

**验收**：真机可切换五个 tab；深浅色切换生效；出包并记录体积（此时应明显大于 349 KB，属预期）。

### 阶段 2 · domain 迁移与对拍（规模 M，4–6 天）

- `domain/model`：`Course`、`Term`、`Exam`、`Grade`、`ManualChange`、`HiddenCell`、`AppSettings`。
- 迁 `mergeBlocks`、`trimToExams`、`conflicts`、`slotOfMin`、`periodRange`、`calendarEvents`、`courseGp`、`targetGpa`、`trendSVG` 的等价实现。
- 写 Kotlin JVM 测试，把 59 条 JS 用例里与纯函数相关的逐条对应过来。
- 建 `tools/parity/`：同一份 `db2.json` → JS 输出 `expected.json`，Kotlin 测试读同一输入比对各字段。
- **开工首日补齐对拍样本**：从真机数据库导出 `db2.json`（替换真实姓名/学号为占位值），两份教务页面 HTML 去掉 cookie、学号与姓名后存入 `tools/parity/fixtures/`；不得用合成数据冒充真实样本，补齐前阶段 2 验收不通过。

**验收**：对拍 100% 一致（GPA、加权均分、周次列表、冲突集合、日程事件条数与起止时间）；不一致项必须在阶段结束前清零。

### 阶段 3 · 存储与旧数据迁移（规模 M，3–5 天）

- Room：`terms`、`courses`、`grades`、`exams`、`manual_changes`、`hidden_cells`。
- DataStore：37 个外观字段 + 提醒字段。
- `LegacyStore` + `MigrationRunner`：首次启动冷读旧 localStorage，校验后写入新库。
- `WidgetSnapshotWriter`：按旧格式继续写 SharedPreferences 快照。

**验收**：用旧版 APK 造数据（含两个学期的 `byTerm`、手动调课、5 场考试、备份键），覆盖升级后新库条数、学号、GPA 与旧版一致；**成绩按 byTerm 逐学期归属正确、无重复/无丢失**；五个 origin 全部登记（含双 origin 与 8799 回落），冲突有记录；旧 `neuq_app_bak_*` 全部进 `account_backups`；四个桌面组件在未改动的情况下仍显示正确（含 `week`/`days[].w`/`exams` 契约测试与真机快照对拍）。

### 阶段 4 · 网络与登录（规模 L，5–8 天）

- `AcademicClient`（OkHttp，`followRedirects(false)`）+ 301/302/303/307/308 显式处理，307/308 保留方法与请求体。
- `PersistentCookieJar`：Cookie 落盘、属性保留、会话恢复。
- CAS 登录、EAMS 请求、四个解析器、错误分类（密码错 / 网络 / 会话失效 / 页面结构变化）。
- 账号切换与备份恢复。

**验收**：真实账号完成登录并同步课表、成绩、考试、空教室；四类异常都有可读提示；切账号后旧数据按学号隔离且可恢复。

### 阶段 5 · 系统能力（规模 L，5–8 天）

- 提醒：`AlarmManager` 精确闹钟、系统闹钟模式、考试提醒、`BootReceiver` 与时间/时区变化重排。
- 日历写入（课程 `NEUQ-TT|C|` / 考试 `NEUQ-TT|E|` 前缀清理不变）、ICS 导出、分享长图。
- 更新检查与 APK 安装（镜像仍由 `BuildConfig.UPDATE_MIRRORS` 注入）。

**验收**：同一账号同一时刻，新旧版本排出的闹钟数量、触发时间、通知文案一致；日历写入条数与清理范围一致；分享图与导出文件可被系统识别。

### 阶段 6 · 移除 H5 与发布（规模 M，2–4 天）

- 删 `assets/index.html`、`assets/js/*`、`LocalServer`、`Bridge*`。
- 清 lint baseline（226 条，逐条判断保留或修复，不整份删除）。
- 开 R8 + 资源压缩，实测体积与启动耗时。
- 回归矩阵：API 21 / 26 / 29 / 33 / 35 各装一次，覆盖登录、同步、提醒、组件、日历。

**验收**：`grep -r "WebView\|JavascriptInterface" android/` 为空；签名证书不变可覆盖安装；数据完整；出正式包。

## 5. 风险与对策

| 风险 | 影响 | 对策 |
| --- | --- | --- |
| APK 体积从 349 KB 涨到数 MB | 用户可感知 | R8 + 资源压缩 + 依赖裁剪；按阶段实测记录，不给口头承诺 |
| API 21–30 无真实背景模糊 | 「液态玻璃」观感退化 | 半透明 + 描边 + 渐变近似；阶段 1 就做视觉对照，不拖到最后 |
| 教务重定向语义（307/308 保 POST） | 登录/同步静默失败 | 关掉自动跟随，自写重定向状态机，按 5 种状态码写用例 |
| Glance 不是完整 Compose | 组件迁移超预期 | 组件单独一个里程碑，先只换数据源，不并入主阶段 |
| 迁移期双份数据不一致 | 用户丢数据 | 旧库只读、新库权威、迁移失败不删旧键；失败可回退旧版本 |
| 快照漏字段（`total`/`sid`/`exams`/`days[].w`） | 组件空白、考试不显示 | 结构化契约测试 + 阶段 3 真机快照对拍，不以 grep 字段名为准 |
| 旧版多 origin 提前停止扫描 | 另一份账号数据静默丢失 | 扫全部五个端口、逐份登记、冲突保留备份、不静默覆盖 |
| 精确闹钟政策（Android 12+/14） | 提醒不响 | 保持现有 `USE_EXACT_ALARM` + `SCHEDULE_EXACT_ALARM` 双声明与降级路径，逐机型验证 |
| 缺失 JS 侧护栏 | 结构劣化无人拦 | 阶段 1 起加 Kotlin 侧检查（单文件行数、`domain` 不得 import `android.*`） |

## 6. 交付物

```
REFACTOR_PLAN.md   ← 本文：映射、基线、阶段、验收
ARCHITECTURE.md    ← 分层、包结构、状态契约、令牌映射、桥方法落点
MIGRATION.md       ← 存储清单、五 origin 合并、生命周期、账号备份、成绩归属、Room schema、校验与回滚
docs/BASELINE.md、bridge-inventory.md、acceptance-baseline.md、
     localstorage-origin.md、glass-parity.md、widget-snapshot-contract.md   ← 阶段 0 证据与契约
tools/arch-check.sh、tools/check-structure.sh、tools/test/widget-snapshot.test.js
tools/parity/             ← 阶段 2 产出：JS ↔ Kotlin 对拍脚本与样本
```

不建议一次性让 Agent 全量改写。按阶段推进，每个阶段都有可安装的产物和可核对的数字，才不会出现「重构三个月、功能掉一半」的结果。

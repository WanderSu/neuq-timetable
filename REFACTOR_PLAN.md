# 重构计划（H5 → Kotlin + Compose）

> 原则：**先建基线，再迁纯逻辑，最后迁界面与系统能力。**任何阶段都不允许出现「新架构跑不起来、旧版本又不能回退」的状态。
> 结构说明见 `ARCHITECTURE.md`，首启初始化与数据策略见 `INITIALIZATION.md`。
> 策略：**不做旧数据迁移**（不读旧 localStorage，用户重新登录、教务重新拉取）；阶段 3 负责网络、登录与首启初始化。Room 自身的 v1→v2 迁移能力保留。

## 1. 重构原则

1. **业务规则先测后迁**。`core.js` / `schedule.js` / `parse.js` 里已经被 71 条用例覆盖的判断（连堂合并、周次展开、考试覆盖课程时的裁剪、30 天窗口、目标绩点反推），先迁测试再迁实现。
2. **同一输入，两边输出必须逐字段相等**。JS 实现作为「参照实现」，用同一份输入对拍（parity 测试），不一致就是缺陷，不是「四舍五入差异」。对拍样本改为「真实教务页面 HTML + 手工构造数据」，不再要求导出真机数据库（旧数据已决定不迁移）。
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

### 2.2 原生

当前 `android/java/com/neuq/tt/` 为 71 个 `.kt` + 26 个 `.java`；已落地的 Kotlin 包为 `core/{database,datastore,designsystem,navigation,network}`、`data/{local,repository,remote}`、`domain/{calculator,model,repository}`、`feature/{auth,init,timetable,settings,placeholder}`、`platform/widget`，根级 `AppGraph.kt` / `NEUQApplication.kt` / `ShellActivity.kt`。下表右列中尚未出现的包（如 `platform/reminder`）按阶段 4–5 补。

| 现有类 | 行数 | 新位置 |
| --- | --- | --- |
| `MainActivity`（旧 WebView）+ `LocalServer` | 312 + — | `ShellActivity.kt`（Compose 入口，已作为 launcher）；`MainActivity` / `LocalServer` 暂留至阶段 6 删除 |
| `Bridge` / `BridgeContract` | 1,000 | 拆成 `data/repository/*`、`platform/*`，桥层整体消失 |
| `CookieJar` | — | `core/network/PersistentCookieJar` |
| `SecureStore` | — | `core/network`（Keystore 逻辑保留，改 Kotlin） |
| `CalendarExport` | — | `platform/calendar/CalendarWriter` |
| `Reminders` / `ExamReminders` / `ReminderReceiver` / `BootReceiver` / `Reschedule` | 418 + — | `platform/reminder/*` |
| `Notif` / `PowerSettings` | — | `platform/reminder/Notif`、`platform/PowerSettings` |
| `TodayWidget` / `DaysWidget` / `WeekWidget` / `ExamWidget` / `*Service` / `WidgetPreviewActivity` | 434 + 258 + 238 + — | 阶段 6 之前**整体不动**，只换数据源（快照契约冻结，见 `docs/widget-snapshot-contract.md`） |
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
- 冻结 beta6 基线：APK 349,988 B、签名 SHA-256、JS 59 条 / Java 31 条测试、`index.html` 5,003 行、桥方法 39 个（40 个注解入口）。当前实际为 JS 71 条（阶段 0 收尾新增 12 条，见 `docs/BASELINE.md`）、JVM 85 条（Java 31 + Kotlin 54）。
- 导出桥方法清单到 `docs/bridge-inventory.md`（已完成：39 个名字 / 40 个入口，含参数、返回、JS 调用行）。

**对拍样本**：解析器对拍统一用「手工构造的教务页面 HTML + 用户真机登录后取得的真实页面（脱敏）」，放在 `tools/parity/fixtures/`；不使用抓包工具，也不使用任何旧库导出文件。

**验收**：`main` 可构建；基线文档有具体数字；`tools/arch-check.sh` 本地与 CI 输出一致。

### 阶段 1 · Compose 骨架（规模 M，3–5 天）

- `gradle/libs.versions.toml` + Compose 编译器插件 + Room/KSP/DataStore 依赖。
- `core/designsystem`：`AppTokens`、`GlassCard`、`GridCell`，把 37 个外观项映射成令牌。
- `AppNavHost` + 五个 tab + 底部导航；页面先用假数据渲染课表网格。
- 深色 / 浅色 / 跟随系统三态切换。
- 同一阶段把 CI 架构检查切到严格模式（`ARCH_STRICT=1`）：包一旦出现，依赖方向检查即生效，不再输出「未生效」。

**验收**：真机可切换五个 tab；深浅色切换生效；出包并记录体积（此时应明显大于 349 KB，属预期）。

### 阶段 2 · domain 与 Room 数据层（**已完成**，2026-12-05）

- `domain/model`：`Course`（`endSlot` 派生）、`Term`、`Exam`、`Grade`、`Periods`、`CourseBlock`、`Conflict`。
- `domain/calculator`：`Weeks.parse`、`ScheduleMath`（连堂合并 / 周次换算 / 冲突 / 考试裁切）、`GradeCalculator`（两套绩点办法）、`ExamCountdown`。
- Room 建到 v2：七张表、三个索引、`MIGRATION_1_2`（非破坏）；三个 Room 仓储替换掉 Demo 数据。
- 单测 85 条（Java 31 + Kotlin 54），CI 全绿。

**验收结果**：`ARCH_STRICT=1` 0 失败；Debug / Release 构建成功；lint 0 error；与旧 JS 的规则差异 3 处已记录（周次集合比较、负数周次取整、官方 GPA 未接）。解析器对拍用「真实教务页面样本 + 手工构造数据」的用例，在阶段 3 内完成。

### 阶段 3 · 首启初始化与原生同步（规模 L，6–9 天）

这是最关键的一段：**没有迁移，首启必须靠自己把数据从教务系统拿回来**。

第一轮现状审查与接口验证方案见 `docs/stage3-audit.md`。

阶段 3 内部分五轮：**2a 网络底座（已完成）** → **2b 认证（已完成）** → **3a 解析器（已完成）** → **3b 原生登录 UI（已完成）** → **3c 初始化与课表主线（已完成）**；真机真实账号验证留待人工验收。

- **2b 已完成**：`CasLogin`（登录页解析 / 表单构造 / 响应分类）、`AuthManager`（登录与 `homeExt.action` 探测）、`AuthRepository` 门面；MockWebServer 与合成 HTML 覆盖成功、凭据错误、验证码、限流、协议变化、网络与存储失败。当时未实现首启清理、静默重登、登录 UI 与初始化状态机（3b / 后续）；首启清理由 3c 修正补齐。

- **3a 已完成**：`HomeParser`、`SemesterParser`、`GridParser`、`GradeParser`、`ExamParser` 五个纯函数解析器，配 `HomeInfo`、`Semester`、`StudentIds`、`GradeRow` 中间模型；所有接收 HTML 的入口统一检测 CAS 登录页；合成 HTML 覆盖正常、空列表、缺字段、限流、登录页与异常结构；`GridParser` / `ExamParser` 用 Node 执行旧版 `parse.js` 对拍。未做空教室 `RoomParser`、`AcademicRepository` 与真实教务请求。

- **3b 已完成**：新增 `feature/auth` 的 `LoginScreen`、`LoginViewModel`、`LoginUiState`；`ShellActivity` 启动进入原生登录页，经 `AppGraph.authRepository` 调用 `AuthRepository.login()`，按 `LoginFailureKind` 显示六类中文提示，成功后清空密码并显示认证成功状态。3b 结束时尚未接入初始化状态机与主界面切换。

- **3c 已完成**：新增 `InitRepositoryImpl`、`BootstrapViewModel`、`InitScreen`，登录成功后复用同一 CAS 会话读取 `homeExt.action`、学期列表、课表表单与学生 id、课表 POST；核心数据在单事务写入 Room，写库成功后才写 `init.*` / `sync.lastAt` 标记；`INITIALIZED` 冷启动直接读 Room，`INCOMPLETE` 续跑，失败按会话、网络、存储、限流、协议、空课表、数据库分类且不覆盖旧数据。`TimetableScreen` 改为七天纵向原生课表主页，支持手动刷新、周次切换和失败 / 会话失效横幅；`ShellActivity` 用 SPLASH / LOGIN / INITIALIZE / TIMETABLE 根状态闸门，五个 tab 仍由 `AppNavHost` 承载。修正轮次补齐停课标记的 Room 持久化与停课视觉，并在首次认证前一次性清理 CookieJar 内存/持久化及 `jar` / `jar_v2` / `pwd`。未实现记住密码、自动重登、成绩 / 考试同步、提醒与完整设置迁移。

以下为后续轮次的设计目标（3c 已落地核心课表主线）：

- `InitRepository`（阶段 3c 实现为 `InitRepositoryImpl`）：三态判定（`NOT_INITIALIZED` / `INCOMPLETE` / `INITIALIZED`），条件同时看 DataStore 标记与库内实际数据（见 `INITIALIZATION.md` 第 2 节）。
- **核心 / 可选的划分必须先落地**：核心 = `home` + 学期 + 课表（≥ 1 门课），可选 = 成绩 / 考试 / 快照 / 提醒；状态只由核心决定，可选失败只写 `sync.pendingSteps`（见 `INITIALIZATION.md` 2.1 与 4.2）。3c 只实现核心；可选步骤仍待后续。
- `feature/init`：3c 已落地最小初始化页（进度 + 核心失败重试 + 会话失效重新登录），不做完整业务 UI；覆盖安装后仍落在登录 / 初始化页，不展示空白课表。
- **首次登录必须显式**：清 `SecureStore("jar")` / `("jar_v2")` / `("pwd")`，不预填密码、不自动提交；静默重登只允许出现在 `INITIALIZED` 之后（见 `INITIALIZATION.md` 2.5）。3c 修正已实现首次认证前的一次性清理（含 CookieJar 内存与持久化），但仍不读取、不保存密码。
- **重启不重复登录**：`INITIALIZED` 直接进主界面；`INCOMPLETE` 先用现有会话续跑，会话失效时必须要求用户显式登录，**不得读取已保存密码静默重登**（见 `INITIALIZATION.md` 2.3）。
- 旧认证清理：`FirstAuthCleanup` 在首次 CAS 登录请求前清 CookieJar 内存/持久化，并删除 `SecureStore("jar")` / `("jar_v2")` / `("pwd")`；不动 localStorage。一次性标记写在 DataStore，失败不继续登录。
- `AcademicClient`（OkHttp，`followRedirects(false)`）+ 301/302/303/307/308 显式处理，307/308 保留方法与请求体。
- `PersistentCookieJar`：属性保留、加密落盘、会话恢复；`CasCrypto` 复刻 AES-128-CBC + 64 位随机前缀。
- 五个解析器：`HomeParser`、`SemesterParser`、`GridParser`、`GradeParser`、`ExamParser`（规则从 `index.html` 与 `assets/js/parse.js` 迁，不重写语义）。
- 同步写库：核心走单事务、`replaceTerm` 覆盖、先库后标记；可选步骤独立事务、失败不回滚核心（见 `INITIALIZATION.md` 第 4 节）。
- 主界面可选同步的重试入口：banner 与设置页两个入口，共用一条重试路径（见 `INITIALIZATION.md` 4.1）。
- `WidgetSnapshotWriter` 首次按契约写快照（仅核心同步成功后；失败记 `pending=widget`，不降级状态）。

**验收**：`INITIALIZATION.md` 第 11 节的 16 条真机用例全过；真实账号在真实教务环境完成登录并同步核心课表（**3c 后由人工执行**）；四类异常（密码错 / 网络 / 会话失效 / 页面结构变化）都有可读提示；覆盖安装后旧数据未被读也未被删；成绩 / 考试等可选步骤失败时能进主界面且状态不降级；杀进程、断网、单接口失败下 `init.state` 与 `sync.pendingSteps` 都不失真。

### 阶段 4 · Compose 业务页面（规模 L，8–12 天）

阶段 3 只交付最小初始化页与登录页；完整业务页面在本阶段实现。

- 五个 tab：课表（7×12 网格、切周、课程详情、考试叠层）、空教室、成绩（GPA / 加权均分 / 分数段 / 趋势 / 目标绩点）、考试、设置。
- 手动补课 / 调课 / 停课、隐藏格、周六周日开关：数据由用户重建，写入 `manual_changes` / `hidden_cells`。
- 外观页：上方固定预览 + 下方滚动设置，37 项全部落到 `AppTokens`。
- 深浅色与跟随系统；`AppTokens` 单点驱动。

**验收**：第 3 节验收基线的 1–4、7–8 项（课表 / 空教室 / 成绩 / 考试 / 数据 / 外观）逐条与旧版对齐；视觉差异单独记录。

### 阶段 5 · 系统能力（规模 L，5–8 天）

- 提醒：`AlarmManager` 精确闹钟、系统闹钟模式、考试提醒、`BootReceiver` 与时间/时区变化重排。
- 日历写入（课程 `NEUQ-TT|C|` / 考试 `NEUQ-TT|E|` 前缀清理不变）、ICS 导出、分享长图。
- 更新检查与 APK 安装（镜像仍由 `BuildConfig.UPDATE_MIRRORS` 注入）。

**验收**：同一账号同一时刻，新旧版本排出的闹钟数量、触发时间、通知文案一致；日历写入条数与清理范围一致；分享图与导出文件可被系统识别；四个桌面组件在新快照下显示正确（`week` / `days[].w` / `exams` 契约测试）。

### 阶段 6 · 移除 H5 与发布（规模 M，2–4 天）

- 删 `assets/index.html`、`assets/js/*`、`LocalServer`、`Bridge*`、`MainActivity.java`；`tools/baseline/` 下只保留 `collect-device.sh`（当前真机采集脚本），`tools/parity/` 属于现行资产。
- 清 lint baseline（226 条，逐条判断保留或修复，不整份删除）。
- 开 R8 + 资源压缩，实测体积与启动耗时。
- 回归矩阵：API 31 / 33 / 35 各装一次（minSdk 已提升到 31），覆盖首启初始化、登录、同步、提醒、组件、日历。

**验收**：`grep -r "WebView\|JavascriptInterface" android/` 为空；签名证书不变可覆盖安装；首启流程在干净安装与覆盖安装两种情况下都正确；出正式包。

## 5. 风险与对策

| 风险 | 影响 | 对策 |
| --- | --- | --- |
| APK 体积从 349 KB 涨到数 MB | 用户可感知 | R8 + 资源压缩 + 依赖裁剪；按阶段实测记录，不给口头承诺 |
| Compose 模糊 ≠ CSS `backdrop-filter` | 「液态玻璃」观感偏差 | minSdk 已到 31，无 API 分档；但仍需背景分层 + `graphicsLayer` 组合，并在阶段 1 做逐项视觉对照（`docs/glass-parity.md`） |
| 教务重定向语义（307/308 保 POST） | 登录/同步静默失败 | 关掉自动跟随，自写重定向状态机，按 5 种状态码写用例 |
| Glance 不是完整 Compose | 组件迁移超预期 | 组件单独一个里程碑，先只换数据源，不并入主阶段 |
| 覆盖安装后用户以为「数据丢了」 | 差评、误判为 bug | 首启页与更新说明写清「需重新登录、需重设个性化」，初始化页显示来源是教务同步 |
| 教务接口改版 / 出现验证码 | 无法纯原生登录 | 阶段 3 先打点验证 10 项未验证能力（`INITIALIZATION.md` 5.1），任一不通过就退回「内嵌登录页 + 抓取」方案并重估工期 |
| 校外 / 非校园网无法直连教务 | 首启失败率高 | 明确错误文案 + 重试；评估是否需要在文档里说明网络前提 |
| 快照漏字段（`total`/`sid`/`exams`/`days[].w`） | 组件空白、考试不显示 | 结构化契约测试 + 阶段 3 真机快照对拍，不以 grep 字段名为准 |
| 部分同步失败被当成「课表为空」 | 虚假空数据 | 铁律：失败不写空表、不写 `INITIALIZED`（`INITIALIZATION.md` 第 4 节） |
| 精确闹钟政策（Android 12+/14） | 提醒不响 | 保持现有 `USE_EXACT_ALARM` + `SCHEDULE_EXACT_ALARM` 双声明与降级路径，逐机型验证 |
| 缺失 JS 侧护栏 | 结构劣化无人拦 | 阶段 1 起加 Kotlin 侧检查（单文件行数、`domain` 不得 import `android.*`） |

## 6. 交付物

```
REFACTOR_PLAN.md   ← 本文：映射、基线、阶段、验收
ARCHITECTURE.md    ← 分层、包结构、状态契约、令牌映射、桥方法落点、网络与认证复用
INITIALIZATION.md  ← 首启初始化状态机、失败矩阵、认证清理、组件与提醒兼容、Room/DataStore 契约、CAS/EAMS 语义与未验证项
docs/BASELINE.md、bridge-inventory.md、acceptance-baseline.md、
     glass-parity.md、widget-snapshot-contract.md、回归矩阵.md
tools/arch-check.sh、tools/check-structure.sh、tools/test/widget-snapshot.test.js
tools/parity/             ← 解析器对拍：真实教务页面样本 + 手工构造数据
```

不建议一次性让 Agent 全量改写。按阶段推进，每个阶段都有可安装的产物和可核对的数字，才不会出现「重构三个月、功能掉一半」的结果。

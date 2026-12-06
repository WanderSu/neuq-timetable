# 东秦课表 · 原生架构（Kotlin + Jetpack Compose）

> 目标：把「Java 壳 + 单文件 H5」演进成 Kotlin + Compose 的原生应用：**应用 ID 与签名不变，新版自己产生的数据不丢**；功能按阶段逐步迁完，阶段 6 之前旧 H5 仍随包发布。
> 本文只描述结构与契约，具体实施步骤见 `REFACTOR_PLAN.md`，首启初始化与数据策略见 `INITIALIZATION.md`。
> 已定策略：**不迁移旧版业务数据**——旧 localStorage 与旧 SharedPreferences 里的业务数据一律**不读、不删、不覆盖**；覆盖安装后由用户**显式登录一次**，课表 / 成绩 / 考试从教务系统重新拉取，个性化项由用户重新设置（影响面见 `INITIALIZATION.md` 第 1 节；允许触碰的旧存储只有本文第 10 节的三类）。

## 1. 改造起点（现有工程的真实数字）

| 项目 | 现状 |
| --- | --- |
| 应用层 | `assets/index.html` 5,003 行 + `assets/js/` 7 个文件共 1,171 行（core / schedule / parse / chart / calendar-ui / look-preview / changelog） |
| 原生层 | `java/com/neuq/tt/` 26 个 Java 文件，共 5,144 行（`Bridge.java` 已顶到 1,000 行硬上限） |
| JS 桥 | 40 个注解入口 / 39 个唯一方法名（`shareScreenshot` 两个重载）；`BridgeContract` 与 `core.js` 按名字各登记 39 个，三处一致 |
| 存储 | 旧 localStorage 业务键（`neuq_app_v1` / `neuq_cfg_v1` / `neuq_app_bak_<tag>` / `neuq_seen_ver` / `neuq_had_pwd` / `neuq_pwd`）；桌面组件另读一份 SharedPreferences 快照 —— **新版对以上全部不读**，只保留组件快照的写入 |
| 构建 | AGP 8.6.1 / Gradle 8.7 / JDK 17 / compileSdk 35 / minSdk 31 / targetSdk 35，**零第三方运行时依赖** |
| 产物 | release APK 349,988 字节（6.5.1-beta6），R8 关闭，签名证书 SHA-256 `1a3328e4…dd358` |
| 测试 | JS 71 条（`tools/test/*.test.js`，8 个文件）；JVM 单测 85 条（Java 31 + Kotlin 54）。beta6 基线时为 59 条 / 31 条 |
| 系统组件 | 2 个 Activity、4 个 AppWidget Receiver、2 个 RemoteViews Service、1 个 ExportProvider、11 项权限 |

这套结构能跑，但三件事已经到极限：单文件 H5 每次改动都要腾行数、桥方法只能靠字符串名对齐、桌面组件的数据得由 JS 反向写入。

## 2. 目标分层

```
┌───────────────────────────────────────────────┐
│ feature（Compose 页面 + ViewModel）            │  feature/timetable、classroom、grades…
│   UiState ↑        ↓ Event                     │
├───────────────────────────────────────────────┤
│ domain（纯 Kotlin：模型 / 计算 / 用例 / 仓储契约）│  不 import android.*、androidx.*
│   Course、GradeCalculator、ScheduleCalculator  │
│   repository/（接口，不含实现）                 │
├───────────────────────────────────────────────┤
│ data（仓储实现 / 网络 / 本地）                  │  Room、DataStore、OkHttp
├───────────────────────────────────────────────┤
│ core（数据库、网络、设计系统、通用工具）         │  被 data 与 feature 共用
├───────────────────────────────────────────────┤
│ platform（系统能力：闹钟、通知、组件、日历、导出）│  依赖 domain 模型，反向不成立
└───────────────────────────────────────────────┘
```

**依赖方向（硬规则）**

- `feature → domain`：页面与 ViewModel 只依赖 `domain/model`、`domain/usecase` 与 `domain/repository` 的**接口**。
- `data → domain`：仓储实现放在 `data/repository/*Impl`，实现 `domain/repository` 的接口；`data` 依赖 `core/database`、`core/network`。
- `domain` 只依赖 Kotlin 标准库：不依赖 `data`、`platform`、`feature`、`core`，也**不 import `android.*` / `androidx.*`**，保证能在纯 JVM 单测里跑。
- `platform → domain` + `data` 的只读接口；`core/designsystem` 只被 `feature` 引用，不反向。
- 禁止表：`feature ✗→ data`（只认接口，不认实现）、`feature ✗→ platform`、`data ✗→ feature/platform`、`platform ✗→ feature`。

**为什么 Repository 接口必须放 `domain/repository`**：接口若放在 `data`，`feature` 拿接口就等于 `feature → data`，`domain/usecase` 编排仓储时又会被迫依赖 `data`，前面那条「domain 不依赖 data」立刻自相矛盾。把契约定义在 `domain`（依赖倒置）、实现放 `data`，`feature` 与 `usecase` 就只朝内依赖，替换存储实现时上层零改动。`tools/arch-check.sh` 会按包前缀检查这条，而不是只看文档。

## 3. 包结构（目标态）

```
com.neuq.tt
├── NEUQApplication.kt          # Application：初始化 DB、Settings、提醒重排
├── ShellActivity.kt            # Compose 入口（Manifest 的 launcher），setContent { AppNavHost() }
├── MainActivity.java           # 暂留的旧 WebView Activity（exported=false，无入口），阶段 6 删除
├── core
│   ├── designsystem/{Theme.kt, Tokens.kt, GlassCard.kt, GridCell.kt}
│   ├── database/{AppDatabase.kt, Converters.kt, dao/{CourseDao,GradeDao,ExamDao,TermDao,ManualDao}.kt}
│   ├── datastore/{SettingsStore.kt, SettingsKeys.kt}
│   ├── network/{AcademicClient.kt, RedirectPolicy.kt, PersistentCookieJar.kt, CasCrypto.kt, SecureStoreCookieStorage.kt, NetworkException.kt, CasLogin.kt, AuthManager.kt}
│   └── common/{TimeUtils.kt, Versioning.kt, SafeLog.kt}
├── domain
│   ├── model/{Course.kt, Term.kt, Exam.kt, Grade.kt, GradeRow.kt, HomeInfo.kt, Semester.kt, StudentIds.kt, ManualChange.kt, HiddenCell.kt, AppSettings.kt, Classroom.kt, InitState.kt}
│   ├── repository/{TimetableRepository.kt, GradeRepository.kt, ExamRepository.kt, ClassroomRepository.kt, SettingsRepository.kt, AuthRepository.kt, InitRepository.kt}  # 只有接口
│   ├── calculator/{ScheduleCalculator.kt, GradeCalculator.kt, TrendCalculator.kt, SlotMath.kt}
│   └── usecase/{InitializeApp.kt, SyncTimetable.kt, SyncGrades.kt, SyncExams.kt, SearchClassrooms.kt, BuildCalendarEvents.kt, ExportIcs.kt, BackfillTargetGpa.kt}
├── data
│   ├── repository/{TimetableRepositoryImpl.kt, GradeRepositoryImpl.kt, ExamRepositoryImpl.kt, ClassroomRepositoryImpl.kt, SettingsRepositoryImpl.kt, AuthRepositoryImpl.kt, InitRepositoryImpl.kt}
│   ├── remote/{AcademicParseException.kt, HtmlText.kt, HomeParser.kt, SemesterParser.kt, GridParser.kt, GradeParser.kt, ExamParser.kt, RoomParser.kt}
│   └── local/{WidgetSnapshotWriter.kt, PrefsBridge.kt}
├── feature
│   ├── init/{BootstrapViewModel.kt, InitScreen.kt}      # 首启闸门：登录 + 首次同步 + 失败重试
│   ├── timetable/{TimetableScreen.kt, TimetableViewModel.kt, TimetableUiState.kt, CourseDetailSheet.kt}
│   ├── classroom/{ClassroomScreen.kt, ClassroomViewModel.kt}
│   ├── grades/{GradesScreen.kt, GradesViewModel.kt, TrendChart.kt, TargetGpaCard.kt}
│   ├── exams/{ExamsScreen.kt, ExamsViewModel.kt}
│   ├── settings/{SettingsScreen.kt, AppearanceScreen.kt, AppearancePreview.kt, SettingsViewModel.kt, AboutScreen.kt}
│   └── auth/{LoginScreen.kt, LoginViewModel.kt, LoginUiState.kt}  # 3b 原生 CAS 登录页
└── platform
    ├── reminder/{ReminderScheduler.kt, ReminderReceiver.kt, ExamReminderScheduler.kt, BootReceiver.kt}
    ├── widget/{WidgetSnapshot.kt, TodayWidget.kt, DaysWidget.kt, WeekWidget.kt, ExamWidget.kt, WidgetPreviewActivity.kt}
    ├── calendar/{CalendarWriter.kt}
    └── export/{IcsWriter.kt, ShareImage.kt, UpdateInstaller.kt, FileProvider.kt}
```

> 当前已落地（71 个 `.kt` + 26 个 `.java`）：`core/{database,datastore,designsystem,navigation,network}`、`data/{local,repository,remote}`、`domain/{calculator,model,repository}`、`feature/{auth,init,timetable,settings,placeholder}`、`platform/widget`，根级 `AppGraph.kt` / `NEUQApplication.kt` / `ShellActivity.kt` 与旧 Java 类并存。`platform/reminder` 等目录在后续阶段按计划补，未落地前本节即目标态。

**为什么暂时不分多模块**：当前 97 个源码文件、页面数还在增加，拆 module 只会增加构建与版本管理成本。用包边界 + 依赖方向约束（`tools/arch-check.sh` 已在 CI 守）即可获得同样的收益，等代码量过万行再拆。

## 4. 状态与事件契约

单向数据流，UI 只读状态、只发事件。

```kotlin
@Immutable
data class TimetableUiState(
    val term: Term? = null,
    val week: Int = 1,
    val days: List<DayColumn> = emptyList(),   // 已按 showSat/showSun 裁好
    val courses: List<CourseBlock> = emptyList(),
    val exams: List<ExamBlock> = emptyList(),
    val loading: Boolean = false,
    val banner: Banner? = null                  // 同步结果 / 错误，一次性消费
)

sealed interface TimetableEvent {
    data class SelectWeek(val week: Int) : TimetableEvent
    data object Sync : TimetableEvent
    data class OpenCourse(val id: Long) : TimetableEvent
    data object DismissBanner : TimetableEvent
}
```

```kotlin
class TimetableViewModel(repo: TimetableRepository, settings: SettingsRepository) : ViewModel() {
    private val events = MutableSharedFlow<TimetableEvent>()
    val state: StateFlow<TimetableUiState> = combine(repo.observeBlocks(), settings.flow, events)
        .map { … }                                  // 纯函数：周次裁剪、隐藏格过滤、考试叠加
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimetableUiState())
}
```

规则：

1. ViewModel 里不放 Android Context（要 Context 的走 `platform` 或注入 application 级单例）。
2. `Banner` 这类一次性消息用事件消费（`Channel` / `SharedFlow`），不进 `UiState` 常驻。
3. 所有列表型状态 `ImmutableList`，避免 Compose 无谓重组。
4. 计算（周次、冲突、GPA）全部在 `domain` 里，ViewModel 只做编排——这与现在 `schedule.js` / `core.js` 的分工一致。

## 5. 导航

阶段 3c 的实际入口是 `ShellActivity` 的根状态闸门，`AppNavHost` 只在 `TIMETABLE` 目的地挂载：

```
ShellActivity
├── SPLASH        （读取本地初始化状态）
├── LOGIN         （原生 CAS 登录页）
├── INITIALIZE    （首次同步 / 续跑 / 失败重试）
└── TIMETABLE → AppNavHost（Scaffold + NavigationBar）
    ├── timetable             tab 1
    ├── classroom             tab 2
    ├── grades                tab 3
    ├── exams                 tab 4
    └── settings              tab 5
        ├── appearance        （二级页：上方固定预览 + 下方可滚动设置）
        ├── about / update
        └── account
```

- 五个 tab 用 `NavHost` 的同一层目的地，`popUpTo(startDestination)` + `saveState`，保留各 tab 的滚动位置。
- 「外观设置」保持现在的产品形态：**上方固定课表缩略预览，下方可滚动的设置项**，预览复用同一个 `Compose` 组件（`AppearancePreview`）而不是另画一套。
- 返回键语义与当前一致：二级页优先关闭（交给 `NavController` 的 `popBackStack`），退到 tab 根再退出应用。
- **首启闸门不是登录页的别名**：`INITIALIZE` 承担「登录成功后的首轮核心同步 + 失败重试」，成功后不再回到这里；会话失效后 `relogin()` 只切回 `LOGIN`，不自动登录、不读取保存的密码。
- 闸门的判定不看导航参数，只看 `InitRepository.state`（DataStore 的 `init.*` 与库内实际数据，见 `INITIALIZATION.md` 第 2 节），避免「用户杀进程后卡在空课表」。

## 6. 设计系统映射（把现有 CSS 变量搬成 Compose 令牌）

现在的外观设置是通过 CSS 变量（`--tt-days`、`--tt-cell-h`、`--tt-ui-text`、`--tt-surface`、`--v5-card` 等）驱动的，这套「一处改、全页跟」的做法必须在 Compose 里换成等价的令牌对象，否则 37 个外观项的语义会散掉。

| 现有 CSS / 配置 | Compose 令牌 | 说明 |
| --- | --- | --- |
| `--tt-surface` | `AppTokens.surface` | 用户背景（纯色 / 图片 + 遮罩），由 `bgMode` 计算 |
| `--v5-card` | `AppTokens.card` | 卡片底色，浅色 72% / 深色 58% 不透明度 |
| `--text` / `--muted` | `AppTokens.textPrimary` / `textSecondary` | |
| `--tt-ui-text` / `--tt-time-text` | `AppTokens.gridText` / `gridTimeText` | 界面文字色、节次文字色 |
| `cellH`（46） | `AppTokens.cellHeight.dp` | 网格行高 |
| `cellRadius`（5） | `AppTokens.cellCorner.dp` | 课程块圆角 |
| `cellOpacity` / `nonWeekOpacity` | `AppTokens.cellAlpha` | 课程块与「非本周」淡化 |
| `headFont`（12）/ `courseFont`（10） | `AppTokens.headFont` / `courseFont` | 字号 `sp` |
| `cardAlpha` | `AppTokens.cardAlpha` | 卡片不透明度滑块 |

实现方式：`CompositionLocal` 下发整个 `AppTokens`，主题切换只需换一份 `AppTokens`，与现在的「改一个 CSS 变量全页变」等价。

```kotlin
@Immutable
data class AppTokens(
    val surface: Brush, val card: Color, val cardAlpha: Float,
    val textPrimary: Color, val textSecondary: Color,
    val gridText: Color, val gridTimeText: Color,
    val cellHeight: Dp, val cellCorner: Dp, val cellAlpha: Float,
    val headFont: TextUnit, val courseFont: TextUnit
)
val LocalTokens = staticCompositionLocalOf { LightTokens() }
```

**「液态玻璃」的现实差距**：现在卡片质感来自 CSS 的 `backdrop-filter` 模糊 + 渐变描边。`minSdk` 已提升到 31，Compose 侧 `Modifier.blur` / `RenderEffect` 全档可用，**不存在按 API 分档的降级分支**；但两者渲染结果并不等价：CSS `backdrop-filter` 采样的是背后已绘制的内容，而 Compose 的 `blur` 只作用于自身绘制层，要接近原效果得把背景层单独包进 `graphicsLayer` 再叠加，且低端 GPU 上有性能开销。因此仍必须在阶段 1 做视觉对照（对照表见 `docs/glass-parity.md`），不能默认「Compose 里长得一样」。

## 7. 技术栈与版本（建议矩阵，实施首日必须实测解析）

| 领域 | 选型 | 备注 |
| --- | --- | --- |
| 语言 | Kotlin 2.0.x | 与 AGP 8.6.1、Gradle 8.7 兼容 |
| UI | Compose BOM（1.7.x 系列）+ `org.jetbrains.kotlin.plugin.compose` | Kotlin 2.0 起 Compose 编译器随 Kotlin 版本走 |
| 设计 | Material 3（`androidx.compose.material3`） | 只当基础组件，视觉仍由 `AppTokens` 决定 |
| 导航 | Navigation Compose | 二级页用 `popBackStack` 替代当前的 `__backPressed` 桥 |
| 数据库 | Room + KSP | 课程、成绩、考试、手动改动、学期 |
| 配置 | DataStore（Preferences） | 37 个外观 / 提醒字段 |
| 网络 | OkHttp 4.x + 自建 CookieJar | 不引 Retrofit，教务的重定向与 POST 保持语义需要显式控制 |
| 异步 | Coroutines + Flow | |
| 图片 | Coil | 目前只有背景图与分享长图用到 |
| 后台 | WorkManager（仅非精确刷新） | 精确闹钟仍走 `AlarmManager` |
| 构建 | Gradle Kotlin DSL + Version Catalog | 现在已是 `.kts`，只需加 `libs.versions.toml` |
| DI | 先手写容器，暂不引 Hilt | 应用规模用不上，避免注解处理拖慢构建 |

版本表只是起点；实际要按「Kotlin ↔ Compose 编译器 ↔ AGP ↔ Gradle」四者联动验证，任何一处错配都会在 `:app:compileReleaseKotlin` 阶段直接失败。

## 8. 现有桥方法在原生架构里的落点

39 个桥方法（40 个注解入口）按职责归位，逐条明细见 `docs/bridge-inventory.md`：

| 组 | 桥方法 | 新位置 |
| --- | --- | --- |
| 登录认证 | `loginForm`、`logout`、`savePassword`、`getSavedPassword`、`hasSavedPassword`、`clearSavedPassword` | `AuthRepository` + `SecureStore`（Keystore 不变） |
| 教务请求 | `request` | `NeupApi` / `AcademicClient` |
| 缓存与清理 | `clearCache`、`clearAllLocalData` | `Repository` + `SettingsRepository` |
| 主题与外观 | `isSystemDark`、`isReduceMotion`、`setThemeMode`、`setTheme` | `SettingsRepository`（系统深色用 `isSystemInDarkTheme`） |
| 通知权限 | `requestNotifPermission`、`notifStatus`、`openNotifSettings`、`testNotification` | `platform/reminder` |
| 提醒调度 | `scheduleReminders`、`remindersStatus`、`scheduleExamReminders`、`testExamNotification` | `ReminderScheduler` / `ExamReminderScheduler` |
| 省电与自启 | `isIgnoringBatteryOptimizations`、`requestIgnoreBatteryOptimizations`、`openAutoStartSettings`、`openBatteryOptimizationSettings`、`openExactAlarmSettings` | `PowerSettings`（保留现有实现，改成 Kotlin） |
| 日历 | `createCalendarEvents` | `CalendarWriter`（`kind` 分课程 / 考试，`NEUQ-TT\|C\|` / `NEUQ-TT\|E\|` 前缀清理不变） |
| 桌面组件 | `updateWidget`、`widgetLog`、`clearWidgetLog`、`probeWidget`、`restoreWidget`、`openWidgetPreview` | `WidgetSnapshotWriter` + `platform/widget` |
| 分享与导出 | `shareScreenshot`、`exportFile` | `ShareImage` / `IcsWriter` |
| 更新 | `config`、`installUpdate`、`openChannelSettings` | `UpdateInstaller`（镜像与仓库仍由 `BuildConfig` 注入） |
| 版本 | `versionName` | `BuildConfig.VERSION_NAME` |

桥层的替代物是**接口 + 依赖注入**，而不是「保留一个隐形的 JS 桥」。原生化完成的标志就是这 39 个方法名全部消失。

## 9. 桌面组件的过渡策略（关键）

现在 `WidgetData.load()` 从 SharedPreferences 读一份 JS 写出的快照，四个组件与 `WidgetRow` / `Painter` 全部基于它。这条链路的好处是**组件与数据源解耦**。

因此重构的第一阶段不必碰组件：

1. 新架构里由 `WidgetSnapshotWriter` 继续写同一份 SharedPreferences（`neuq_widget` / 键 `data`），根字段 `week`、`total`、`sem`、`sid`、`days[].date`、`days[].w`、`days[].items[]`、`exams[]` 与字符串格式全部保持，完整契约（含缺失默认行为与读取方）见 `docs/widget-snapshot-contract.md`；
2. 四个 RemoteViews 组件零改动即可继续工作；
3. 等 Compose 页面稳定后，再评估迁到 Glance（Glance 不是完整 Compose，`WidgetRow` 这类自绘逻辑仍需重写，属于独立工作量）。

这条策略能把「重构期组件挂掉」的风险直接消掉。

## 10. 旧存储的接触面（硬边界）

覆盖安装后旧数据物理上仍在设备上（本版不读取、不清理）。新版只允许在下列三类场景触碰旧存储，**读的是状态位、写的是新生成的内容，绝不复用旧业务数据**：

| 允许 | 具体动作 | 为什么必须做 |
| --- | --- | --- |
| 认证状态清理 | 删除 `SecureStore("jar")`、`SecureStore("jar_v2")` 与 `SecureStore("pwd")`；通过同一个 `PersistentCookieJar` 实例执行 `clear()`，同时清内存与持久化 Cookie；不再读取 `neuq_cookies.xml` 的 `theme_mode` | 旧 jar 的域名与加密上下文都可能失效；新版 `jar_v2` 也必须清掉才能保证首启显式登录；`pwd` 常驻会让「首次必须显式登录」形同虚设 |
| Widget 快照更新 | 仅在新架构核心同步**完整成功**后，按 `docs/widget-snapshot-contract.md` 覆写 `neuq_widget` / 键 `data` | 四个 RemoteViews 组件只认这一份快照；不写就等于组件永远停在旧账号数据 |
| 提醒重排 | 首启成功后按新数据重排，覆盖 `neuq_reminders.xml` / `neuq_exam_reminders.xml` 里的记录 | 旧闹钟指向旧课程，不重排会按旧课表响 |

认证清理只在**本次安装的首次初始化**执行一次；实现为 `FirstAuthCleanup` 在首次 CAS 登录请求前运行，成功写 `auth.firstCleanupAt`，失败返回 `STORAGE` 且不继续登录；之后的失败重试不得再次无条件清除刚建立的 Cookie 与密码（`INITIALIZATION.md` 2.5）。

禁止清单：

1. **不读旧业务数据**：`neuq_app_v1`、`neuq_cfg_v1`、`neuq_app_bak_*`、`neuq_seen_ver`、`neuq_dev_widget`，以及旧 WebView 的 localStorage——不解析、不回填、不做兼容读。
2. **不写旧业务键**：不把新版数据塞进旧键「借壳」，也不用旧键当缓存。
3. **不用旧数据参与初始化判定**：判定只看新库与 `init.*`（`INITIALIZATION.md` 第 2 节），「设备上有旧数据」不构成已初始化。
4. **不清理**：除上表三项外，不删除旧 localStorage、不改写 `neuq_app_bak_*`，保证回退旧版仍能读到自己的数据。

## 11. 不可退让的约束

1. `applicationId = "com.neuq.tt"`、签名证书保持不变，否则老用户无法覆盖安装；`minSdk` 已按要求提升到 31（Android 12），低于该版本的设备不再支持。
2. 不进任何自建后端：教务数据继续由客户端直连（CAS + EAMS）。
3. 精确闹钟、系统闹钟模式、开机重排、考试提醒的行为与现在一致（这部分是长期真机调出来的，不以「架构更现代」为由简化）。
4. 五个 tab 的功能清单以当前版本为验收基线（详见 `REFACTOR_PLAN.md` 第 3 节）。
5. **不迁移旧数据**：不读、不删旧 localStorage 与旧 prefs 的业务数据，唯一例外是第 10 节列出的三项（认证清理、组件快照覆写、提醒重排）；首启必须真实登录并真实拉取，禁止用空表或假数据把状态标成已初始化。
6. 网络与认证沿用旧语义（CAS 加密、重定向状态机、静默重登），不得为了「更现代」换成另一套流程；详见第 12 节。

## 12. 网络与认证：可复用的旧资产

旧实现没有独立网络层，协议语义散在 `Bridge.java`（`doRequest`、`CookieJar`、`SecureStore`）与 `assets/index.html`（`login`、`ensureSession`、`fetch*`）里。原生化时**复用的是语义，不是代码形态**：

| 语义 | 必须保持的细节 | 新位置 |
| --- | --- | --- |
| 重定向 | 不自动跟随；最多 9 跳；301/302/303 转 GET；**307/308 保留方法与请求体**；Location 按标准解析；**只允许 `http://ids.neuq.edu.cn:80` 与 `http://jwxt.neuq.edu.cn:80` 两个精确 origin，非默认端口/HTTPS/跨域一律拒绝，HTTPS→HTTP 降级拒绝** | `core/network/AcademicClient` + `RedirectPolicy` |
| 请求头 | 固定移动端 UA、`Accept-Encoding: identity`（避免 gzip 解不开）、`zh-CN` | 同上 |
| 正文编码 | **始终 UTF-8**，与旧版 `Bridge.readAll()` 一致；不按 `Content-Type: charset` 解码 | 同上 |
| Cookie | Domain/Path/Expires/Secure/HttpOnly 全保留；按 host + path 匹配；Secure 只走 HTTPS；**Domain 只接受与请求 host 完全一致，`Domain=neuq.edu.cn` 这类父域 Cookie 直接丢弃**；密文存 `SecureStore("jar_v2")`，不读旧 `jar` | `core/network/PersistentCookieJar` |
| CAS 加密 | AES-128-CBC，key = iv = `pwdDefaultEncryptSalt` 前 16 字节；明文 = 64 位随机前缀 + 密码；PKCS#7；Base64 | `core/network/CasCrypto` |
| 登录表单 | `username` / `password` / `lt` / `dllt=userNamePasswordLogin` / `execution` / `_eventId=submit` / `rmShown=1` / `captchaResponse=` | `core/network/CasLogin`（构造）+ `AuthManager`（提交） |
| 失败识别 | 响应 URL 含 `authserver` 或正文含 `pwdDefaultEncryptSalt`；另单独识别验证码 / 限流 / 协议变化 / 网络 / 存储失败 | 同上 |
| 会话判定 | `homeExt.action` 200、非登录页、长度 > 200、不含「请不要过快点击」；网络异常单独归 `Unavailable` | `core/network/AuthManager`（`AuthRepository` 门面） |
| 静默重登 | **仅 `INITIALIZED`**：请求落到登录页时先用已存密码重登一次，再提示用户；`NOT_INITIALIZED` / `INCOMPLETE` 一律要求显式登录 | `AuthRepository` |

接口清单、参数与「尚未验证」的 10 项见 `INITIALIZATION.md` 第 5 节。验证方式是新版登录界面完成后由用户在真机手动登录；不抓包、不以自动化测试代替真实服务器验证。

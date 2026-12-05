# 东秦课表 · 原生架构（Kotlin + Jetpack Compose）

> 目标：把当前「Java 壳 + 单文件 H5」演进成 Kotlin + Compose 的原生应用，**功能不减、数据不丢、签名不变**。
> 本文只描述结构与契约，具体实施步骤见 `REFACTOR_PLAN.md`，数据搬迁见 `MIGRATION.md`。

## 1. 迁移起点（现有工程的真实数字）

| 项目 | 现状 |
| --- | --- |
| 应用层 | `assets/index.html` 5,003 行 + `assets/js/` 7 个文件共 1,171 行（core / schedule / parse / chart / calendar-ui / look-preview / changelog） |
| 原生层 | `java/com/neuq/tt/` 26 个 Java 文件，共 5,144 行（`Bridge.java` 已顶到 1,000 行硬上限） |
| JS 桥 | 40 个注解入口 / 39 个唯一方法名（`shareScreenshot` 两个重载）；`BridgeContract` 与 `core.js` 按名字各登记 39 个，三处一致 |
| 存储 | localStorage 三个键（`neuq_app_v1` / `neuq_cfg_v1` / `neuq_app_bak_<tag>`）+ `neuq_seen_ver`，桌面组件另读一份 SharedPreferences 快照 |
| 构建 | AGP 8.6.1 / Gradle 8.7 / JDK 17 / compileSdk 35 / minSdk 31 / targetSdk 35，**零第三方运行时依赖** |
| 产物 | release APK 349,988 字节（6.5.1-beta6），R8 关闭，签名证书 SHA-256 `1a3328e4…dd358` |
| 测试 | JS 59 条（`tools/test/*.test.js`，7 个文件）、Java 31 条（4 个测试类） |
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

## 3. 包结构

```
com.neuq.tt
├── NEUQApplication.kt          # Application：初始化 DB、Settings、提醒重排
├── MainActivity.kt             # 唯一 Activity，setContent { AppNavHost() }
├── core
│   ├── designsystem/{Theme.kt, Tokens.kt, GlassCard.kt, GridCell.kt}
│   ├── database/{AppDatabase.kt, Converters.kt, dao/{CourseDao,GradeDao,ExamDao,TermDao,ManualDao}.kt}
│   ├── datastore/{SettingsStore.kt, SettingsKeys.kt}
│   ├── network/{AcademicClient.kt, PersistentCookieJar.kt, AuthManager.kt, RedirectPolicy.kt}
│   └── common/{TimeUtils.kt, Versioning.kt, SafeLog.kt}
├── domain
│   ├── model/{Course.kt, Term.kt, Exam.kt, Grade.kt, ManualChange.kt, HiddenCell.kt, AppSettings.kt, Classroom.kt}
│   ├── repository/{TimetableRepository.kt, GradeRepository.kt, ExamRepository.kt, ClassroomRepository.kt, SettingsRepository.kt, AuthRepository.kt}  # 只有接口
│   ├── calculator/{ScheduleCalculator.kt, GradeCalculator.kt, TrendCalculator.kt, SlotMath.kt}
│   └── usecase/{SyncTimetable.kt, SyncGrades.kt, SyncExams.kt, SearchClassrooms.kt, BuildCalendarEvents.kt, ExportIcs.kt, BackfillTargetGpa.kt}
├── data
│   ├── repository/{TimetableRepositoryImpl.kt, GradeRepositoryImpl.kt, ExamRepositoryImpl.kt, ClassroomRepositoryImpl.kt, SettingsRepositoryImpl.kt, AuthRepositoryImpl.kt}
│   ├── remote/{NeupApi.kt, GridParser.kt, GradeParser.kt, ExamParser.kt, RoomParser.kt}
│   └── local/{LegacyStore.kt, LegacyOriginScanner.kt, MigrationRunner.kt, AccountStore.kt, WidgetSnapshotWriter.kt}
├── feature
│   ├── timetable/{TimetableScreen.kt, TimetableViewModel.kt, TimetableUiState.kt, CourseDetailSheet.kt}
│   ├── classroom/{ClassroomScreen.kt, ClassroomViewModel.kt}
│   ├── grades/{GradesScreen.kt, GradesViewModel.kt, TrendChart.kt, TargetGpaCard.kt}
│   ├── exams/{ExamsScreen.kt, ExamsViewModel.kt}
│   ├── settings/{SettingsScreen.kt, AppearanceScreen.kt, AppearancePreview.kt, SettingsViewModel.kt, AboutScreen.kt}
│   └── login/{LoginScreen.kt, LoginViewModel.kt}
└── platform
    ├── reminder/{ReminderScheduler.kt, ReminderReceiver.kt, ExamReminderScheduler.kt, BootReceiver.kt}
    ├── widget/{WidgetSnapshot.kt, TodayWidget.kt, DaysWidget.kt, WeekWidget.kt, ExamWidget.kt, WidgetPreviewActivity.kt}
    ├── calendar/{CalendarWriter.kt}
    └── export/{IcsWriter.kt, ShareImage.kt, UpdateInstaller.kt, FileProvider.kt}
```

> 旧的 `docs/依赖方向.md` 已删除：它当时以「APK 仅 233 KB」为由明确反对引入 Kotlin，这个前提随本次重构作废。其中仍然成立的部分（谁可以调谁、禁止反向依赖）由本节承接，并用 `tools/arch-check.sh` 守。

**为什么暂时不分多模块**：当前 26 个类 + 6 个页面，拆 module 只会增加构建与版本管理成本。用包边界 + 依赖方向约束（必要时加一条自定义 Gradle 校验任务）即可获得同样的收益，等代码量过万行再拆。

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

```
AppNavHost
├── login                     （未登录 / 会话失效时才出现）
└── main（Scaffold + NavigationBar）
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

**「液态玻璃」的现实差距**：现在卡片质感来自 CSS 的 `backdrop-filter` 模糊 + 渐变描边。Compose 在 API 31+ 才可用 `Modifier.blur` / `RenderEffect` 做实时背景模糊，API 21–30 只能退化成「半透明 + 1dp 描边 + 渐变遮罩」。这一点必须在阶段 1 做视觉对照，不能默认「Compose 里长得一样」。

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

## 10. 不可退让的约束

1. `applicationId = "com.neuq.tt"`、签名证书保持不变，否则老用户无法覆盖安装；`minSdk` 已按要求提升到 31（Android 12），低于该版本的设备不再支持。
2. 不进任何自建后端：教务数据继续由客户端直连（CAS + EAMS）。
3. 精确闹钟、系统闹钟模式、开机重排、考试提醒的行为与现在一致（这部分是长期真机调出来的，不以「架构更现代」为由简化）。
4. 五个 tab 的功能清单以当前版本为验收基线（详见 `REFACTOR_PLAN.md` 第 3 节）。

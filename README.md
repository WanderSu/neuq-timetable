# 东秦课表（NEUQ Timetable）

给东北大学秦皇岛分校同学用的课表 App。登录一次教务，就能在手机上看课表、查空教室、看成绩和考试，还能把课表放到桌面。

> 这是个人开发的非官方工具，不是学校官方应用。课表和成绩的最终结果以教务系统为准。

## 界面预览

| 课表 · 浅色 | 课表 · 深色 |
|---|---|
| ![课表浅色](docs/screenshots/timetable-light.png) | ![课表深色](docs/screenshots/timetable-dark.png) |

| 成绩 | 空教室 |
|---|---|
| ![成绩](docs/screenshots/grades.png) | ![空教室](docs/screenshots/empty-classrooms.png) |

| 考试 | 我的 |
|---|---|
| ![考试](docs/screenshots/exams.png) | ![我的](docs/screenshots/mine-masked.png) |

**桌面组件**

![桌面组件](docs/screenshots/widgets.png)

> 上排：今日课表、今明两天课表；下排：周课表、考试倒计时。
> 截图中的课程、成绩和考试都是示例数据，组件图为按实际布局绘制的示意图。

## 能做什么

- **课表**：按周查看 7×12 节次，左右滑动切周，点课程看教师/教室/周次。
- **空教室**：选日期和节次，按校区、楼栋、类型、容量筛选空闲教室。
- **成绩**：汇总历史成绩，按学校 5.0 制计算 GPA、学分加权均分和分数段，顶部按学期画绩点趋势折线（两个学期以上才出现，纵轴随数据区间自适应）。
- **考试**：同步期末安排，也可以手动记录期中、随堂、补考；开考周会按节次画进课表（红块优先，被压到的课块自动裁到不重叠的一段），并与课程时间比对，在考试页顶部列出「哪场考试和哪几门课重叠」；每场考试可单独设置开考前 30 分钟 / 1 小时 / 2 小时提醒；倒计时按自然日显示（今天 / 明天 / 后天 / N 天后），开考后变「进行中」。
- **桌面组件**：今日课表、今明两天课表、周课表、考试倒计时四种组件，课程可上下滑动，点一下打开 App；「我的 → 桌面小组件 → 预览小组件样式」会用真实布局和当前快照画出三种组件，看的就是加到桌面后的样子。
- **提醒**：上课提醒可设提前 5/10/15/20/30 分钟；考试提醒按场设置，两者是独立的通知渠道，默认带提示音、震动与横幅；同一时段的多条提醒会折叠成一条汇总。
- **提醒方式**：可选「系统闹钟方式」，按 `setAlarmClock` 排程，不受省电策略限制（状态栏会出现闹钟图标）。
- **导出**：课表可导出 ICS 日历，或分享本周长图。
- **课程 / 考试写进日历**：「我的 → 提醒与日程」里两行各有一个「写入」——课程单独一份、考试单独一份，互不覆盖。只写未来 30 天，课程提前 10 分钟、考试提前 1 小时提醒。第一次点会申请日历权限，允许后自动接着写；同一类再点一次是覆盖上一次写入的那批事件。
- **手动调整**：补课、调课、停课、整天停课、隐藏课程都可以在本机改，也可以把某一天的全部课程整体移到别的星期。
- **换账号**：学号与本机数据不一致时先弹窗确认，旧数据按学号备份后才切换；「我的」里有「恢复备份」，两份数据不会混在一起。
- **外观**：可隐藏周六/周日、显示非本周课程、显示网格辅助线；调整格子高度与圆角、格子与文字的透明度、背景纯色或图片、界面文字颜色，关闭节数栏时间后节数居中。
- **更新**：在「我的」里手动检查 GitHub 最新版本，可切换「正式版 / 测试版」两个通道；发现更新可下载并拉起系统安装器（不自动联网、不后台下载）。国内网络会自动走加速镜像，某个源失败会换下一个。

## 安装

1. 下载 [最新版 APK](https://github.com/WanderSu/neuq-timetable/releases/latest)。
2. 在手机上允许“安装未知来源应用”。
3. 安装后打开，输入学号和密码登录。

系统要求：Android 12（API 31）及以上。

## 第一次使用

1. 打开 App，输入学号和密码。
2. 登录成功后会同步当前学期的课表、成绩和学期信息。
3. 如果教务登录过期，App 会提示重新输入密码，不会丢掉本机课表。
4. 在“我的”里可以切换主题、开启上课提醒、刷新桌面组件、导出课表。

## 数据存在哪

- 课表、成绩、考试、手动修改和设置都保存在**本机**。
- App 没有自建服务器，不会把你的课表上传到云端。
- 空教室结果只在本机内存里缓存约 30 分钟。
- 勾选“记住密码”后，密码由 Android Keystore 加密后保存在本机，不写明文；共用设备建议不要勾选。
- “退出登录”会清密码和 Cookie、保留课表；“清除本机数据”会清课表、凭据、Cookie、配置、提醒和桌面组件快照。导出到 `export/` 的 ICS 或长图不在自动清理范围内，需要手动删除。若要把设备借给别人，建议先退出登录再清除本机数据，并检查导出目录。

## 权限说明

| 权限 | 用途 |
|---|---|
| 网络 | 登录教务、同步课表/成绩/考试、查询空教室、手动检查更新 |
| 通知 | 上课提醒、考试提醒 |
| 日历（可选） | 仅在「写入系统日历」时申请，用来把未来 30 天的课程与考试写进手机日历；不授予也不影响其他功能 |
| 开机自启 | 重启后恢复上课提醒和考试提醒 |
| 精确闹钟 | 尽量准时提醒。Android 13 起声明了 `USE_EXACT_ALARM`，安装即授予；Android 12 需要手动开启，未授权时退化为非精确提醒 |
| 震动 | 通知提醒 |
| 安装未知应用（可选） | 仅在「检查更新」下载完新版本后拉起系统安装器时使用 |
| 忽略电池优化（可选） | 用户主动申请后，用于减少后台提醒延迟和桌面组件刷新受限的情况 |

App 不读取通讯录、相册、位置或短信。

## 桌面组件

- **今日课表**：一行标题（学期·周次 + 日期）加当天课程列表，课程可上下滑动；正在上课的课程加浅底并标「正在上课」。2×2 用紧凑列表，仍可滑动看完整课程；只有连一行都放不下时才退回单卡（当前课/下一节）。
- **今明两天课表**：「今天」「明天」两个分组共用一个可滑动列表，某天没课时显示「没有课」；支持 2×2，课程可上下滑动。
- **周课表**：显示一周课程分布，今天整列做成竖带、表头是蓝色胶囊；尺寸下限已提到 240×200dp，不再退化成三天议程。
- **考试倒计时**（2×2）：显示离最近一场考试还有多久，含考试名、日期时间和教室；剩余天数按自然日算（今天 20:00 看 12/4 的考试是 3 天），当天才显示小时/分钟；圆环在 1–7 天按 7 天计、最后一天按 24 小时计。

添加方法：长按桌面空白处 → 选择“小部件/组件” → 找到“东秦课表” → 拖动到桌面。不同品牌的桌面组件入口名称可能不同。

组件刷新依赖 App 里的课表快照。如果组件显示“课表待同步”，打开 App 完成一次同步即可。

## 常见问题

**登录失败怎么办？**
先确认学号密码正确，再检查校园网/外网是否能访问教务系统。教务系统偶尔会提示“请不要过快点击”，等一会儿再试。

**课表是空的？**
可能是该学期课表还没发布，或者登录过期。到“我的”里点“重新导入”，按提示重新登录。

**成绩和教务不一样？**
App 按入学年份选用学校文件：「东秦教〔2025〕17 号」适用于 2025 级及以后，「东秦教〔2019〕16 号」适用于 2019–2024 级（按学号前 4 位判断）。两份办法的百分制折算（Y=X/10−5，60–100）、五级制折算（优秀/良好/中等/及格/不及格 → 95/85/75/65/0）和缓考不计入相同；差别在两级分制与剔除范围：

- **2019–2024 级**：两级分制**计入**（合格 = 3 个绩点、不合格 = 0）；剔除文化素质类选修课（即通识选修）、课外实践环节、辅修/双学位课程
- **2025 级及以后**：两级分制**不纳入**；剔除通识选修、辅修/微专业/双学位课程

补考、重修成绩计入。最终结果以教务系统为准。

**换了学期，为什么还有上学期的课/考试？**
v6.0 已把手动补课、隐藏课程和手动考试按学期隔离；切换学期时会恢复对应学期的数据，不再把旧学期记录混进来。旧版没有学期标记的数据会归到当前学期一次。

**桌面组件不刷新？**
先打开 App 同步一次（组件只读 App 写下的快照）。考试倒计时每 30 分钟自己刷新一次；如果只保留了“周课表”组件，移除“今日课表”后边界刷新可能停止，重新添加组件或打开 App 可恢复。

**考试提醒没响？**
先在考试详情里确认这场考试的「提醒」不是「不提醒」；再检查系统是否允许本 App 发通知（Android 13 及以上要单独授权），以及「考试提醒」这个通知渠道有没有被关掉。考试提醒和上课提醒是两个独立渠道，可以只开一个。

**通知只有静默、没有声音 / 震动 / 悬浮横幅？**
声音、震动、横幅由通知渠道决定，光授权通知权限不会有声音。打开「我的 → 通知设置」，看诊断里是否提示「渠道不是高优先级」「声音被关」「震动被关」或「勿扰模式」；点「声音 / 震动 / 悬浮通知」直接进该渠道的系统设置调回高优先级。若渠道已是高优先级仍无横幅，多半是 ROM 层关掉了「悬浮通知 / 通知横幅」（小米的悬浮通知、华为的横幅、OPPO / vivo 的横幅提醒），在同一页面打开即可。

**怎么更新到新版本？**
在「我的」里点「检查更新」，只会访问 GitHub 最新 release 的版本号，不自动下载。上方可以切「正式版 / 测试版」：正式版只认非预发布；测试版是「最新的都能拿」，预发布与正式版一起比（所以把预发布整批删掉之后，装过测试版的人仍会被提示升级到更新的正式版）。测试版能用同号的更高序号（`beta2` 比 `beta1` 新）。发现新版本后可点「下载并安装」，App 会显示下载进度，完成后拉起系统安装器；第一次需要在系统里允许本 App「安装未知应用」。覆盖安装不会丢课表和设置。

**通知不准时 / 桌面组件不刷新？**
检查系统是否允许 App 使用精确闹钟/自启动；被系统限制时会延迟。不同品牌的省电策略影响较大。可在“我的 → 后台运行”里申请取消电池优化，或点“打开自启动 / 后台运行管理”跳到对应厂商设置；授权后可减少后台限制。需要更准时可在同一页打开「系统闹钟方式」，按系统闹钟排程（状态栏会出现闹钟图标）。

## 技术说明

工程是「原生 Android 壳 + 单文件 H5」：原生层负责 WebView、网络、凭据、提醒、桌面组件和导出；界面、同步解析、周次与成绩计算、`localStorage` 数据模型都在 `assets/index.html` 里。纯逻辑抽在 `assets/js/`：`core.js`（连堂合并、版本比较、更新通道分流、桥方法清单）、`schedule.js`（课程与考试展开成同一套「周次 + 星期 + 起止分钟」坐标、冲突判断、考试压盖时的课块裁切）、`chart.js`（GPA 趋势折线）、`parse.js`（教务页面解析：课表网格、周次、考试表、空教室）。这几个都可以直接用 `node --test` 跑，不必进 Android 环境。

构建用 Gradle（AGP 8.6.1 + Gradle 8.7，需要 **JDK 17**）；`android/build.sh` 保留为没装 Gradle 时的兜底。不使用 AndroidX、Compose 或 Material 3。

### 目录

```text
android/
  AndroidManifest.xml
  build.gradle.kts            # 根构建脚本（AGP 版本）
  settings.gradle.kts
  gradle/wrapper/             # Gradle 8.7 wrapper
  build.sh                    # aapt2 → ecj → d8 → zipalign → apksigner（兜底）
  app/build.gradle.kts        # 模块配置：源集指回 ../java、../res、../assets
  app/lint-baseline.xml       # 存量 lint 告警的基线（226 条）
  app/src/test/java/          # JVM 单测（85 条：Java 31 + Kotlin 54）
  assets/index.html           # 单文件 H5：界面、业务、本地数据（阶段 6 前随包发布）
  assets/js/core.js           # 纯函数：连堂合并、版本比较、通道分流、桥契约
  assets/js/schedule.js       # 纯函数：统一日程模型、冲突判断、考试压盖裁切
  assets/js/chart.js          # 纯函数：GPA 趋势折线
  assets/js/parse.js          # 纯函数：教务页面解析（课表/周次/考试/空教室） SVG
  java/com/neuq/tt/           # 41 个 .kt + 26 个 .java：Compose 壳、数据层、旧网络桥、提醒、组件、导出
  res/                        # 主题、组件布局、XML 规则、图标（含 mipmap-anydpi-v26 自适应图标）
tools/
  ecj.jar                     # build.sh 的编译依赖
  test/                       # JS 单测（71 条，含组件快照契约）
  check-structure.sh          # 结构检查（8 条）
  arch-check.sh               # 架构护栏（依赖方向 + 快照契约，阶段 0 输出「未生效」不算通过）
  update-lint-baseline.sh     # 重新冻结 lint 基线
docs/
  回归矩阵.md                 # 发版前的真机验证清单
  screenshots/                # README 用的界面截图
release/                      # 各版本发布说明
```

### 运行架构

```text
ShellActivity                  Compose 入口（Manifest 的 launcher）
  ├─ AppNavHost                五个 tab 的 Compose 路由
  ├─ AppGraph                  DB / DataStore / 仓储装配
  └─ MainActivity（暂留）       旧 WebView Activity，exported=false，阶段 6 删除
        ├─ LocalServer         127.0.0.1 静态资源服务（8791–8795，全占用则用临时端口）
        ├─ WebView             H5 界面；只用 addJavascriptInterface 暴露 Bridge
        ├─ Bridge              登录/教务请求、Cookie、密码、导出、组件刷新、更新下载与安装（39 个桥方法）
        ├─ SecureStore         Keystore RSA 包装 AES-128，AES-GCM 密文
        ├─ CookieJar           Domain/Path/Expires/Secure/HttpOnly/HostOnly
        ├─ Reminders / ReminderReceiver / ExamReminders
        ├─ Reschedule / BootReceiver            开机与改时区后的统一重排入口
        ├─ Notif               通知渠道（高优先级声音/震动/横幅）与折叠汇总
        ├─ TodayWidget / DaysWidget / WeekWidget / ExamWidget + 两个 RemoteViews Service
        ├─ Painter / WidgetRow 组件的画笔与行模型：RemoteViews 和预览页共用同一份填充代码
        ├─ WidgetPreviewActivity   设置页的小组件预览（inflate 真实布局 + 当前快照）
        └─ ExportProvider / PowerSettings / WidgetData / WidgetTrace / BridgeContract
```

### 模块职责（旧 Java 类，按阶段逐步迁 Kotlin）

| 类 | 责任 |
|---|---|
| `MainActivity` | WebView 初始化与缓存策略、只允许本机页面留在应用内、窗口安全区、`<input type=file>` 回调 |
| `LocalServer` | `127.0.0.1` 静态资源服务、端口兜底、按扩展名回 `Content-Type` |
| `Bridge` | JS 桥：CAS/EAMS 请求与重定向、Cookie、密码、导出、组件刷新、渠道设置、更新下载安装 |
| `BridgeContract` | 39 个桥方法的名字清单，与反射单测、JS 侧清单互相校验 |
| `SecureStore` | Android Keystore RSA + AES-GCM 凭据加密 |
| `CookieJar` | Cookie 属性解析、过滤、持久化与旧格式迁移 |
| `Reminders` / `ReminderReceiver` | 上课提醒：精确闹钟或 `setAlarmClock`，排程状态与触发日志 |
| `ExamReminders` | 考试提醒排程 |
| `Reschedule` / `BootReceiver` | 把开机、覆盖安装、改时间、改时区的重排收成一条入口，单步失败不拖累后续 |
| `Notif` | 通知渠道、声音震动、同组折叠汇总、发不出去时留痕 |
| `TodayWidget` / `DaysWidget` / `WeekWidget` / `ExamWidget` | 桌面组件（今日 / 今明 / 周课表 / 考试倒计时） |
| `TodayWidgetService` / `DaysWidgetService` | 组件列表数据源（集合型 RemoteViews） |
| `Painter` / `WidgetRow` | 组件填充的抽象画笔（RemoteViews / 真实 View 两种实现）与今日行的数据模型 |
| `WidgetPreviewActivity` | 「我的」里的小组件预览：inflate 真实布局，调同一套渲染代码 |
| `WidgetData` / `WidgetTrace` | 组件快照与时间换算、诊断日志 |
| `ExportProvider` | 导出文件与更新 APK 的只读授权 |
| `PowerSettings` | 电池优化状态/申请、各厂商自启动与后台管理页跳转 |

### 关键约定

- 业务请求由原生 `HttpURLConnection` 执行，避开 H5 CORS 与 WebView Cookie 限制；307/308 保留方法与正文。
- 明文例外只在 `network_security_config.xml` 里按域名开放；WebView 只加载本机页面，外部链接交给系统浏览器，`file://` / `content://` 访问与混合内容放行均关闭。
- 本地资源服务按扩展名回 `Content-Type`——回错会让 `<script src>` 被 WebView 拒绝执行，表现是「页面能打开但所有 JS 不跑」。
- 通知的声音、震动、横幅由**渠道**决定，渠道创建后应用改不动，所以渠道 id 带版本号重建（`class_reminder_v2` / `exam_reminder_v2`），并删除旧渠道。
- 与「还剩几天」有关的时间一律按**自然日**计算，不用「毫秒 ÷ 24h」整除推断。
- `targetSdk 35` 起系统强制 edge-to-edge：窗口内容铺满整屏，状态栏/导航栏高度与输入法高度由原生读取 `systemBars + ime + displayCutout` 换算成 dp，经 `window.__setInsets(t,b,l,r)` 写进 `--sat/--sab/--sal/--sar` 四个 CSS 变量，由页面自己避让。
- 更新镜像前缀与仓库地址写在 `BuildConfig`（`-PupdateMirrors` / `-PupdateRepo` 可覆盖），Java 与 JS 不再各存一份。
- `localStorage`：`neuq_app_v1`（课表、成绩、考试、手动修改、按学期隔离，带按学号散列派生的 `owner`）、`neuq_cfg_v1`（外观与提醒配置）；换账号时旧库另存为 `neuq_app_bak_<tag>`，不覆盖；密码只进 `SecureStore`，不写明文。
- 小组件的填充逻辑只有一份：`WeekWidget.renderInto` / `ExamWidget.fill` / `WidgetRow.model` 接收 `Painter`，桌面传 `Painter.Rv`（写 RemoteViews），预览页传 `Painter.Real`（写真实 View）——所以预览和桌面上不会长得不一样。
- 课程与考试统一成 `{周次, 星期, 起止分钟}`：考试按日期换算后与课程落在同一张网格上，冲突用半开区间判断（9:35 下课与 9:35 开考不算冲突）。

### 构建与测试

```bash
# 出包（需要 JDK 17）
cd android
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties
KS_PATH=/abs/path/debug.jks ./gradlew :app:assembleRelease

# 兜底路径（没装 Gradle / 想用 ecj 那套）
ANDROID_SDK_ROOT=/path/to/sdk ./android/build.sh
```

签名材料只在本地 `buildenv/keystore/debug.jks`（或 `KS_PATH`），不进入仓库。版本号仍由 `AndroidManifest.xml` 提供，Gradle 不重复定义。

```bash
# 四道检查，都不需要真机
npm --prefix tools test                  # 71 条 JS 纯函数与快照契约
./tools/check-structure.sh               # 8 条结构检查
./tools/arch-check.sh                    # 架构护栏（阶段 0 标「未生效」，ARCH_STRICT=1 时按失败）
cd android && ./gradlew :app:testReleaseUnitTest :app:lintRelease   # 31 条 JVM 单测 + 静态检查
```

lint 走基线：226 条存量告警被冻结，**新增告警会直接失败**；确实要更新基线时用 `tools/update-lint-baseline.sh`。

CI 在 `.github/workflows/android.yml`：推 `v*` tag 自动跑检查、出包、校验签名指纹并挂到 Release；也可以在 Actions 页面手动触发，在 `release_tag` 里填 `v6.5.0` 这类版本号，把这次构建挂到同名 Release——只有挂到 Release 的包才会被 App 内的「检查更新」发现，`beta` 字样的会自动标成 Pre-release 进测试通道。

### 版本号规则

`versionCode = MAJOR×10000 + MINOR×100 + PATCH`，与 `versionName` 一一对应（如 `6.4.1` → `60401`）。beta 版在 patch 位之后继续递增，保证覆盖安装时版本号单调（`6.5.0-beta1` → `60501`、`beta2` → `60502`、`beta3` → `60503`、`beta4` → `60504`）。

**正式版不回落到 `60500`，而是接着 beta 序号往上取**（`6.5.0` → `60505`）。回落看着整齐，但装过 beta4（`60504`）的手机覆盖安装正式版时会报 `INSTALL_FAILED_VERSION_DOWNGRADE`——测试版试得越勤，越装不回正式版。升级时只改 `AndroidManifest.xml` 里这两个值。

数据结构、备份与清理规则、验证矩阵和已知边界见 [技术说明.md](技术说明.md)；允许与禁止的调用方向见 [ARCHITECTURE.md](ARCHITECTURE.md) 第 2 节；发版前的真机清单见 [docs/回归矩阵.md](docs/回归矩阵.md)。

## 免责声明

- 本项目是**非官方**工具，与东北大学秦皇岛分校及其教务系统没有隶属或合作关系。
- 只用于个人学习与课表查看，不提供成绩修改、教务代操作或任何违反学校规定的功能。请遵守学校对教务系统的使用规定，不要高频请求。
- 登录凭据由使用者自行提供，只保存在本机；本项目不收集、不存储、不传输任何账号信息。
- 课表、成绩、考试数据的版权归学校教务系统所有。
- 如果学校调整教务页面结构，部分功能可能暂时失效，需要更新解析逻辑。
- 软件按「现状」提供，不附带任何明示或默示担保；使用本软件产生的任何后果由使用者自行承担。

## 许可

本项目源代码以 [MIT 许可证](LICENSE) 发布。第三方组件另有其许可，见下。

## 第三方组件

- `tools/ecj.jar`：Eclipse Compiler for Java，版本 `3.26.0.v20210609-0549`（`org.eclipse.jdt.core.compiler.batch`），来源 [Eclipse.org / Eclipse JDT](https://www.eclipse.org/jdt/)；仅用于构建，遵循 Eclipse Public License 2.0（[EPL-2.0](https://www.eclipse.org/legal/epl-2.0/)），不受本项目 MIT 许可覆盖。

> （注：部分内容由豆包 AI 生成）
## 东秦课表 v6.4.2-beta2（测试版）

> 这是**测试版**，勾了 Pre-release。App 里「我的 → 更新通道」选「测试版」后点「检查更新」即可收到；正式版用户不会被提示升级到这里。

- 版本：versionCode **60403** / versionName **6.4.2-beta2**
- 安装包：`neuq-timetable-v6.4.2-beta2.apk`
- SHA-256：`7a430d7607f593d2570642c1fc57120ebebdfc1610ab6fbb055c8076d04b69a7`
- 签名证书 SHA-256：`1A:33:28:E4:…:D3:58`（与 6.4.1 / 6.4.2-beta1 同一签名，可直接覆盖安装）
- 大小：234,754 字节

---

# 6.4.2-beta1 → 6.4.2-beta2

这一版没有新功能，只有一件正事：**把编译与目标版本从 33 升到 35（Android 15）**，以及由此带来的一处系统栏避让重写。

## 升到 targetSdk 35

- `compileSdk` / `targetSdk` 33 → 35，`AndroidManifest.xml` 里的 `targetSdkVersion` 同步改 35。两处必须一起改：只改 Gradle 的话，`build.sh` 那条兜底路径仍会打出 targetSdk 33 的包，两条构建链就不一致了。
- 构建链：AGP 7.4.2 → **8.6.1**，Gradle 7.6.4 → **8.7**，`buildToolsVersion` 34.0.0。
- **本地出包现在需要 JDK 17**。AGP 8.6 不再接受 JDK 11，`./gradlew` 会直接报 `Android plugin requires Java 17` 一类错误。不想装就推 tag 让 CI 出包，CI 本来就是 JDK 17。
- `minSdk` 仍是 21，Android 5.0 起的设备照旧能装。

## 系统栏避让重写（本次唯一有行为变化的代码）

targetSdk 35 起系统强制应用铺满整屏，顶部内容顶到状态栏、底部顶到手势条下面，全部由页面自己按 insets 留白。原来的代码用 `getSystemWindowInsetTop()` 这一组旧 API，在部分机型上不再反映**输入法**的高度，结果是设置页输入框聚焦时被键盘盖住。

现在分两段：

- **API 30+**：改用 `ins.setInsets(systemBars() | ime() | displayCutout())` 一次取全，键盘、手势条、刘海/挖孔都算进同一个占位。
- **API 21–29**：保留原来的 `getSystemWindowInset*` + `DisplayCutout` 取值，逻辑一行没动。
- **API 30+** 额外显式写了 `setDecorFitsSystemWindows(false)`，把「内容铺满、页面自己避让」这件事写明，不再依赖系统默认。

页面侧的 `__setSafeArea` / `__setInsets` 逻辑**原样保留**，所以视觉上应当与 beta1 一致。若出现「比以前多留或少了 3–5dp」，要改的是 `pushInsets()` 的换算，不是 insets 采集。

## 修了一处让「测试版发新版等于白发」的 bug

做这版时发现的：版本比较只记「是不是预发布」，不记预发布后面的序号。于是 `6.4.2-beta2` 与 `6.4.2-beta1` 被判为**相等**，「检查更新」永远回「已是最新」——装过 beta1 的人根本收不到 beta2。

现在按 `alpha < beta(=test/pre) < rc < 正式版` 排档位，同档再比序号（`beta10 > beta9`），`parseVer / cmpVer / isBetaVer` 一起挪进 `assets/js/core.js`，配 9 条 `node --test` 用例。这条正好属于「发布前没人手点得到」的类型，所以顺手写进 `docs/回归矩阵.md` 的 #17 自动化覆盖列。

## 回归矩阵落文档

新增 `docs/回归矩阵.md`：7 档系统（8.1 / 11 / 12 / 13 / 14 / 15 / 16）× 20 个场景，每格写明步骤、判定标准、哪些部分有自动化覆盖，以及三条「不算 bug 的已知边界」（集合型组件空白余量点不动、ROM 冻结导致延迟、Android 15 起 `setStatusBarColor` 失效）。

发版前按表勾，失败项记「现象 + trace 关键行」，别只写「不通过」。至少覆盖 A 8.1 / C 12 / D 13 / F 15 四档；**F（Android 15）是本版 targetSdk 所在档，必须真机过**。

## 精确闹钟权限：评估后不改

- `USE_EXACT_ALARM`（API 33+）声明后**安装即授予**，`canScheduleExactAlarms()` 直接返回 true，用户不用手动开；
- `SCHEDULE_EXACT_ALARM`（API 31–32）继续保留，兼容还没到 33 的机器；
- `Reminders.canExact()` 在 API < 31 直接 true，31+ 才查系统状态，与上面两条正好衔接。

Google Play 对 `USE_EXACT_ALARM` 的审核限制只约束上架应用，本项目自签名分发不受影响。真正的风险是部分国产 ROM 会忽略该权限、仍把精确闹钟降级——那属于 ROM 行为，代码侧只能靠「主闹钟 + 备份 + 预热」三道冗余兜底，这条本来就在。

## 为什么这一版不做 targetSdk 36

1. **没有强制期限**：Play 的 targetSdk 36 要求针对上架/更新，自签名分发不受约束。
2. **收益不抵回归成本**：「WebView 壳 + 精确闹钟 + 桌面组件」这种形态没有必须吃到的 Android 16 能力，反而要再过一轮边缘到边缘、后台启动、组件尺寸的行为变更。
3. **先让 35 稳一版**：35 是绝大多数在用设备的上限；跨过 35 直接追 36，等于同时引入两代行为变更，出问题分不清是哪一代。

真到时候是一行改动：`compileSdk/targetSdk` 改 36、`buildToolsVersion` 改 36.0.0、装 `platforms;android-36`，然后按矩阵 G 列过一遍。

## 关于 lint baseline

`lint-baseline.xml` 里那 226 条是 AGP 7.4 时代生成的，换到 AGP 8 后仍然生效、没有新增——说明这些告警的 id 与定位方式没变。AGP 8 的检查项更严，**以后新增代码踩到的坑可能不在 baseline 覆盖范围内**，这正是要的效果；哪天 baseline 突然挡不住某个问题，先看是不是新检查项，别急着往里塞。

## 真机只需重点盯两处

登进 App 后，按 `docs/回归矩阵.md` 的 #19 / #20：

- **#19 键盘避让**：设置页输入框聚焦、输入法弹出，输入框不能被键盘盖住；
- **#20 状态栏/导航栏**：顶部内容不被状态栏压住，底部固定按钮不被手势条压住。

其余（覆盖安装、课表渲染、提醒、组件）与 beta1 同一套代码，回归一遍确认没被 SDK 升级带坏即可。

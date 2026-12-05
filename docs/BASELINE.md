# 当前重构基线

采集时间：2026-12-06 · 分支 `native-compose` · 旧版可回退点：标签 `pre-native-baseline`（`37fa8ff`，6.5.1-beta6）

本文件只记录当前工程可核对的事实，供阶段验收对比。数字变化时直接更新本表，不保留旧快照。

## 1. 代码规模

| 部分 | 文件数 | 行数 |
| --- | --- | --- |
| 页面 | `android/assets/index.html` 1 个 | 5,003（结构护栏上限 5,200，余量 197） |
| JS | `android/assets/js/` 7 个 | 1,171（core 249 / schedule 259 / parse 209 / chart 67 / calendar-ui 51 / look-preview 131 / changelog 205） |
| Java（旧） | `java/com/neuq/tt/` 26 个 | 5,144（`Bridge.java` 1,000，已顶硬上限） |
| Kotlin（新） | `java/com/neuq/tt/` 41 个 | 未单独统计 |
| 合计 | 67 个源码文件 | — |

已落地的 Kotlin 包：`core/{database,datastore,designsystem,navigation}`、`data/{local,repository}`、`domain/{calculator,model,repository}`、`feature/{timetable,settings,placeholder}`、`platform/widget`，根级 `AppGraph.kt` / `NEUQApplication.kt` / `ShellActivity.kt`。

## 2. 测试与护栏

| 项目 | 结果 | 命令 |
| --- | --- | --- |
| JS 单测 | 71 pass / 0 fail（8 个文件） | `node --test tools/test/*.test.js` |
| JVM 单测 | 85 条（Java 31 + Kotlin 54，12 个测试类） | `./gradlew :app:testReleaseUnitTest` |
| 结构检查 | 8 条全过（行数、卡片变量、事件两参） | `bash tools/check-structure.sh` |
| 架构护栏 | 0 失败（`ARCH_STRICT=1`） | `ARCH_STRICT=1 bash tools/arch-check.sh` |
| Lint 基线 | 226 条已登记告警 | `android/app/lint-baseline.xml` |

## 3. 构建配置与产物

| 项目 | 值 |
| --- | --- |
| 构建组合 | AGP 8.6.1 / Gradle 8.7 / JDK 17 / compileSdk 35 / minSdk 31 / targetSdk 35 |
| applicationId | `com.neuq.tt` |
| 签名证书 SHA-256 | `1a3328e4…dd358`（长期同一把，覆盖安装依赖此值） |
| 旧版基线 APK | 349,988 字节（beta6，R8 关闭） |
| 当前包体积 | 随阶段增长，每阶段出包后实测填入 |
| 页面资产 | `assets/index.html` 296,391 字节（未压缩） |
| 运行时依赖 | 无第三方运行时库（`junit`、`truth`、`org.json` 仅测试作用域） |

## 4. 真机指标（待采集）

云主机与本地开发机均无 Android 设备，以下数字必须在真机上取，不填猜测值：

```bash
bash tools/baseline/collect-device.sh
```

| 指标 | 口径 | 当前值 |
| --- | --- | --- |
| 冷启动 | `adb shell am start -W -n com.neuq.tt/.ShellActivity` 的 `TotalTime`（三次取中位） | 待采集 |
| 内存 | `adb shell dumpsys meminfo com.neuq.tt` 的 `TOTAL PSS`（启动 10 分钟后） | 待采集 |
| 首帧 | `dumpsys gfxinfo com.neuq.tt framestats` 的 90 分位（可选） | 待采集 |

填数据时附机型与系统版本，否则数字只对该机型有意义。

## 5. 当前工程事实

1. `Bridge.java` 已顶 1,000 行硬上限，任何新增都要先删行或外移——这是重构的直接动因。
2. 3 个桥方法在页面侧没有调用点：`loginForm`、`openBatteryOptimizationSettings`、`testExamNotification`（清单见 `docs/bridge-inventory.md`）。
3. 旧 WebView 链路仍在包内：`MainActivity`（`exported=false`）+ `LocalServer` + `Bridge`，阶段 6 随 H5 一起删除。
4. 桌面组件与提醒的入口仍是旧实现，阶段 3 只换数据源，组件本身不动（契约见 `docs/widget-snapshot-contract.md`）。

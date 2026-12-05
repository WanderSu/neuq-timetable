# 迁移基线（阶段 0）

采集时间：2026-12-05  ·  分支 `native-compose`  ·  基线提交 `a28160d`  ·  标签 `pre-native-baseline`
对应版本：**6.5.1-beta6 / versionCode 60512**

## 1. 代码规模

| 部分 | 文件 | 行数 |
| --- | --- | --- |
| 页面 | `android/assets/index.html` | 5,003（结构护栏上限 5,200，余量 197） |
| JS | `assets/js/` 7 个文件 | 1,171（core 249 / schedule 259 / parse 209 / chart 67 / calendar-ui 51 / look-preview 131 / changelog 205） |
| Java | `java/com/neuq/tt/` 26 个类 | 5,144（`Bridge.java` 正好 1,000，已是硬上限） |

## 2. 测试与护栏（本次实测）

| 项目 | 结果 | 命令 |
| --- | --- | --- |
| JS 单测 | **59 pass / 0 fail** | `node --test tools/test/*.test.js` |
| JS 单测（阶段 0 收尾） | **71 pass / 0 fail** | 新增 `tools/test/widget-snapshot.test.js` 12 条：快照字段契约与消费者语义 |
| Java 单测 | **31 pass / 0 fail**（4 个测试类） | `./gradlew :app:testReleaseUnitTest` |
| 结构检查 | 通过（行数、卡片变量、事件两参均过） | `bash tools/check-structure.sh` |
| Lint 基线 | **226** 条已登记告警 | `android/app/lint-baseline.xml` |

## 3. 构建与产物

| 项目 | 值 |
| --- | --- |
| release APK | 349,988 字节 |
| SHA-256 | `92ff0a1e0fbe548d1aa7340d95a4a362ecffdff2a1c21f98922037599683d2d9` |
| 签名证书 SHA-256 | `1a3328e4…dd358`（com.neuq.tt 长期同一把，覆盖安装依赖此值） |
| 构建组合 | AGP 8.6.1 / Gradle 8.7 / JDK 17 / compileSdk 35 / minSdk 21 / targetSdk 35 |
| 运行时依赖 | 无第三方库（仅 `junit`、`truth`、`org.json` 为测试作用域） |
| dex | `classes.dex` 139,024 字节（未压缩） |
| 页面资产 | `assets/index.html` 296,391 字节（未压缩） |

## 4. 真机指标（**待采集**）

云主机没有 Android 设备，下面两项无法在这里得出真实值，因此**不填猜测数字**。脚本已备好：

```bash
bash tools/baseline/collect-device.sh <已安装的包名>
```

| 指标 | 口径 | 当前值 |
| --- | --- | --- |
| 冷启动 | `adb shell am start -W -n com.neuq.tt/.MainActivity` 的 `TotalTime`（三次取中位） | 待采集 |
| 内存 | `adb shell dumpsys meminfo com.neuq.tt` 的 `TOTAL PSS`（启动 10 分钟后） | 待采集 |
| 首帧 | `dumpsys gfxinfo com.neuq.tt framestats` 的 90 分位（可选） | 待采集 |

填真机数据时请附机型与系统版本，否则数字和机型绑定、对比意义不大。

## 5. 阶段 0 发现的既有问题（只记录，不修）

1. **端口回落是空服务**：`LocalServer.start()` 在 8791–8795 全部占用时直接 `port = 8799` 但不建监听，`loadUrl` 会连接被拒、整页白屏。实测见 `docs/localstorage-origin.md`。
2. **3 个桥方法没有调用点**：`loginForm`、`openBatteryOptimizationSettings`、`testExamNotification` 只登记不使用（详见 `docs/bridge-inventory.md`）。
3. **`Bridge.java` 已顶格 1,000 行**：任何新增都要先删行或外移，这是本次重构的直接动因之一。
4. **旧文档与方向冲突（已处理）**：`docs/依赖方向.md` 原以「APK 233 KB、不做 Kotlin」为由反对引入 Kotlin，与本次重构方向相反；阶段 0 已删除该文件，其中仍有效的调用方向规则并入 `ARCHITECTURE.md` 第 2 节。

以上问题都不在阶段 0 修（阶段 0 只允许新增文档与脚本）。

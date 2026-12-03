## 东秦课表 v6.4.2-beta3（测试版）

> 这是**测试版**，勾了 Pre-release。App 里「我的 → 更新通道」选「测试版」后点「检查更新」即可收到；正式版用户不会被提示升级到这里。

- 版本：versionCode **60404** / versionName **6.4.2-beta3**
- 安装包：`neuq-timetable-v6.4.2-beta3.apk`
- SHA-256：`9ce88f31b719a4b7ad115129333b2ee69b1aa0167cf4fbc06b9b8d8c69d7851b`
- 签名证书 SHA-256：`1A:33:28:E4:…:D3:58`（与 6.4.1 / 6.4.2-beta1 / beta2 同一签名，可直接覆盖安装）
- 大小：237,674 字节

---

# 6.4.2-beta2 → 6.4.2-beta3

这一版**不加功能**，全部是骨架：把「以后会慢慢退化」的几处边界变成可执行断言。用户能感知的变化只有一处——页面启动时会自检桥方法是否齐全，缺了会留痕而不是等点到那个按钮才炸。

## 通道分流抽成纯函数 `pickRelease`

`checkUpdate` 里原本是 `filter / map / sort` 一坨，混着网络回调，没法单测。现在 `pickRelease(releases, channel, now)` 进 `assets/js/core.js`，返回 `{cand, dir, reason}`：

- 按通道过滤（正式版只认非 pre-release，测试版认 pre-release 或版本号带 beta）
- 排序复用 beta2 修好的 `cmpVer`（`beta3 > beta2`、正式版 > 同号 beta）
- `dir` 直接给出「要不要更新」，页面只负责展示

`buildTT` 这份清单里本来也要抽的，看过之后**没抽**：它不是纯函数，读 `DB.base / CFG / weekOf() / PERIODS` 四份外部状态，抽出来要传 5–8 个参数再套一层包装，调用点更难读，参数顺序写错的表现还是「某些周不显示课」。判断标准是「能靠 2–3 个入参完全决定输出的才值得抽」，`pickRelease` 符合，`buildTT` 不符合。

## JS 桥的名字有了三处互锁

`Bridge` 上有 37 个 `@JavascriptInterface` 方法，页面按名字调用。改名的不对称代价是：Java 侧改一个字符编译照样过，JS 侧变 `undefined`，只在用户点到那个最少人用的按钮时才炸。

现在三处锁死同一份清单：

1. `BridgeContract.java` 的 `METHODS` 清单；
2. `BridgeContractTest` 用反射比对 `Bridge` 上真实的注解方法（顺带容忍 `shareScreenshot` 的重载）；
3. `tools/test/bridge-contract.test.js` 解析 `Bridge.java` 与 `BridgeContract.java` 源码，再比对 `core.js` 里的同一份清单。

加桥方法时先在 `Bridge` 上加，回来补清单，否则两处测试都红。另有页面启动时的运行时自检 `NEUQCore.missingBridge`：真机上是版本错位（旧壳配新页面）时，至少能在诊断日志里看到缺了哪几个，而不是按钮点了没反应。

## 镜像与仓库地址改成构建期配置

原来镜像前缀写死在 `Bridge.UP_SRC`，仓库地址写死在 JS。现在都在 `app/build.gradle.kts` 里生成 `BuildConfig`：

```
-PupdateMirrors="https://a/,https://b/"   # 末尾自动补一个空串做直连兜底
-PupdateRepo="owner/repo"
```

`Bridge.config()` 是新增的第 37 个桥方法，把 `repo` 与 `mirrors`（含给界面看的短名字）返回给页面。**下载本身仍走 `installUpdate` 那份 `BuildConfig` 列表**——镜像换源逻辑没有两套，页面侧只是展示。以后若要在 JS 里自己起下载，记得复用 `config().mirrors`，别再写一份常量。

## 结构护栏：不拆模块，改成可执行断言

没有做 `:core/:widget/:notify` 物理拆分：20 个类、4.6k 行、单 APK、无多产品形态，拆完 `sourceSets` 从一份变多份、每次构建多一层，换来的只是「以后好拆」。真正会退化的是**谁可以调谁**，那部分写成了 `tools/check-structure.sh`（6 条，几百毫秒）：

```
✓ assets 不引用 Java 实现类名      ✓ JS 桥注解只出现在 Bridge
✓ assets 不直接调平台 API          ✓ Java 单文件均 ≤1000 行
✓ WidgetData 保持无 UI 依赖        ✓ index.html 行数 4978（上限 5200）
```

意义在于：`WidgetData` 一旦 `import android.view`，纯函数单测就得引 Robolectric；`assets` 一旦出现 `android.*`，桌面端就再也验证不了。这类退化靠自觉守不住。配套文档 `docs/依赖方向.md` 写明允许的方向与禁止的反向。

CI 多了一步跑这个脚本，排在 JS 单测之后、装 SDK 之前——几百毫秒就能挡掉结构性问题，不用等一次完整构建。

## 仍然不做的事

- **不引入 Kotlin**：现在 APK 约 237 KB；`kotlin-stdlib` 至少 +1.5 MB，开 R8 能压到 +200~400 KB，但项目现在 `isMinifyEnabled = false`，开 R8 等于同时引入一轮混淆回归。为一个 37 行的常量类付这个代价不划算。要引入的正确顺序是：先开 `minifyEnabled + shrinkResources` 并全场景回归 → 再加 Kotlin 插件 → 最后写第一个 Kotlin 文件。
- **不升 targetSdk 36**：理由沿用 beta2 的说明，等 35 稳一版再说。

## 测试建议

用户能感知的只有「打开 App 照常渲染、设置里点提醒开关不报错」。其余值得跑一遍的是发版前的机械动作：

```
npm --prefix tools test          # JS 22 条
./tools/check-structure.sh       # 6 条结构断言
cd android && ./gradlew :app:lintRelease :app:testReleaseUnitTest :app:assembleRelease
```

真机按 `docs/回归矩阵.md` 过 #1 覆盖安装、#17 更新检查（这一版动了检查更新的分流）、#19 #20 键盘与系统栏。

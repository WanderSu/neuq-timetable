# 桥方法清单（阶段 0 导出，迁移对照用）

由 `Bridge.java` 的 `@JavascriptInterface` 注解与 `android/assets` 里的 `Neuq.xxx(...)` 调用点自动导出。

- 注解入口 **40** 个 / 唯一方法名 **39** 个：`shareScreenshot` 有两个重载（6 参与 7 参），`BridgeContract.METHODS` 与 `core.js` 的 `BRIDGE_METHODS` 按名字各登记 39 个。
- **3** 个方法在页面侧没有调用点：`loginForm`、`openBatteryOptimizationSettings`、`testExamNotification`（仅登记 / 供未来使用）。
- 逐组归属见下表；「新位置」指向 `ARCHITECTURE.md` 第 8 节的分层落点。

| 组 | 方法 | 参数 | 返回 | 页面调用点 | Bridge.java 行 |
| --- | --- | --- | --- | --- | --- |
| 登录认证 | `loginForm` | `String sidVal, String pwdVal` | `void` | — | 66 |
| 登录认证 | `logout` | `—` | `void` | index.html:4727 | 246 |
| 登录认证 | `savePassword` | `String password` | `boolean` | index.html:2042、index.html:2137、index.html:4800 | 225 |
| 登录认证 | `getSavedPassword` | `—` | `String` | index.html:2071 | 231 |
| 登录认证 | `hasSavedPassword` | `—` | `boolean` | index.html:2075 | 236 |
| 登录认证 | `clearSavedPassword` | `—` | `void` | index.html:2139、index.html:4796、index.html:4800 | 241 |
| 教务请求 | `request` | `String method, String url, String body, String cbId` | `void` | index.html:1956 | 108 |
| 缓存清理 | `clearCache` | `—` | `void` | index.html:4737 | 260 |
| 缓存清理 | `clearAllLocalData` | `—` | `void` | index.html:4722 | 270 |
| 版本与主题 | `versionName` | `—` | `String` | index.html:3263 | 298 |
| 版本与主题 | `isSystemDark` | `—` | `boolean` | index.html:1700 | 307 |
| 版本与主题 | `isReduceMotion` | `—` | `boolean` | index.html:1708 | 313 |
| 版本与主题 | `setThemeMode` | `String mode` | `void` | index.html:1834 | 322 |
| 版本与主题 | `setTheme` | `boolean dark` | `void` | index.html:1835 | 327 |
| 通知权限 | `requestNotifPermission` | `—` | `void` | index.html:3582、index.html:4419 | 341 |
| 通知权限 | `notifStatus` | `—` | `String` | index.html:4372 | 450 |
| 通知权限 | `openNotifSettings` | `—` | `void` | index.html:4446 | 573 |
| 通知权限 | `testNotification` | `—` | `void` | index.html:4439 | 833 |
| 提醒调度 | `scheduleReminders` | `String json` | `String` | index.html:4123 | 414 |
| 提醒调度 | `remindersStatus` | `—` | `String` | index.html:4389 | 425 |
| 提醒调度 | `scheduleExamReminders` | `String json` | `void` | index.html:4134 | 435 |
| 提醒调度 | `testExamNotification` | `—` | `void` | — | 445 |
| 省电与自启 | `isIgnoringBatteryOptimizations` | `—` | `boolean` | index.html:4346、index.html:4546 | 350 |
| 省电与自启 | `requestIgnoreBatteryOptimizations` | `—` | `void` | index.html:4551 | 360 |
| 省电与自启 | `openAutoStartSettings` | `—` | `void` | index.html:4558 | 388 |
| 省电与自启 | `openBatteryOptimizationSettings` | `—` | `void` | — | 401 |
| 省电与自启 | `openExactAlarmSettings` | `—` | `void` | index.html:4457 | 806 |
| 日历 | `createCalendarEvents` | `String json` | `void` | calendar-ui.js:43 | 516 |
| 桌面组件 | `updateWidget` | `String json` | `void` | index.html:4166 | 838 |
| 桌面组件 | `widgetLog` | `—` | `String` | index.html:4592 | 851 |
| 桌面组件 | `clearWidgetLog` | `—` | `void` | index.html:4620 | 856 |
| 桌面组件 | `probeWidget` | `—` | `void` | index.html:4626 | 861 |
| 桌面组件 | `restoreWidget` | `—` | `void` | index.html:4635 | 866 |
| 桌面组件 | `openWidgetPreview` | `—` | `void` | index.html:4584 | 496 |
| 分享与导出 | `shareScreenshot`（两个重载：6 参 / 7 参） | `int x, int y, int w, int h, int vw, String week` | `void` | index.html:4705 | 873 |
| 分享与导出 | `exportFile` | `String name, String content, String mime` | `void` | index.html:4222 | 957 |
| 更新 | `config` | `—` | `String` | index.html:3291 | 638 |
| 更新 | `installUpdate` | `String url, String ver` | `void` | index.html:3354 | 656 |
| 更新 | `openChannelSettings` | `String channel` | `void` | index.html:4452 | 784 |

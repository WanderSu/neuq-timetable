package com.neuq.tt;

/**
 * JS 桥的名字契约。
 *
 * <p>{@code Bridge} 上有三十多个 {@code @JavascriptInterface} 方法，页面按名字调用。
 * 改名的代价不对称：Java 侧改一个字符编译照样通过，JS 侧变成 undefined，只在用户点到
 * 那个按钮时才炸，而且往往是最少人用的路径。
 *
 * <p>这里把名字集中成一份清单，三处互相锁定：
 * <ul>
 *   <li>{@code BridgeContractTest} 用反射比对 {@code Bridge} 真实的注解方法；</li>
 *   <li>{@code tools/test/bridge-contract.test.js} 比对 {@code assets/js/core.js} 里的同一份清单；</li>
 *   <li>页面启动时 {@code NEUQCore.missingBridge} 再验一次运行时是否齐全。</li>
 * </ul>
 *
 * <p>加桥方法时：先在 Bridge 上加，再回来补这里和 core.js，否则两处测试都会红。
 */
final class BridgeContract {

    static final String[] METHODS = {
        "loginForm",
        "request",
        "savePassword",
        "getSavedPassword",
        "hasSavedPassword",
        "clearSavedPassword",
        "logout",
        "clearCache",
        "clearAllLocalData",
        "versionName",
        "isSystemDark",
        "isReduceMotion",
        "setThemeMode",
        "setTheme",
        "requestNotifPermission",
        "isIgnoringBatteryOptimizations",
        "requestIgnoreBatteryOptimizations",
        "openAutoStartSettings",
        "openBatteryOptimizationSettings",
        "scheduleReminders",
        "remindersStatus",
        "scheduleExamReminders",
        "testExamNotification",
        "notifStatus",
        "openNotifSettings",
        "config",
        "installUpdate",
        "openChannelSettings",
        "openExactAlarmSettings",
        "testNotification",
        "updateWidget",
        "widgetLog",
        "clearWidgetLog",
        "probeWidget",
        "restoreWidget",
        "shareScreenshot",
        "exportFile",
        "openWidgetPreview",
        "createCalendarEvents",
    };

    private BridgeContract() {}
}

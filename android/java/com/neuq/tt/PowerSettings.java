package com.neuq.tt;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

/**
 * 系统「电量 / 后台运行」相关页面的跳转。
 *
 * 国内厂商把「自启动」「允许后台运行」放在各自的管家应用里，没有统一 Intent，
 * 只能按品牌逐个尝试组件名；全部失败时退回系统应用详情页，让用户自己找到
 * 电池/耗电管理入口。所有跳转都由用户点击触发，不在后台静默打开页面。
 */
final class PowerSettings {

    private PowerSettings() {}

    /** 自启动 / 后台运行管理页：按品牌依次尝试，失败退回应用详情页。 */
    static boolean openAutoStart(final Activity a) {
        String[][] list = {
            /* 小米 / Redmi / POCO */
            {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"},
            /* 华为 EMUI / HarmonyOS */
            {"com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
            {"com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"},
            /* 荣耀 MagicOS */
            {"com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
            /* OPPO / realme / OnePlus（ColorOS） */
            {"com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
            {"com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"},
            {"com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"},
            {"com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity"},
            /* vivo / iQOO（OriginOS / Funtouch） */
            {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
            {"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"},
            /* 三星 */
            {"com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"},
            {"com.samsung.android.sm", "com.samsung.android.sm.ui.battery.BatteryActivity"},
            /* 魅族 */
            {"com.meizu.safe", "com.meizu.safe.permission.SmartBGActivity"},
            /* 乐视 / 一加旧版 */
            {"com.letv.android.letvsafe", "com.letv.android.letvsafe.AutobootManageActivity"},
            {"com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"}
        };
        for (String[] c : list) {
            try {
                Intent i = new Intent();
                i.setComponent(new ComponentName(c[0], c[1]));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(i);
                WidgetTrace.add(a, "power.autostart", "opened " + c[0] + "/" + c[1]);
                return true;
            } catch (Exception ignored) {
                /* 该机型没有这个页面，继续试下一个 */
            }
        }
        boolean ok = openAppDetails(a);
        WidgetTrace.add(a, "power.autostart", ok ? "fallback app details" : "FAIL");
        return ok;
    }

    /** 系统「电池优化」列表页；个别 ROM 会直接进本 App 的豁免确认页。 */
    static boolean openBatteryOptimizationList(final Activity a) {
        try {
            Intent i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
            WidgetTrace.add(a, "power.batteryList", "opened");
            return true;
        } catch (Exception ignored) {}
        return openAppDetails(a);
    }

    /** 应用详情页：所有系统都有，用户在「耗电 / 电池 / 权限」里能找到后台开关。 */
    static boolean openAppDetails(final Activity a) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + a.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
            return true;
        } catch (Exception ignored) {}
        try {
            Intent i = new Intent(Settings.ACTION_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
            return true;
        } catch (Exception ignored) {}
        return false;
    }
}

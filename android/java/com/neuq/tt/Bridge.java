package com.neuq.tt;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebStorage;
import android.webkit.WebView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONArray;
import org.json.JSONObject;

public class Bridge {
    private final Context ctx;
    private final WebView web;
    private final SharedPreferences sp;
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final CookieJar jar = new CookieJar();

    private static final String UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    public Bridge(Context ctx, WebView web) {
        this.ctx = ctx;
        this.web = web;
        this.sp = ctx.getSharedPreferences("neuq_cookies", Context.MODE_PRIVATE);
        loadJar();
    }

    /* 原生登录输入：绕开 WebView 输入法首个字符被吞/键盘被顶掉的问题 */
    @JavascriptInterface
    public void loginForm(final String sidVal, final String pwdVal) {
        final Activity act = (Activity) ctx;
        act.runOnUiThread(new Runnable() {
            public void run() {
                float d = act.getResources().getDisplayMetrics().density;
                LinearLayout box = new LinearLayout(act);
                box.setOrientation(LinearLayout.VERTICAL);
                int px = (int) (20 * d);
                box.setPadding(px, (int) (8 * d), px, 0);
                final EditText sid = new EditText(act);
                sid.setHint("学号");
                sid.setSingleLine(true);
                sid.setInputType(InputType.TYPE_CLASS_TEXT);
                if (sidVal != null) { sid.setText(sidVal); sid.setSelection(sid.length()); }
                final EditText pwd = new EditText(act);
                pwd.setHint("密码");
                pwd.setSingleLine(true);
                pwd.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                if (pwdVal != null) { pwd.setText(pwdVal); pwd.setSelection(pwd.length()); }
                box.addView(sid);
                box.addView(pwd);
                AlertDialog dlg = new AlertDialog.Builder(act)
                    .setTitle("登录教务")
                    .setView(box)
                    .setPositiveButton("填入", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface di, int w) {
                            String s = sid.getText().toString().trim();
                            String p = pwd.getText().toString();
                            String js = "window.__nativeLoginForm&&window.__nativeLoginForm("
                                + JSONObject.quote(s) + "," + JSONObject.quote(p) + ");";
                            web.evaluateJavascript(js, null);
                        }
                    })
                    .setNegativeButton("取消", null)
                    .create();
                dlg.show();
                dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            }
        });
    }

    @JavascriptInterface
    public void request(final String method, final String url, final String body, final String cbId) {
        pool.execute(new Runnable() {
            public void run() {
                String json;
                try { json = doRequest(method, url, body); }
                catch (Exception e) { json = "{\"error\":\"" + esc(msg(e)) + "\"}"; }
                final String out = json;
                web.post(new Runnable() {
                    public void run() {
                        String arg = "\"" + esc(out) + "\"";
                        web.evaluateJavascript(
                            "window.__netDone&&window.__netDone('" + cbId + "'," + arg + ");", null);
                    }
                });
            }
        });
    }

    private static String msg(Exception e) {
        String m = e.getMessage();
        if (m == null || m.length() == 0) m = e.getClass().getSimpleName();
        return m;
    }

    private String doRequest(String method, String urlStr, String body) throws Exception {
        String curUrl = urlStr;
        String curMethod = method == null ? "GET" : method.toUpperCase();
        String curBody = body;
        int status = 0;
        String text = "";
        for (int hop = 0; hop < 9; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(curUrl).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(45000);
            c.setRequestMethod(curMethod);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            c.setRequestProperty("Accept-Encoding", "identity");
            String cookie = cookieHeader(curUrl);
            if (cookie != null && cookie.length() > 0) c.setRequestProperty("Cookie", cookie);
            if ("POST".equals(curMethod) && curBody != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                byte[] bs = curBody.getBytes("UTF-8");
                c.setFixedLengthStreamingMode(bs.length);
                OutputStream os = c.getOutputStream();
                os.write(bs); os.flush(); os.close();
            }
            status = c.getResponseCode();
            storeCookies(curUrl, c);
            if (status >= 300 && status < 400) {
                String loc = c.getHeaderField("Location");
                if (loc == null) { text = ""; break; }
                if (loc.startsWith("/")) {
                    URL base = new URL(curUrl);
                    loc = base.getProtocol() + "://" + base.getHost()
                        + (base.getPort() > 0 ? ":" + base.getPort() : "") + loc;
                }
                curUrl = loc;
                if (status != 307 && status != 308) { curMethod = "GET"; curBody = null; }
                continue;
            }
            text = status >= 400 ? readAll(c.getErrorStream()) : readAll(c.getInputStream());
            break;
        }
        saveJar();
        return "{\"status\":" + status + ",\"url\":\"" + esc(curUrl) + "\",\"body\":\"" + esc(text) + "\"}";
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    private String cookieHeader(String url) {
        return jar.header(url);
    }

    private void storeCookies(String url, HttpURLConnection c) {
        List<String> raw = null;
        for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase("Set-Cookie")) raw = e.getValue();
        }
        if (raw == null) {
            String single = c.getHeaderField("Set-Cookie");
            if (single != null) { raw = new ArrayList<String>(); raw.add(single); }
        }
        if (raw != null) jar.store(url, raw);
    }

    private void loadJar() {
        String secure = SecureStore.getString(ctx, "jar");
        if (secure != null && secure.length() > 0) {
            jar.loadJson(secure);
            return;
        }
        /* 旧版明文 jar 一次性迁移到 Keystore 加密存储，然后删除明文键。 */
        String legacy = sp.getString("jar", "");
        if (legacy.length() > 0) {
            jar.loadLegacy(legacy);
            saveJar();
            sp.edit().remove("jar").apply();
        }
    }

    private void saveJar() {
        SecureStore.putString(ctx, "jar", jar.dump());
    }

    @JavascriptInterface
    public boolean savePassword(String password) {
        if (password == null || password.length() == 0) return false;
        return SecureStore.putString(ctx, "pwd", password);
    }

    @JavascriptInterface
    public String getSavedPassword() {
        return SecureStore.getString(ctx, "pwd");
    }

    @JavascriptInterface
    public boolean hasSavedPassword() {
        return SecureStore.has(ctx, "pwd");
    }

    @JavascriptInterface
    public void clearSavedPassword() {
        SecureStore.remove(ctx, "pwd");
    }

    @JavascriptInterface
    public void logout() {
        jar.clear();
        SecureStore.remove(ctx, "jar");
        SecureStore.remove(ctx, "pwd");
        sp.edit().remove("jar").apply();
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            if (Build.VERSION.SDK_INT >= 21) cm.flush();
        } catch (Exception ignored) {}
        WidgetTrace.add(ctx, "security.logout", "cookie+password cleared; timetable kept");
    }

    @JavascriptInterface
    public void clearCache() {
        web.post(new Runnable() {
            public void run() {
                try { web.clearCache(true); } catch (Exception ignored) {}
            }
        });
        WidgetTrace.add(ctx, "security.cache", "webview cache cleared");
    }

    @JavascriptInterface
    public void clearAllLocalData() {
        jar.clear();
        SecureStore.clear(ctx);
        sp.edit().clear().apply();
        try { Reminders.clearAll(ctx); } catch (Exception ignored) {}
        try { ExamReminders.clearAll(ctx); } catch (Exception ignored) {}
        try { TodayWidget.clear(ctx); } catch (Exception ignored) {}
        try { WeekWidget.clear(ctx); } catch (Exception ignored) {}
        try { DaysWidget.refresh(ctx); } catch (Exception ignored) {}
        try { ExamWidget.clear(ctx); } catch (Exception ignored) {}
        WidgetTrace.clear(ctx);
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            if (Build.VERSION.SDK_INT >= 21) cm.flush();
            if (Build.VERSION.SDK_INT >= 21) WebStorage.getInstance().deleteAllData();
        } catch (Exception ignored) {}
        web.post(new Runnable() {
            public void run() {
                try { web.clearCache(true); web.clearFormData(); web.clearHistory(); } catch (Exception ignored) {}
                try { web.evaluateJavascript("try{localStorage.clear()}catch(e){}", null); } catch (Exception ignored) {}
            }
        });
        WidgetTrace.add(ctx, "security.clearAll", "local data cleared");
    }

    /* ---------- 原生能力：主题 / 通知 / 组件 / 导出 ---------- */
    @JavascriptInterface
    public String versionName() {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "";
        }
    }

    @JavascriptInterface
    public boolean isSystemDark() {
        int mode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    @JavascriptInterface
    public boolean isReduceMotion() {
        float scale = 1f;
        try {
            scale = Settings.Global.getFloat(ctx.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        } catch (Exception ignored) {}
        return scale == 0f;
    }

    @JavascriptInterface
    public void setThemeMode(String mode) {
        sp.edit().putString("theme_mode", mode == null ? "auto" : mode).apply();
    }

    @JavascriptInterface
    public void setTheme(final boolean dark) {
        sp.edit().putBoolean("theme_dark", dark).apply();
        if (!(ctx instanceof Activity)) return;
        final Activity a = (Activity) ctx;
        a.runOnUiThread(new Runnable() {
            public void run() {
                /* 沉浸式：系统栏保持透明，只切图标明暗 */
                if (a instanceof MainActivity) ((MainActivity) a).applyBars(dark);
                web.setBackgroundColor(Color.TRANSPARENT);
            }
        });
    }

    @JavascriptInterface
    public void requestNotifPermission() {
        if (Build.VERSION.SDK_INT < 33 || !(ctx instanceof Activity)) return;
        Activity a = (Activity) ctx;
        if (a.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1001);
        }
    }

    @JavascriptInterface
    public boolean isIgnoringBatteryOptimizations() {
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        } catch (Exception ignored) {}
        return false;
    }

    @JavascriptInterface
    public void requestIgnoreBatteryOptimizations() {
        if (Build.VERSION.SDK_INT < 23) return;
        if (!(ctx instanceof Activity)) return;
        final Activity a = (Activity) ctx;
        a.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    if (isIgnoringBatteryOptimizations()) {
                        WidgetTrace.add(ctx, "battery.opt", "already ignored");
                        return;
                    }
                    Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                    i.setData(Uri.parse("package:" + ctx.getPackageName()));
                    a.startActivity(i);
                    WidgetTrace.add(ctx, "battery.opt", "request sent");
                } catch (Exception e) {
                    WidgetTrace.add(ctx, "battery.opt", "FAIL " + e);
                    try {
                        Intent i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
                        a.startActivity(i);
                    } catch (Exception ignored) {}
                }
            }
        });
    }

    /** 打开系统的「自启动 / 后台运行」管理页（按品牌试探，失败退回应用详情页）。 */
    @JavascriptInterface
    public void openAutoStartSettings() {
        if (!(ctx instanceof Activity)) return;
        final Activity a = (Activity) ctx;
        a.runOnUiThread(new Runnable() {
            public void run() {
                try { PowerSettings.openAutoStart(a); }
                catch (Exception e) { WidgetTrace.add(ctx, "power.autostart", "FAIL " + e); }
            }
        });
    }

    /** 打开系统的电池优化列表页。 */
    @JavascriptInterface
    public void openBatteryOptimizationSettings() {
        if (!(ctx instanceof Activity)) return;
        final Activity a = (Activity) ctx;
        a.runOnUiThread(new Runnable() {
            public void run() {
                try { PowerSettings.openBatteryOptimizationList(a); }
                catch (Exception e) { WidgetTrace.add(ctx, "power.batteryList", "FAIL " + e); }
            }
        });
    }

    /** 上课提醒排程：{on,items:[{at,title,text}]}，at 为绝对毫秒。返回排程结果 JSON。 */
    @JavascriptInterface
    public String scheduleReminders(String json) {
        try {
            return Reminders.schedule(ctx, new JSONObject(json)).toString();
        } catch (Throwable t) {
            WidgetTrace.add(ctx, "bridge.reminders", "FAIL " + t);
            return "{\"ok\":false}";
        }
    }

    /** 上一次排程结果：{on,count,nextAt,exact,notif}。 */
    @JavascriptInterface
    public String remindersStatus() {
        try {
            return Reminders.statusJson(ctx);
        } catch (Throwable t) {
            return "{}";
        }
    }

    /** 考试提醒：{items:[{name,date,start,room,lead}]}，lead 为提前分钟数。 */
    @JavascriptInterface
    public void scheduleExamReminders(final String json) {
        WidgetTrace.add(ctx, "bridge.examReminders", "len=" + (json == null ? -1 : json.length()));
        try {
            ExamReminders.schedule(ctx, json);
        } catch (Throwable t) {
            WidgetTrace.add(ctx, "bridge.examReminders", "FAIL " + t);
        }
    }

    @JavascriptInterface
    public void testExamNotification() {
        Notif.showExam(ctx, "考试提醒（测试）", "14:00 · 工学馆 215 · 1 小时后开考", 9101);
    }

    @JavascriptInterface
    public String notifStatus() {
        JSONObject o = new JSONObject();
        try {
            boolean enabled = true;
            if (Build.VERSION.SDK_INT >= 24) {
                android.app.NotificationManager nm = (android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                enabled = nm != null && nm.areNotificationsEnabled();
            }
            o.put("enabled", enabled);
            boolean postGranted = true;
            if (Build.VERSION.SDK_INT >= 33) {
                postGranted = ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
            }
            o.put("postGranted", postGranted);
            boolean exactAlarm = true;
            if (Build.VERSION.SDK_INT >= 31) {
                android.app.AlarmManager am = (android.app.AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
                exactAlarm = am != null && am.canScheduleExactAlarms();
            }
            o.put("exactAlarm", exactAlarm);
            if (Build.VERSION.SDK_INT >= 26) {
                android.app.NotificationManager nm = (android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                android.app.NotificationChannel ch = nm == null ? null : nm.getNotificationChannel(Notif.CH);
                android.app.NotificationChannel chExam = nm == null ? null : nm.getNotificationChannel(Notif.CH_EXAM);
                o.put("classChannel", ch != null ? ch.getImportance() != android.app.NotificationManager.IMPORTANCE_NONE : true);
                o.put("examChannel", chExam != null ? chExam.getImportance() != android.app.NotificationManager.IMPORTANCE_NONE : true);
                /* 声音 / 震动 / 横幅全部由渠道决定，把真实值回传给设置页，免得用户以为「授权了就会响」。 */
                o.put("classImportance", ch == null ? -1 : ch.getImportance());
                o.put("classChannelId", Notif.CH);
                o.put("examImportance", chExam == null ? -1 : chExam.getImportance());
                o.put("classSound", ch == null || ch.getSound() != null);
                o.put("classVibrate", ch != null && ch.shouldVibrate());
                if (nm != null) {
                    o.put("dnd", nm.getCurrentInterruptionFilter() != android.app.NotificationManager.INTERRUPTION_FILTER_ALL);
                }
            } else {
                o.put("classChannel", true);
                o.put("examChannel", true);
            }
            o.put("sdk", Build.VERSION.SDK_INT);
        } catch (Exception ignored) {}
        return o.toString();
    }

    /** 设置页里的「小组件预览」：打开一个原生页面，用真实布局 + 当前快照画四种组件。 */
    @JavascriptInterface
    public void openWidgetPreview() {
        if (!(ctx instanceof Activity)) return;
        final Activity a = (Activity) ctx;
        a.runOnUiThread(new Runnable() {
            public void run() {
                try { a.startActivity(new Intent(a, WidgetPreviewActivity.class)); }
                catch (Exception ignored) {}
            }
        });
    }

    private String calPending; /* 等权限结果的待写数据，允许后自动继续 */

    /**
     * 「我的」页：把未来一段时间的课程与考试写进系统日历。
     *
     * <p>先把课表算成一条条具体事件（哪个日期、几点到几点）再传过来，这里只管插日历。
     * 写之前会删掉上一次本 App 写的事件，所以重复点是覆盖。
     */
    @JavascriptInterface
    public void createCalendarEvents(final String json) {
        if (!(ctx instanceof Activity)) {
            calDone("{\"ok\":false,\"msg\":\"只能在 App 内写入日历\"}");
            return;
        }
        final Activity a = (Activity) ctx;
        if (Build.VERSION.SDK_INT >= 23 && (a.checkSelfPermission("android.permission.READ_CALENDAR") != PackageManager.PERMISSION_GRANTED
            || a.checkSelfPermission("android.permission.WRITE_CALENDAR") != PackageManager.PERMISSION_GRANTED)) {
            calPending = json;
            a.runOnUiThread(new Runnable() {
                public void run() {
                    try { a.requestPermissions(new String[]{
                        "android.permission.READ_CALENDAR", "android.permission.WRITE_CALENDAR"}, 1002); }
                    catch (Exception ignored) {}
                }
            });
            calDone("{\"ok\":false,\"needPerm\":true,\"msg\":\"需要日历权限\"}");
            return;
        }
        doCalendarWrite(json);
    }

    /** MainActivity 收到权限结果后转进来。 */
    void onCalendarPermissionResult(boolean granted) {
        final String j = calPending;
        calPending = null;
        if (j == null) return;
        if (granted) doCalendarWrite(j);
        else calDone("{\"ok\":false,\"msg\":\"没有日历权限，写不进去。可在系统设置里给「东秦课表」打开日历权限\"}");
    }

    private void doCalendarWrite(final String json) {
        pool.execute(new Runnable() {
            public void run() {
                String out;
                try {
                    out = CalendarExport.write(ctx, json).toString();
                } catch (Exception e) {
                    String m = e.getMessage() == null ? e.toString() : e.getMessage();
                    out = "{\"ok\":false,\"msg\":" + JSONObject.quote(m) + "}";
                }
                calDone(out);
            }
        });
    }

    /** 把结果回给页面（页面侧 window.__calDone）。 */
    private void calDone(final String jsonText) {
        final String code = "window.__calDone&&window.__calDone(" + JSONObject.quote(jsonText) + ")";
        web.post(new Runnable() {
            public void run() {
                try { web.evaluateJavascript(code, null); } catch (Throwable ignored) {}
            }
        });
    }

    @JavascriptInterface
    public void openNotifSettings() {
        if (!(ctx instanceof Activity)) return;
        final Activity a = (Activity) ctx;
        a.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    Intent i = new Intent();
                    if (Build.VERSION.SDK_INT >= 26) {
                        i.setAction(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                        i.putExtra(Settings.EXTRA_APP_PACKAGE, ctx.getPackageName());
                    } else {
                        i.setAction("android.settings.APP_NOTIFICATION_SETTINGS");
                        i.putExtra("app_package", ctx.getPackageName());
                        i.putExtra("app_uid", ctx.getApplicationInfo().uid);
                    }
                    a.startActivity(i);
                } catch (Exception e) {
                    try {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        i.setData(Uri.parse("package:" + ctx.getPackageName()));
                        a.startActivity(i);
                    } catch (Exception ignored) {}
                }
            }
        });
    }

    /**
     * 国内直连 GitHub 经常被拖到几十 KB/s 甚至断连，这里按顺序试几个公开加速前缀：
     * 前缀 + 原始 release 地址即可，不需要改写链接本身。任一源拿到完整文件就停止。
     *
     * <p>列表来自 BuildConfig（构建时由 gradle 注入），换镜像或加新前缀不用改 Java：
     * 改 app/build.gradle.kts 的 UPDATE_MIRRORS，或者构建时 -PupdateMirrors=...。
     * 末位永远补一个空串做直连兜底，避免把「直连」也写进配置后忘掉。
     */
    private static final String[] UP_SRC = buildMirrors();
    private static final String[] UP_SRC_NAME = buildMirrorNames();

    private static String[] buildMirrors() {
        String cfg = BuildConfig.UPDATE_MIRRORS == null ? "" : BuildConfig.UPDATE_MIRRORS.trim();
        String[] parts = cfg.split(",");
        int n = 0;
        for (String s : parts) if (s.trim().length() > 0) n++;
        String[] out = new String[n + 1];
        int i = 0;
        for (String s : parts) if (s.trim().length() > 0) out[i++] = s.trim();
        out[n] = "";   /* 直连兜底，永远最后一位 */
        return out;
    }

    /** 给界面看的短名字：取主机名，省掉 https:// 与末尾斜杠。 */
    private static String[] buildMirrorNames() {
        String[] mirrors = UP_SRC;
        String[] names = new String[mirrors.length];
        for (int i = 0; i < mirrors.length; i++) {
            String m = mirrors[i];
            if (m.length() == 0) { names[i] = "直连"; continue; }
            String host = m.replaceFirst("^https?://", "").replaceAll("/+$", "");
            names[i] = host;
        }
        return names;
    }

    /** 供页面读取的构建期配置：仓库地址与镜像列表，避免同一个值在 Java 和 JS 里各写一份。 */
    @JavascriptInterface
    public String config() {
        JSONObject o = new JSONObject();
        try {
            o.put("repo", BuildConfig.UPDATE_REPO);
            JSONArray a = new JSONArray();
            for (int i = 0; i < UP_SRC.length; i++) {
                JSONObject m = new JSONObject();
                m.put("prefix", UP_SRC[i]);
                m.put("name", UP_SRC_NAME[i]);
                a.put(m);
            }
            o.put("mirrors", a);
        } catch (Exception ignored) {}
        return o.toString();
    }

    /** 下载新版本 APK 并交给系统安装器；进度/失败通过 window.__updProgress / __updFail 回传。 */
    @JavascriptInterface
    public void installUpdate(final String url, final String ver) {
        if (url == null || url.length() == 0) {
            updJs("window.__updFail&&window.__updFail('下载地址为空')");
            return;
        }
        pool.execute(new Runnable() {
            public void run() {
                Exception last = null;
                File dir;
                try {
                    /* 和分享图一样放在 export 目录，复用 ExportProvider 的只读授权，不用申请存储权限。 */
                    dir = ctx.getExternalFilesDir("export");
                    if (dir == null) dir = ctx.getCacheDir();
                    if (dir == null) throw new java.io.IOException("没有可写目录");
                    if (!dir.exists()) dir.mkdirs();
                } catch (Exception e) {
                    updJs("window.__updFail&&window.__updFail(" + JSONObject.quote(msg(e)) + ")");
                    return;
                }

                for (int i = 0; i < UP_SRC.length; i++) {
                    String label = UP_SRC_NAME[i];
                    String full = UP_SRC[i].length() == 0 ? url : (UP_SRC[i] + url);
                    updJs("window.__updSource&&window.__updSource(" + JSONObject.quote(label) + ")");
                    File out = null;
                    try {
                        out = downloadApk(full, dir, ver, label);
                        final File apk = out;
                        ((Activity) ctx).runOnUiThread(new Runnable() {
                            public void run() { installApk(apk); }
                        });
                        return;
                    } catch (Exception e) {
                        last = e;
                        try { if (out != null && out.exists()) out.delete(); } catch (Exception ignored) {}
                        /* 换下一个源之前清掉进度，避免界面停在某个百分比 */
                        updJs("window.__updProgress&&window.__updProgress(0,0)");
                    }
                }
                updJs("window.__updFail&&window.__updFail("
                    + JSONObject.quote("所有下载源都失败：" + msg(last)) + ")");
            }
        });
    }

    /** 从 full 地址拉完整 APK；大小对不上（镜像返回错误页/被截断）就当这个源失败。 */
    private File downloadApk(String full, File dir, String ver, String label) throws Exception {
        HttpURLConnection c = null;
        File out = new File(dir, "update-" + (ver == null ? "new" : ver.replaceAll("[^0-9A-Za-z._-]", ""))
            + "-" + label.replaceAll("[^0-9A-Za-z._-]", "") + ".apk");
        if (out.exists()) out.delete();
        FileOutputStream fo = null;
        InputStream in = null;
        try {
            c = (HttpURLConnection) new URL(full).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "neuq-tt-android");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new java.io.IOException("HTTP " + code);
            long total = c.getContentLength();
            /* 镜像返回 HTML 错误页时也常是 200，先按长度挡掉明显不对的 */
            if (total > 0 && total < 51200) throw new java.io.IOException("返回内容过小 " + total + "B");
            in = c.getInputStream();
            fo = new FileOutputStream(out);
            byte[] buf = new byte[16384];
            long got = 0, last = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                fo.write(buf, 0, n);
                got += n;
                long t = System.currentTimeMillis();
                if (t - last > 250) {
                    last = t;
                    updJs("window.__updProgress&&window.__updProgress(" + got + "," + total + ")");
                }
            }
            fo.flush();
            fo.close();
            fo = null;
            in.close();
            in = null;
            updJs("window.__updProgress&&window.__updProgress(" + got + "," + total + ")");
            if (total > 0 && got < total) throw new java.io.IOException("下载不完整 " + got + "/" + total);
            if (got < 51200) throw new java.io.IOException("文件过小 " + got + "B");
            return out;
        } finally {
            try { if (fo != null) fo.close(); } catch (Exception ignored) {}
            try { if (in != null) in.close(); } catch (Exception ignored) {}
            if (c != null) c.disconnect();
        }
    }

    private void updJs(final String code) {
        try {
            web.post(new Runnable() {
                public void run() {
                    try { web.evaluateJavascript(code, null); } catch (Exception ignored) {}
                }
            });
        } catch (Exception ignored) {}
    }

    /** 拉起系统安装器；没允许「安装未知应用」时先跳去授权页，回来再点一次。 */
    private void installApk(File apk) {
        try {
            if (Build.VERSION.SDK_INT >= 26 && !ctx.getPackageManager().canRequestPackageInstalls()) {
                Intent s = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                s.setData(Uri.parse("package:" + ctx.getPackageName()));
                s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(s);
                updJs("window.__updFail&&window.__updFail('已打开「安装未知应用」设置，允许后回到本页再点一次下载安装')");
                return;
            }
            Uri uri = Uri.parse("content://com.neuq.tt.export/" + Uri.encode(apk.getName()));
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            updJs("window.__updLaunch&&window.__updLaunch()");
        } catch (Exception e) {
            updJs("window.__updFail&&window.__updFail(" + JSONObject.quote(msg(e)) + ")");
        }
    }

    /** 打开指定通知渠道的系统设置页（声音、震动、横幅/悬浮都在这里）。 */
    @JavascriptInterface
    public void openChannelSettings(final String channel) {
        if (!(ctx instanceof Activity)) return;
        final Activity a = (Activity) ctx;
        a.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    if (Build.VERSION.SDK_INT >= 26) {
                        Intent i = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
                        i.putExtra(Settings.EXTRA_APP_PACKAGE, ctx.getPackageName());
                        i.putExtra(Settings.EXTRA_CHANNEL_ID, channel);
                        a.startActivity(i);
                    } else {
                        openNotifSettings();
                    }
                } catch (Exception e) {
                    openNotifSettings();
                }
            }
        });
    }

    @JavascriptInterface
    public void openExactAlarmSettings() {
        if (!(ctx instanceof Activity)) return;
        final Activity a = (Activity) ctx;
        a.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    if (Build.VERSION.SDK_INT >= 31) {
                        Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                        i.setData(Uri.parse("package:" + ctx.getPackageName()));
                        a.startActivity(i);
                    } else {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        i.setData(Uri.parse("package:" + ctx.getPackageName()));
                        a.startActivity(i);
                    }
                } catch (Exception e) {
                    try {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        i.setData(Uri.parse("package:" + ctx.getPackageName()));
                        a.startActivity(i);
                    } catch (Exception ignored) {}
                }
            }
        });
    }

    @JavascriptInterface
    public void testNotification() {
        Notif.show(ctx, "上课提醒（测试）", "传热学 · 工A302 · 10 分钟后上课", 9001);
    }

    @JavascriptInterface
    public void updateWidget(final String json) {
        /* JS 桥运行在 JavaBridge 线程；组件更新回到主线程，避免部分 ROM 的
           AppWidgetManager 在后台线程更新时静默失败。 */
        WidgetTrace.add(ctx, "bridge.updateWidget", "jsonLength=" + (json == null ? -1 : json.length()));
        web.post(new Runnable() {
            public void run() {
                try { TodayWidget.save(ctx, json); }
                catch (Throwable t) { WidgetTrace.add(ctx, "bridge.updateWidget", "FAIL " + t); }
            }
        });
    }

    @JavascriptInterface
    public String widgetLog() {
        return WidgetTrace.read(ctx);
    }

    @JavascriptInterface
    public void clearWidgetLog() {
        WidgetTrace.clear(ctx);
    }

    @JavascriptInterface
    public void probeWidget() {
        TodayWidget.probe(ctx);
    }

    @JavascriptInterface
    public void restoreWidget() {
        TodayWidget.refresh(ctx);
        WeekWidget.refresh(ctx);
    }

    /** 兼容旧 JS 调用（无 docH）。 */
    @JavascriptInterface
    public void shareScreenshot(final int x, final int y, final int w, final int h, final int vw, final String week) {
        shareScreenshot(x, y, w, h, vw, week, 0);
    }

    /** 把当前课表区域截图成 PNG，走系统分享面板。x/y/w/h 为 CSS 像素，vw 为视口宽度，docH 为需要的完整文档高度（用于展开截全图）。 */
    @JavascriptInterface
    public void shareScreenshot(final int x, final int y, final int w, final int h, final int vw, final String week, final int docH) {
        final Activity act = (Activity) ctx;
        act.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    float scale = vw > 0 ? web.getWidth() / (float) vw : 1f;
                    int fullW = web.getWidth(), fullH = web.getHeight();
                    if (fullW <= 0 || fullH <= 0) return;
                    final int targetH = Math.max(fullH, docH > 0 ? (int) Math.ceil(docH * scale) : fullH);
                    final int maxH = 12000; // 防止超大 bitmap OOM
                    final int drawH = Math.min(targetH, maxH);

                    Runnable capture = new Runnable() {
                        public void run() {
                            try {
                                Bitmap full = Bitmap.createBitmap(fullW, drawH, Bitmap.Config.ARGB_8888);
                                full.eraseColor(Color.TRANSPARENT);
                                web.draw(new Canvas(full));
                                int cw = Math.max(1, Math.min((int) Math.ceil(w * scale), fullW));
                                int ch = Math.max(1, Math.min((int) Math.ceil(h * scale), drawH));
                                int cx = Math.max(0, Math.min((int) Math.round(x * scale), fullW - cw));
                                int cy = Math.max(0, Math.min((int) Math.round(y * scale), drawH - ch));
                                Bitmap crop = Bitmap.createBitmap(full, cx, cy, cw, ch);
                                if (crop != full) full.recycle();
                                File dir = ctx.getExternalFilesDir("export");
                                if (dir == null) return;
                                if (!dir.exists()) dir.mkdirs();
                                File f = new File(dir, "timetable-week-" + (week == null || week.length() == 0 ? "x" : week) + ".png");
                                FileOutputStream fo = new FileOutputStream(f);
                                crop.compress(Bitmap.CompressFormat.PNG, 100, fo);
                                fo.close();
                                crop.recycle();
                                Uri uri = Uri.parse("content://com.neuq.tt.export/" + Uri.encode(f.getName()));
                                Intent send = new Intent(Intent.ACTION_SEND);
                                send.setType("image/png");
                                send.putExtra(Intent.EXTRA_STREAM, uri);
                                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                Intent chooser = Intent.createChooser(send, "分享课表");
                                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                act.startActivity(chooser);
                                try { web.evaluateJavascript("try{window.__shareShotDone&&window.__shareShotDone()}catch(e){}", null); } catch (Exception ignored) {}
                            } catch (Exception e) {
                                try { web.evaluateJavascript("try{window.__shareShotDone&&window.__shareShotDone()}catch(e){}", null); } catch (Exception ignored) {}
                            }
                        }
                    };

                    if (drawH > fullH) {
                        android.view.ViewGroup.LayoutParams lp = web.getLayoutParams();
                        final int oldH = lp.height;
                        lp.height = drawH;
                        web.setLayoutParams(lp);
                        web.measure(
                            android.view.View.MeasureSpec.makeMeasureSpec(fullW, android.view.View.MeasureSpec.EXACTLY),
                            android.view.View.MeasureSpec.makeMeasureSpec(drawH, android.view.View.MeasureSpec.EXACTLY)
                        );
                        web.layout(0, 0, fullW, drawH);
                        web.postDelayed(new Runnable() {
                            public void run() {
                                try { capture.run(); }
                                finally {
                                    android.view.ViewGroup.LayoutParams lp2 = web.getLayoutParams();
                                    lp2.height = oldH;
                                    web.setLayoutParams(lp2);
                                    web.requestLayout();
                                }
                            }
                        }, 320);
                    } else {
                        web.postDelayed(capture, 120);
                    }
                } catch (Exception e) {
                    try { web.evaluateJavascript("try{window.__shareShotDone&&window.__shareShotDone()}catch(e){}", null); } catch (Exception ignored) {}
                }
            }
        });
    }
    @JavascriptInterface
    public void exportFile(String name, String content, String mime) {
        try {
            String safe = name == null ? "课表.ics" : name.replaceAll("[\\\\/:*?\"<>|]", "-");
            File dir = ctx.getExternalFilesDir("export");
            if (dir == null) return;
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, safe);
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(content.getBytes("UTF-8"));
            fo.close();
            Uri uri = Uri.parse("content://com.neuq.tt.export/" + Uri.encode(safe));
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mime == null || mime.length() == 0 ? "text/calendar" : mime);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            /* 部分 ROM 的 chooser 只认 ClipData 的读授权，EXTRA_STREAM 单独给不够 */
            send.setClipData(ClipData.newUri(ctx.getContentResolver(), safe, uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, "导出课表");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ctx.startActivity(chooser);
        } catch (Exception ignored) {}
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }
}

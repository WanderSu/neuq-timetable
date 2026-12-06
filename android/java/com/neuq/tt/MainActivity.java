package com.neuq.tt;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

public class MainActivity extends Activity {
    private WebView web;
    /* 桥实例：日历权限结果要回调到它，才能「点一次、授权后自己接着写」 */
    private Bridge bridge;
    /* 系统栏占位（CSS px），由 WindowInsets 换算，推给页面自己避让 */
    private int inTop, inBottom, inLeft, inRight;
    /* WebView 的 <input type=file> 回调；不实现的话点"选择图片"毫无反应 */
    private ValueCallback<Uri[]> filePathCallback;
    private static final int REQ_FILE_CHOOSER = 1001;

    @SuppressLint({"SetJavaScriptEnabled", "NewApi"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String tm = getSharedPreferences("neuq_cookies", MODE_PRIVATE).getString("theme_mode", "auto");
        boolean sys = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        boolean dark = tm.equals("dark") || (tm.equals("auto") && sys);

        Window win = getWindow();
        win.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        win.setStatusBarColor(Color.TRANSPARENT);
        win.setNavigationBarColor(Color.TRANSPARENT);
        /* 关掉系统给透明栏自动加的遮罩，否则刘海/手势条那一条会发灰 */
        win.setStatusBarContrastEnforced(false);
        win.setNavigationBarContrastEnforced(false);
        /* 内容铺满整屏，insets 由页面自己避让 */
        win.setDecorFitsSystemWindows(false);
        /* 允许内容延伸到刘海/挖孔区域，页面按 inset 自己留白 */
        WindowManager.LayoutParams lp = win.getAttributes();
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        win.setAttributes(lp);
        applyBars(dark);

        /* 提前建好通知渠道：设置页的诊断和「声音/震动/悬浮」入口都指向它，
           否则要等第一条提醒触发才存在。 */
        try { Notif.ensure(this); Notif.ensureExam(this); } catch (Exception ignored) {}

        web = new WebView(this);
        setContentView(web);
        /* 前台渲染优先：滚动、切页时不容易被系统降级成低优先级渲染进程 */
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        WebSettings st = web.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setDatabaseEnabled(true);
        st.setUseWideViewPort(true);
        st.setLoadWithOverviewMode(true);
        st.setSupportZoom(false);
        st.setBuiltInZoomControls(false);
        /* 本地壳是静态资源，用默认缓存策略：重复启动不必重新解析 270 KB 单文件。 */
        st.setCacheMode(WebSettings.LOAD_DEFAULT);
        /* 壳只走 http://127.0.0.1，不需要 file:// 与 content:// 协议，关掉减少攻击面 */
        st.setAllowFileAccess(false);
        st.setAllowContentAccess(false);
        st.setJavaScriptCanOpenWindowsAutomatically(false);
        /* WebView 的表单缓存关闭；但这不等于关闭系统自动填充。
           之前这里把整个 WebView 标成 IMPORTANT_FOR_AUTOFILL_NO，
           会让 Bitwarden 只能走无障碍兜底，首次点击容易和输入法抢焦点。 */
        st.setSaveFormData(false);
        st.setSavePassword(false);
        st.setUserAgentString("Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");
        /* 本地页面自己不发跨协议请求（教务走原生 Bridge.request），没必要放行混合内容 */
        st.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        /* 页面自带深浅色与透明底，禁止系统强制暗色，否则渐变背景会被压成灰黑 */
        st.setAlgorithmicDarkeningAllowed(false);
        web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_YES);
        /* 透明底：body 的渐变要能透到状态栏/导航栏后面 */
        web.setBackgroundColor(Color.TRANSPARENT);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        bridge = new Bridge(this, web);
        web.addJavascriptInterface(bridge, "Neuq");
        web.setWebViewClient(new WebViewClient() {
            /* 只允许本地壳在 WebView 内加载，外部链接一律交给系统浏览器。
               否则远程页面会继承 addJavascriptInterface 注入的 Neuq 桥，
               能读已保存的密码、发任意请求、写文件。 */
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return openOutside(url);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                return openOutside(req == null || req.getUrl() == null ? null : req.getUrl().toString());
            }
            @Override public void onPageFinished(WebView v, String url) {
                pushInsets();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = cb;
                try {
                    Intent i = params.createIntent();
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(i, REQ_FILE_CHOOSER);
                    return true;
                } catch (Throwable t) {
                    filePathCallback = null;
                    return false;
                }
            }
        });

        final View dv = win.getDecorView();
        dv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets ins) {
                float d = getResources().getDisplayMetrics().density;
                int t, bo, l, r;
                /* targetSdk 35 起系统强制 edge-to-edge：页面本来就要顶到状态栏下，
                   旧的 getSystemWindowInset* 不再反映键盘与刘海，
                   会导致输入框被输入法盖住。统一按类型取，systemBars + ime + 刘海都算进去。 */
                android.graphics.Insets b = ins.getInsets(
                    WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime()
                        | WindowInsets.Type.displayCutout());
                t = b.top;
                bo = b.bottom;
                l = b.left;
                r = b.right;
                inTop = Math.round(Math.max(t, 0) / d);
                inBottom = Math.round(Math.max(bo, 0) / d);
                inLeft = Math.round(Math.max(l, 0) / d);
                inRight = Math.round(Math.max(r, 0) / d);
                pushInsets();
                return ins;
            }
        });
        dv.requestApplyInsets();

        int port = LocalServer.start(this);
        web.loadUrl("http://127.0.0.1:" + port + "/index.html");
        /* decor 已 attach，这时再刷一次系统栏图标明暗，补上 onCreate 早期那次空跑 */
        applyBars(dark);
    }

    /** 沉浸式系统栏：透明 + 按主题切换图标明暗。Bridge.setTheme 也会调这里。 */
    void applyBars(boolean dark) {
        Window win = getWindow();
        win.setStatusBarColor(Color.TRANSPARENT);
        win.setNavigationBarColor(Color.TRANSPARENT);
        /* API 33 起 setSystemUiVisibility 已废弃，改用 WindowInsetsController 控制图标明暗。
           必须从 decorView 取：PhoneWindow.getInsetsController() 在 attach 之前会抛 NPE。 */
        WindowInsetsController c = win.getDecorView().getWindowInsetsController();
        if (c != null) {
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            c.setSystemBarsAppearance(dark ? 0 : mask, mask);
        }
        if (web != null) web.setBackgroundColor(Color.TRANSPARENT);
    }

    private void pushInsets() {
        if (web == null) return;
        final String code = "window.__setInsets&&window.__setInsets("
            + inTop + "," + inBottom + "," + inLeft + "," + inRight + ")";
        web.post(new Runnable() {
            @Override public void run() {
                try { web.evaluateJavascript(code, null); } catch (Throwable ignored) {}
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == 1002 && bridge != null) {
            bridge.onCalendarPermissionResult(res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED);
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_FILE_CHOOSER) {
            if (filePathCallback != null) {
                Uri[] out = null;
                if (res == RESULT_OK && data != null) {
                    try { out = WebChromeClient.FileChooserParams.parseResult(res, data); } catch (Throwable ignored) {}
                }
                filePathCallback.onReceiveValue(out);
                filePathCallback = null;
            }
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override
    protected void onPause() {
        super.onPause();
        /* 延迟落盘的 Cookie 在后台前补写，避免进程被系统回收后会话丢失 */
        if (bridge != null) bridge.flushJar();
        if (web != null) {
            web.onPause();
            web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, true);
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN && web != null) {
            web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, true);
        }
    }

    @Override
    protected void onDestroy() {
        if (bridge != null) bridge.flushJar();
        if (web != null) {
            try {
                web.loadUrl("about:blank");
                web.clearHistory();
                web.removeAllViews();
                web.destroy();
            } catch (Throwable ignored) {}
            web = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) {
            web.onResume();
            web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
            boolean sys = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            web.evaluateJavascript("window.__sysThemeChanged&&window.__sysThemeChanged(" + sys + ")", null);
            web.evaluateJavascript("window.__refreshBatteryOptUI&&window.__refreshBatteryOptUI()", null);
            pushInsets();
        }
        /* 进前台时重画一次组件并重挂刷新闹钟：ROM 清理后台会把闹钟一并清掉，
           用户打开 App 这一步正好是唯一能确定重新接上链路的时机。 */
        try { TodayWidget.refresh(this); } catch (Throwable ignored) {}
    }

    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        if (web != null) {
            boolean sys = (cfg.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            web.evaluateJavascript("window.__sysThemeChanged&&window.__sysThemeChanged(" + sys + ")", null);
            getWindow().getDecorView().requestApplyInsets();
        }
    }

    /**
     * 判定 URL 是否留在 WebView 内。只放行本机回环地址；其余用系统浏览器打开。
     *
     * @return true 表示已拦截（不在 WebView 内加载）
     */
    private boolean openOutside(String url) {
        if (url == null) return false;
        try {
            Uri u = Uri.parse(url);
            String scheme = u.getScheme();
            if (scheme == null) return false;
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                /* intent://、market:// 之类交给系统；不认识的协议直接拦掉，避免落到 WebView 里报错 */
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, u);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception ignored) {}
                return true;
            }
            String host = u.getHost();
            if ("127.0.0.1".equals(host) || "localhost".equals(host)) return false;
            Intent i = new Intent(Intent.ACTION_VIEW, u);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * 返回键先问页面：外观设置这类二级页打开时只关页面，不该直接退 App。
     * evaluateJavascript 是异步的，结果在回调里决定走不走默认退出。
     */
    @Override
    public void onBackPressed() {
        if (web == null) { super.onBackPressed(); return; }
        try {
            web.evaluateJavascript(
                "(function(){try{return window.__backPressed&&window.__backPressed()?1:0}catch(e){return 0}})()",
                new ValueCallback<String>() {
                    @Override public void onReceiveValue(String v) {
                        if (!"1".equals(v)) backToExit();
                    }
                });
        } catch (Throwable t) {
            backToExit();
        }
    }

    private void backToExit() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}

package com.neuq.tt;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Cookie 的加密落盘。
 *
 * <p>单次落盘是 RSA 包装 + AES-GCM 加密 + SharedPreferences 写，几毫秒起步；
 * 同步链路一次要发七八个请求，逐个请求都写会白烧 CPU 与 flash。这里合并成一次延迟写：
 * 请求返回后只标记，{@value #DELAY_MS}ms 内没有新变更再真正写盘，
 * 进后台或退出时用 {@link #flush()} 立即补写。
 */
final class JarPersistence {

    private static final long DELAY_MS = 600;

    private final Context ctx;
    private final SharedPreferences sp;
    private final CookieJar jar;

    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "jar-writer");
        t.setDaemon(true);
        return t;
    });

    private ScheduledFuture<?> pending;

    JarPersistence(Context ctx, SharedPreferences sp, CookieJar jar) {
        this.ctx = ctx;
        this.sp = sp;
        this.jar = jar;
    }

    /** 从 Keystore 加密存储恢复；旧版明文 jar 一次性迁移后删除明文键。 */
    void load() {
        String secure = SecureStore.getString(ctx, "jar");
        if (secure != null && secure.length() > 0) {
            jar.loadJson(secure);
            return;
        }
        String legacy = sp.getString("jar", "");
        if (legacy.length() > 0) {
            jar.loadLegacy(legacy);
            schedule();
            sp.edit().remove("jar").apply();
        }
    }

    /** 标记变更；DELAY_MS 内的多次变更只落盘一次。 */
    synchronized void schedule() {
        if (pending != null) pending.cancel(false);
        pending = worker.schedule(this::write, DELAY_MS, TimeUnit.MILLISECONDS);
    }

    /** 立即落盘（Activity 进后台 / 销毁前调用，避免延迟写被系统连进程一起杀掉）。 */
    synchronized void flush() {
        if (pending == null) return;
        pending.cancel(false);
        pending = null;
        write();
    }

    /** 取消尚未执行的落盘（登出、清数据时用，避免把已清除的状态又写回去）。 */
    synchronized void cancel() {
        if (pending != null) {
            pending.cancel(false);
            pending = null;
        }
    }

    private void write() {
        SecureStore.putString(ctx, "jar", jar.dump());
    }
}

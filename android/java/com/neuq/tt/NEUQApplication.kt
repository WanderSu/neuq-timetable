package com.neuq.tt

import android.app.Application

/**
 * 应用入口。
 *
 * 只做三件「必须在任何页面之前完成」的事：注入依赖容器、让 Room 拿到 Context、
 * 预建通知渠道（旧 Java 链路靠渠道决定声音/震动，晚建一次就会漏掉一条提醒）。
 */
class NEUQApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        // 通知渠道在旧实现里是幂等的，重复调用不会重建；失败也不能拦住启动
        runCatching {
            Notif.ensure(this)
            Notif.ensureExam(this)
        }
    }
}

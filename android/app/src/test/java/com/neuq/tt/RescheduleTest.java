package com.neuq.tt;

import static com.google.common.truth.Truth.assertThat;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 重排入口的护栏。
 *
 * <p>要守住两件事：一是「哪些广播算数」——漏登记一条，改完时区那次重排就静默不生效；
 * 二是「一步失败不拖垮后面」——旧版七八个 try-catch 是散着写的，现在收成一个循环，
 * 更容易在重构时不小心把 catch 去掉，让一个组件刷新异常连带把提醒也不排了。
 */
public class RescheduleTest {

    private static final String[] MANIFEST_ACTIONS = {
        "android.intent.action.BOOT_COMPLETED",
        "android.intent.action.MY_PACKAGE_REPLACED",
        "android.intent.action.TIME_SET",
        "android.intent.action.TIMEZONE_CHANGED",
        "android.intent.action.DATE_CHANGED",
        "android.intent.action.QUICKBOOT_POWERON",
        "com.htc.intent.action.QUICKBOOT_POWERON",
        "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
    };

    @After public void tearDown() {
        Reschedule.restoreDefaults();
    }

    @Test public void triggers_acceptsEveryRegisteredAction() {
        for (String a : MANIFEST_ACTIONS) {
            assertThat(Reschedule.triggers(a)).isTrue();
        }
    }

    @Test public void triggers_rejectsUnknownAndNull() {
        assertThat(Reschedule.triggers("com.example.OTHER")).isFalse();
        assertThat(Reschedule.triggers("")).isFalse();
        assertThat(Reschedule.triggers(null)).isFalse();
    }

    @Test public void triggers_listMatchesManifestCount() {
        assertThat(Reschedule.TRIGGERS).hasLength(MANIFEST_ACTIONS.length);
    }

    @Test public void all_runsEveryStepInOrder() {
        List<String> seen = new ArrayList<>();
        Reschedule.lessons = c -> seen.add("lessons");
        Reschedule.exams = c -> seen.add("exams");
        Reschedule.widgets = c -> seen.add("widgets");
        Reschedule.widgetSchedule = c -> seen.add("widgetSchedule");

        Reschedule.all(null);

        assertThat(seen).containsExactly("lessons", "exams", "widgets", "widgetSchedule").inOrder();
    }

    @Test public void all_oneStepFailingDoesNotStopTheRest() {
        List<String> seen = new ArrayList<>();
        Reschedule.lessons = c -> seen.add("lessons");
        Reschedule.exams = c -> {
            throw new IllegalStateException("闹钟权限被撤销");
        };
        Reschedule.widgets = c -> seen.add("widgets");
        Reschedule.widgetSchedule = c -> seen.add("widgetSchedule");

        Reschedule.all(null);

        // 考试提醒挂了，上课提醒与组件仍要照常跑
        assertThat(seen).containsExactly("lessons", "widgets", "widgetSchedule").inOrder();
    }

    @Test public void restoreDefaults_swapsBackTestHooks() {
        Reschedule.lessons = c -> { };
        Reschedule.restoreDefaults();
        assertThat(Reschedule.lessons).isNotNull();
        assertThat(Reschedule.exams).isNotNull();
        assertThat(Reschedule.widgets).isNotNull();
        assertThat(Reschedule.widgetSchedule).isNotNull();
    }
}

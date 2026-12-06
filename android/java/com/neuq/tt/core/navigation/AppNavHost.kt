package com.neuq.tt.core.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.neuq.tt.domain.model.ThemeMode
import com.neuq.tt.feature.placeholder.PlaceholderScreen
import com.neuq.tt.feature.settings.AppearanceScreen
import com.neuq.tt.feature.timetable.TimetableEvent
import com.neuq.tt.feature.timetable.TimetableScreen
import com.neuq.tt.feature.timetable.TimetableUiState

/** 五个 tab + 一个二级页；路由常量集中在这里，避免字符串散落。 */
object Routes {
    const val TIMETABLE = "timetable"
    const val CLASSROOM = "classroom"
    const val GRADES = "grades"
    const val EXAMS = "exams"
    const val SETTINGS = "settings"
    const val APPEARANCE = "settings/appearance"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab(Routes.TIMETABLE, "课表", Icons.Filled.Home),
    Tab(Routes.CLASSROOM, "空教室", Icons.Filled.List),
    Tab(Routes.GRADES, "成绩", Icons.Filled.Star),
    Tab(Routes.EXAMS, "考试", Icons.Filled.Info),
    Tab(Routes.SETTINGS, "设置", Icons.Filled.Settings),
)

/**
 * 根导航：五个 tab 在同一层，切换用 `popUpTo(start) + saveState` 保留各自状态；
 * 二级页（外观设置）压栈，返回键由 NavController 先关它——与旧版「先关二级页再退出」一致。
 */
@Composable
fun AppNavHost(
    state: TimetableUiState,
    onEvent: (TimetableEvent) -> Unit,
    onRelogin: () -> Unit,
    onOpenLegacy: () -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = TABS.any { it.route == currentRoute }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    TABS.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                if (currentRoute != tab.route) {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.TIMETABLE,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(Routes.TIMETABLE) {
                TimetableScreen(state = state, onEvent = onEvent, onRelogin = onRelogin)
            }
            composable(Routes.CLASSROOM) {
                PlaceholderScreen("空教室查询", "阶段 4 接教务查询接口后替换这里。")
            }
            composable(Routes.GRADES) {
                PlaceholderScreen("成绩", "阶段 2 迁完 GPA 计算、阶段 3 接上成绩库后替换这里。")
            }
            composable(Routes.EXAMS) {
                PlaceholderScreen("考试", "阶段 3 建考试表后替换这里，倒计时复用同一套自然日算法。")
            }
            composable(Routes.SETTINGS) {
                PlaceholderScreen(
                    title = "设置",
                    stageNote = "原生设置页在阶段 5 落地；现在可以先进外观页看主题三态。",
                    onOpenLegacy = onOpenLegacy,
                    actionLabel = "外观设置（预览 + 深色模式）",
                    onAction = { navController.navigate(Routes.APPEARANCE) },
                )
            }
            composable(Routes.APPEARANCE) {
                AppearanceScreen(
                    themeMode = state.themeMode,
                    onSelectTheme = { mode: ThemeMode -> onEvent(TimetableEvent.SetThemeMode(mode)) },
                )
            }
        }
    }
}

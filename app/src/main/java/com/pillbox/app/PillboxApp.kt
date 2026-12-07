package com.pillbox.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pillbox.app.navigation.PillboxBottomBar
import com.pillbox.app.navigation.PillboxTab
import com.pillbox.app.settings.SettingsScreen
import com.pillbox.core.data.storage.PillboxStorage
import com.pillbox.core.model.navigation.PillboxRoute
import com.pillbox.core.model.store.DataClearTarget
import com.pillbox.core.testing.InMemoryFocusModule
import com.pillbox.core.testing.InMemoryPeriodModule
import com.pillbox.core.testing.InMemoryPillboxModule
import com.pillbox.core.testing.SampleData
import com.pillbox.feature.focus.FocusScreen
import com.pillbox.feature.medbox.MedboxScreen
import com.pillbox.feature.period.PeriodScreen
import com.pillbox.feature.today.TodayScreen
import java.time.LocalDate

/**
 * App 骨架。
 *
 * 四个 Tab 由 [PillboxTab] 定义，页面内容在各 feature 模块内实现。
 * 路由名与跨模块约定 §4.1 一致；带日期的 `pillbox/date/...` 与
 * `period/date/...` 目的地由 #4 / #7 接入，本骨架尚未注册。
 *
 * 业务数据源目前仍是内存态合成数据；#4 / #7 / #8 接入
 * [PillboxStorage] 的 Store 后替换。此处已把真实存储接进设置页：
 * 清除数据会走库内事务并复位这些内存模块。
 */
@Composable
fun PillboxApp(storage: PillboxStorage) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val selectedTab = PillboxTab.entries.firstOrNull { tab ->
        currentDestination?.hierarchy?.any { tab.matches(it.route) } == true
    } ?: PillboxTab.TODAY

    // 骨架阶段的内存态数据源；接入真实持久化后替换。
    val clock = remember { SampleData.baseClock() }
    val pillbox = remember { InMemoryPillboxModule(clock = clock) }
    val period = remember { InMemoryPeriodModule(clock = clock) }
    val focus = remember { InMemoryFocusModule(clock = clock) }

    // 清除数据后让页面重新读取已复位的模块摘要。
    val dataGeneration = remember { mutableIntStateOf(0) }
    DisposableEffect(storage, pillbox, period, focus) {
        val targets = listOf(
            DataClearTarget { pillbox.onDataCleared() },
            DataClearTarget { period.onDataCleared() },
            DataClearTarget { focus.onDataCleared() },
            // 所有模块复位完成后统一触发一次重组。
            DataClearTarget { dataGeneration.intValue++ },
        )
        targets.forEach(storage.dataOwner::register)
        onDispose { targets.forEach(storage.dataOwner::unregister) }
    }

    val showBottomBar = currentDestination?.route != PillboxRoute.SETTINGS

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                PillboxBottomBar(
                    selectedTab = selectedTab,
                    onTabSelected = { tab ->
                        navController.navigate(tab.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = PillboxRoute.TODAY,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable(PillboxRoute.TODAY) {
                key(dataGeneration.intValue) {
                    TodayScreen(
                        pillbox = pillbox,
                        period = period,
                        focus = focus,
                        onOpenSettings = {
                            navController.navigate(PillboxRoute.SETTINGS) {
                                launchSingleTop = true
                            }
                        },
                    )
                }
            }
            composable(PillboxRoute.PILLBOX) {
                key(dataGeneration.intValue) {
                    val board = SampleData.boardA()
                    MedboxScreen(
                        board = board,
                        currentIndex = board.indexOf(SampleData.BASE_DATE) ?: 1,
                    )
                }
            }
            composable(PillboxRoute.PERIOD) {
                key(dataGeneration.intValue) {
                    PeriodScreen(
                        period = period,
                        today = clock.today(),
                    )
                }
            }
            composable(
                route = PillboxRoute.PERIOD_DATE,
                arguments = listOf(navArgument("date") { type = NavType.StringType }),
            ) { entry ->
                // 深链（通知或卡片）带来日期；格式不对时回到今天，不阻断页面。
                val initialDate = entry.arguments
                    ?.getString("date")
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    ?: clock.today()
                key(dataGeneration.intValue) {
                    PeriodScreen(
                        period = period,
                        today = clock.today(),
                        initialDate = initialDate,
                    )
                }
            }
            composable(PillboxRoute.FOCUS) {
                key(dataGeneration.intValue) {
                    val summary = focus.todaySummary()
                    FocusScreen(
                        sessions = focus.sessionsOn(SampleData.BASE_DATE),
                        totalSeconds = summary.totalSeconds,
                    )
                }
            }
            composable(PillboxRoute.SETTINGS) {
                SettingsScreen(
                    privacySettings = storage.privacySettings,
                    dataOwner = storage.dataOwner,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

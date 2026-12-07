package com.pillbox.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.pillbox.app.navigation.PillboxBottomBar
import com.pillbox.app.navigation.PillboxTab
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.navigation.PillboxRoute
import com.pillbox.core.testing.InMemoryFocusModule
import com.pillbox.core.testing.InMemoryPeriodModule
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
 * 路由名与跨模块约定 §4.1 一致。
 */
@Composable
fun PillboxApp(pillbox: PillboxService, medicationClock: Clock) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val selectedTab = PillboxTab.entries.firstOrNull { tab ->
        currentDestination?.hierarchy?.any {
            it.route == tab.route || (tab == PillboxTab.MEDBOX && it.route == PillboxRoute.PILLBOX_DATE)
        } == true
    } ?: PillboxTab.TODAY

    val today by observeLocalDate(medicationClock)
    // 经期与专注仍由骨架的合成数据驱动。
    val sampleClock = remember { SampleData.baseClock() }
    val period = remember { InMemoryPeriodModule(clock = sampleClock) }
    val focus = remember { InMemoryFocusModule(clock = sampleClock) }

    Scaffold(
        bottomBar = {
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
                val summary by remember(pillbox, today) { pillbox.observeSummary(today) }
                    .collectAsState(initial = pillbox.summaryOn(today))
                TodayScreen(
                    pillSummary = summary,
                    period = period,
                    focus = focus,
                )
            }
            composable(PillboxRoute.PILLBOX) {
                MedboxDestination(
                    pillbox, medicationClock, today, date = null,
                    onOpenDate = { navController.navigate(PillboxRoute.pillboxDate(it)) },
                    onOpenCurrentBoard = {},
                )
            }
            composable(PillboxRoute.PILLBOX_DATE, arguments = listOf(navArgument("date") { type = NavType.StringType })) { entry ->
                val date = entry.arguments?.getString("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                MedboxDestination(
                    pillbox, medicationClock, today, date,
                    onOpenDate = { navController.navigate(PillboxRoute.pillboxDate(it)) },
                    onOpenCurrentBoard = {
                        if (!navController.popBackStack(PillboxRoute.PILLBOX, inclusive = false)) {
                            navController.navigate(PillboxRoute.PILLBOX) { launchSingleTop = true }
                        }
                    },
                )
            }
            composable(PillboxRoute.PERIOD) {
                PeriodScreen(
                    periods = period.periodsOverlapping(
                        SampleData.BASE_DATE.minusDays(30),
                        SampleData.BASE_DATE.plusDays(30),
                    ),
                    month = SampleData.BASE_DATE,
                    today = sampleClock.today(),
                )
            }
            composable(PillboxRoute.FOCUS) {
                val summary = focus.todaySummary()
                FocusScreen(
                    sessions = focus.sessionsOn(SampleData.BASE_DATE),
                    totalSeconds = summary.totalSeconds,
                )
            }
        }
    }
}

@Composable
private fun MedboxDestination(
    pillbox: PillboxService,
    clock: Clock,
    today: LocalDate,
    date: LocalDate?,
    onOpenDate: (LocalDate) -> Unit,
    onOpenCurrentBoard: () -> Unit,
) {
    val view by remember(pillbox, date, today) { pillbox.observeBoard(date, today) }
        .collectAsState(initial = pillbox.boardView(date, today))
    MedboxScreen(view, pillbox, clock, today, date, onOpenDate, onOpenCurrentBoard)
}

@Composable
private fun observeLocalDate(clock: Clock): State<LocalDate> {
    val context = LocalContext.current
    return produceState(clock.today(), context, clock) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                value = clock.today()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_TICK)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        value = clock.today()
        awaitDispose { context.unregisterReceiver(receiver) }
    }
}

package com.pillbox.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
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
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.FocusModule
import com.pillbox.core.model.contract.PeriodModule
import com.pillbox.core.model.contract.PillboxModule
import com.pillbox.core.model.focus.FocusPreset
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.RunningState
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.navigation.PillboxRoute
import com.pillbox.core.model.reminder.ReminderControl
import com.pillbox.core.model.store.DataClearTarget
import com.pillbox.core.model.today.TodayOverview
import com.pillbox.core.testing.InMemoryPeriodModule
import com.pillbox.core.testing.SampleData
import com.pillbox.feature.focus.FocusScreen
import com.pillbox.feature.medbox.MedboxScreen
import com.pillbox.feature.period.PeriodScreen
import com.pillbox.feature.today.TodayScreen
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine

/**
 * App 骨架。
 *
 * 四个 Tab 由 [PillboxTab] 定义，页面内容在各 feature 模块内实现。
 * 路由名与跨模块约定 §4.1 一致；药盒的 `pillbox/date/...` 由 #4 接入。
 *
 * 药盒与专注使用真实模块；经期仍由骨架的合成数据驱动，
 * 待接入真实 Store 后替换。设置页的清数据会复位这些模块。
 */
@Composable
fun PillboxApp(
    storage: PillboxStorage,
    pillbox: PillboxService,
    focus: FocusService,
    medicationClock: Clock,
    reminder: ReminderControl? = null,
    pendingDate: LocalDate? = null,
    onDateHandled: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val selectedTab = PillboxTab.entries.firstOrNull { tab ->
        currentDestination?.hierarchy?.any { tab.matches(it.route) } == true
    } ?: PillboxTab.TODAY

    val today by observeLocalDate(medicationClock)
    // 经期仍由骨架的合成数据驱动，待接入真实 Store 后替换。
    val sampleClock = medicationClock
    val period = remember {
        InMemoryPeriodModule(
            clock = sampleClock,
            periods = listOf(SampleData.ongoingBleedingSince(sampleClock.today())),
            symptoms = listOf(SampleData.symptomOn(sampleClock.today())),
        )
    }

    // 清除数据后让页面重新读取已复位的模块摘要。
    val dataGeneration = remember { mutableIntStateOf(0) }
    DisposableEffect(storage, pillbox, period, focus, reminder) {
        val targets = listOf(
            DataClearTarget { pillbox.onDataCleared() },
            DataClearTarget { period.onDataCleared() },
            DataClearTarget { focus.onDataCleared() },
            // 清除后重新排期：没有药板时应当取消全部提醒。
            DataClearTarget { reminder?.refresh() },
            // 所有模块复位完成后统一触发一次重组。
            DataClearTarget { dataGeneration.intValue++ },
        )
        targets.forEach(storage.dataOwner::register)
        onDispose { targets.forEach(storage.dataOwner::unregister) }
    }

    // 通知点击：打开对应日期的服药页面。
    LaunchedEffect(pendingDate) {
        val date = pendingDate ?: return@LaunchedEffect
        navController.navigate(PillboxRoute.pillboxDate(date))
        onDateHandled()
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
                    TodayDestination(
                        pillbox = pillbox,
                        period = period,
                        focus = focus,
                        today = today,
                        onOpenMedbox = { navController.navigate(PillboxRoute.PILLBOX) { launchSingleTop = true } },
                        onOpenPeriod = { navController.navigate(PillboxRoute.PERIOD) { launchSingleTop = true } },
                        onOpenSymptom = { date ->
                            navController.navigate(PillboxRoute.periodDate(date)) { launchSingleTop = true }
                        },
                        onOpenFocus = { navController.navigate(PillboxRoute.FOCUS) { launchSingleTop = true } },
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
                    MedboxDestination(
                        pillbox, medicationClock, today, date = null,
                        onOpenDate = { navController.navigate(PillboxRoute.pillboxDate(it)) },
                        onOpenCurrentBoard = {},
                        reminder = reminder,
                    )
                }
            }
            composable(
                route = PillboxRoute.PILLBOX_DATE,
                arguments = listOf(navArgument("date") { type = NavType.StringType }),
            ) { entry ->
                val date = entry.arguments?.getString("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                key(dataGeneration.intValue) {
                    MedboxDestination(
                        pillbox, medicationClock, today, date,
                        onOpenDate = { navController.navigate(PillboxRoute.pillboxDate(it)) },
                        onOpenCurrentBoard = {
                            if (!navController.popBackStack(PillboxRoute.PILLBOX, inclusive = false)) {
                                navController.navigate(PillboxRoute.PILLBOX) { launchSingleTop = true }
                            }
                        },
                        reminder = reminder,
                    )
                }
            }
            composable(PillboxRoute.PERIOD) {
                key(dataGeneration.intValue) {
                    // 写入后让页面重新读取区间，避免显示旧数据。
                    val revision by remember(period) { period.version }.collectAsState(0)
                    PeriodScreen(
                        period = period,
                        today = sampleClock.today(),
                        externalRevision = revision,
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
                    ?: sampleClock.today()
                key(dataGeneration.intValue) {
                    val revision by remember(period) { period.version }.collectAsState(0)
                    PeriodScreen(
                        period = period,
                        today = sampleClock.today(),
                        initialDate = initialDate,
                        externalRevision = revision,
                    )
                }
            }
            composable(PillboxRoute.FOCUS) {
                key(dataGeneration.intValue) {
                    FocusDestination(focus, today)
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


@Composable
private fun FocusDestination(focus: FocusService, today: LocalDate) {
    var tick by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val sessions by remember(focus, today) { focus.observeSessionsOn(today) }
        .collectAsState(initial = focus.sessionsOn(today))
    val summary = remember(focus, today, tick, sessions) { focus.todaySummary() }

    // 只有运行中才每秒刷新累计秒数；暂停或空闲时不空转。
    LaunchedEffect(focus, summary.running?.id, summary.running?.state) {
        if (summary.running?.state == RunningState.RUNNING) {
            while (true) {
                delay(1_000)
                tick++
            }
        }
    }

    fun handle(result: WriteResult<*>) {
        errorMessage = (result as? WriteResult.Error)?.let { focusErrorMessage(it.reason) }
    }

    FocusScreen(
        summary = summary,
        sessions = sessions,
        today = today,
        onStart = { handle(focus.start(it)) },
        onPause = { handle(focus.pause()) },
        onResume = { handle(focus.resume()) },
        onFinish = { handle(focus.finish()) },
        onCancel = { handle(focus.cancel()) },
        errorMessage = errorMessage,
    )
}

/** 专注操作失败时的用户可读提示。 */
private fun focusErrorMessage(reason: WriteResult.Reason): String = when (reason) {
    WriteResult.Reason.WRITE_FAILED -> "存储尚未就绪，请稍后重试"
    WriteResult.Reason.NO_RUNNING_SESSION -> "当前没有进行中的专注"
    WriteResult.Reason.INVALID_DURATION -> "专注时长需要大于 0 分钟"
    else -> "操作失败，请重试"
}

/**
 * 今日页的装配。
 *
 * 今日页每次渲染都从三个模块读摘要，不缓存可变状态；
 * 三个模块的写入信号合并为一个刷新信号，
 * 任一模块写入后首页都回到同一份记录（约定 §3.1）。
 */
@Composable
private fun TodayDestination(
    pillbox: PillboxModule,
    period: PeriodModule,
    focus: FocusModule,
    today: LocalDate,
    onOpenMedbox: () -> Unit,
    onOpenPeriod: () -> Unit,
    onOpenSymptom: (LocalDate) -> Unit,
    onOpenFocus: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    // 三个模块的版本号合并：任一模块写入后重新读取摘要。
    val revision by remember(pillbox, period, focus) {
        combine(pillbox.version, period.version, focus.version) { p, s, f -> p + s + f }
    }.collectAsState(0)

    val overview = remember(revision, today) {
        TodayOverview.of(
            medication = pillbox.summaryOn(today),
            period = period.todaySummary(),
            focus = focus.todaySummary(),
            thumbnail = pillbox.thumbnail(today),
        )
    }

    TodayScreen(
        overview = overview,
        today = today,
        onMarkTaken = { pillbox.markTaken(today) },
        onUndo = { pillbox.undo(today) },
        onStartFocus = { focus.start(FocusPreset.QUICK_START_SECONDS) },
        onOpenMedbox = onOpenMedbox,
        onOpenPeriod = onOpenPeriod,
        onOpenSymptom = onOpenSymptom,
        onOpenFocus = onOpenFocus,
        onOpenSettings = onOpenSettings,
    )
}

@Composable
private fun MedboxDestination(
    pillbox: PillboxService,
    clock: Clock,
    today: LocalDate,
    date: LocalDate?,
    onOpenDate: (LocalDate) -> Unit,
    onOpenCurrentBoard: () -> Unit,
    reminder: ReminderControl?,
) {
    val view by remember(pillbox, date, today) { pillbox.observeBoard(date, today) }
        .collectAsState(initial = pillbox.boardView(date, today))
    MedboxScreen(view, pillbox, clock, today, date, onOpenDate, onOpenCurrentBoard, reminder = reminder)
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

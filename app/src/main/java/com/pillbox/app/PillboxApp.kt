package com.pillbox.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pillbox.app.navigation.PillboxBottomBar
import com.pillbox.app.navigation.PillboxTab
import com.pillbox.app.settings.SettingsScreen
import com.pillbox.app.settings.PrivacyControls
import com.pillbox.app.settings.BackupScreen
import com.pillbox.app.update.UpdateDialog
import com.pillbox.app.update.updateViewModel
import com.pillbox.core.data.storage.PillboxStorage
import com.pillbox.core.designsystem.component.PillboxFloatingBar
import com.pillbox.core.designsystem.component.PillboxPageBackground
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.PillboxModule
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.focus.FocusGoal
import com.pillbox.core.model.focus.FocusGoalStore
import com.pillbox.core.model.focus.FocusMonthlyStats
import com.pillbox.core.model.focus.FocusTagStore
import com.pillbox.core.model.focus.FocusWeeklyStats
import com.pillbox.core.model.focus.FocusPreset
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.focus.RunningState
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.navigation.PeriodSection
import com.pillbox.core.model.navigation.PillboxRoute
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.reminder.ReminderControl
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.store.DataClearScope
import com.pillbox.core.model.store.DataClearTarget
import com.pillbox.core.model.store.StorageState
import com.pillbox.core.model.today.TodayOverview
import com.pillbox.core.model.today.reviewDay
import com.pillbox.core.model.today.yesterdayReview
import com.pillbox.core.model.today.yesterdayTarget
import com.pillbox.feature.focus.DeleteSessionDialog
import com.pillbox.feature.focus.FocusScreen
import com.pillbox.feature.focus.rememberFocusReviewState
import com.pillbox.feature.focus.SessionEditorDialog
import com.pillbox.feature.medbox.BoardEditor
import com.pillbox.feature.medbox.MedboxScreen
import com.pillbox.feature.medbox.ReminderUiState
import com.pillbox.feature.medbox.rememberReminderUiState
import com.pillbox.feature.period.PeriodScreen
import com.pillbox.feature.today.TodayCard
import com.pillbox.feature.today.TodayCardSheet
import com.pillbox.feature.today.TodayScreen
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/**
 * App 骨架。
 *
 * 四个 Tab 由 [PillboxTab] 定义，页面内容在各 feature 模块内实现。
 * 路由名与跨模块约定 §4.1 一致。
 *
 * 药盒、经期与专注均使用真实模块；设置页的清数据会复位这些模块。
 */
@Composable
fun PillboxApp(
    storage: PillboxStorage,
    pillbox: PillboxService,
    period: PeriodService,
    focus: FocusService,
    medicationClock: Clock,
    reminder: ReminderControl? = null,
    pendingDate: LocalDate? = null,
    onDateHandled: () -> Unit = {},
    pendingFocus: Boolean = false,
    onFocusHandled: () -> Unit = {},
    onCountdownStarted: () -> Unit = {},
    alertSettings: @Composable () -> Unit = {},
    pendingRefill: Boolean = false,
    onRefillHandled: () -> Unit = {},
    refillPanel: (@Composable (PillBoard, () -> Unit) -> Unit)? = null,
    focusGoalStore: FocusGoalStore? = null,
    focusTagStore: FocusTagStore? = null,
) {
    val navController = rememberNavController()
    val reminderState = reminder?.let { rememberReminderUiState(it) }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val selectedTab = PillboxTab.entries.firstOrNull { tab ->
        currentDestination?.hierarchy?.any { tab.matches(it.route) } == true
    } ?: PillboxTab.TODAY

    val now by observeLocalTime(medicationClock)
    val today = now.toLocalDate()
    LaunchedEffect(pillbox, today) {
        pillbox.awaitLoaded()
        pillbox.rollContinuous()
    }

    // 全部页面共享前台计时；从锁屏或后台回来立即核对当前会话。
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(focus, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            focus.runForegroundTimer()
        }
    }

    // 清除数据后让页面重新读取已复位的模块摘要。
    val dataGeneration = remember { mutableIntStateOf(0) }
    val appContext = LocalContext.current.applicationContext
    val tagStore = focusTagStore ?: (appContext as PillboxApplication).focusTags
    val goalStore = focusGoalStore ?: (appContext as PillboxApplication).focusGoals
    val dailyGoal by goalStore.goal.collectAsState()
    val cardPreferences = remember(appContext) { TodayCardPreferences(appContext) }
    var cards by remember(cardPreferences) { mutableStateOf(cardPreferences.read()) }
    DisposableEffect(storage, pillbox, period, focus, reminder) {
        val owner = storage.dataOwner
        val refresh = DataClearTarget { dataGeneration.intValue++ }
        val targets = listOf(
            DataClearScope.MEDBOX to DataClearTarget { pillbox.onDataCleared() },
            DataClearScope.PERIOD to DataClearTarget { period.onDataCleared() },
            DataClearScope.FOCUS to DataClearTarget { focus.onDataCleared() },
            DataClearScope.MEDBOX to DataClearTarget { reminder?.refresh() },
            DataClearScope.ALL to DataClearTarget { cards = TodayCard.entries },
            DataClearScope.MEDBOX to refresh,
            DataClearScope.PERIOD to refresh,
            DataClearScope.FOCUS to refresh,
        )
        targets.forEach { (scope, target) -> owner.register(scope, target) }
        onDispose { targets.forEach { (_, target) -> owner.unregister(target) } }
    }

    // 通知点击：打开对应日期的服药页面。
    LaunchedEffect(pendingDate) {
        val date = pendingDate ?: return@LaunchedEffect
        // 冷启动时 Scaffold 尚未布局，等 NavHost 安装导航图后再处理通知。
        navController.currentBackStackEntryFlow.first()
        navController.navigate(PillboxRoute.pillboxDate(date))
        onDateHandled()
    }

    LaunchedEffect(pendingFocus) {
        if (!pendingFocus) return@LaunchedEffect
        navController.currentBackStackEntryFlow.first()
        navController.navigate(PillboxRoute.FOCUS) {
            popUpTo(navController.graph.findStartDestination().id)
            launchSingleTop = true
        }
        onFocusHandled()
    }

    val updates = updateViewModel()
    var refillId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingRefill) {
        if (!pendingRefill) return@LaunchedEffect
        navController.currentBackStackEntryFlow.first()
        pillbox.awaitLoaded()
        navController.navigate(PillboxRoute.PILLBOX) { launchSingleTop = true }
        refillId = pillbox.boardView(null).board?.id
        onRefillHandled()
    }
    if (refillId != null && refillPanel != null) {
        val current by remember(pillbox, today) { pillbox.observeBoard(null, today) }
            .collectAsState(initial = pillbox.boardView(null, today))
        val board = current.board
        if (board != null && board.id == refillId && board.lastPlannedDate == null && board.endDate >= today) {
            refillPanel(board) { refillId = null }
        } else {
            LaunchedEffect(board) { refillId = null }
        }
    }
    val openRefill: ((String) -> Unit)? = if (refillPanel == null) null else { id -> refillId = id }
    if (updates != null) {
        UpdateDialog(
            model = updates,
            allowPrompt = currentDestination?.route == PillboxRoute.TODAY && pendingDate == null && !pendingFocus && !pendingRefill,
        )
    }

    val showBottomBar = currentDestination?.route != PillboxRoute.SETTINGS

    fun NavGraphBuilder.tabPage(
        route: String,
        arguments: List<NamedNavArgument> = emptyList(),
        content: @Composable (NavBackStackEntry) -> Unit,
    ) {
        composable(
            route = route,
            arguments = arguments,
            enterTransition = {
                if (isTabSwitch(initialState.destination.route, route)) EnterTransition.None else null
            },
            exitTransition = {
                if (isTabSwitch(route, targetState.destination.route)) ExitTransition.None else null
            },
        ) { entry ->
            // NavHost 在零时长转场也会短暂保留两页。等新页进入布局后再隐藏旧页，避免重影和空帧。
            Box(Modifier.fillMaxSize().layout { measurable, constraints ->
                val page = measurable.measure(constraints)
                layout(page.width, page.height) {
                    if (transition.targetState != EnterExitState.PostExit ||
                        !isTabSwitch(route, backStackEntry?.destination?.route)
                    ) {
                        page.place(0, 0)
                    }
                }
            }) {
                content(entry)
            }
        }
    }

    PillboxPageBackground(
        focus = selectedTab == PillboxTab.FOCUS && showBottomBar,
        journal = currentDestination?.route == PillboxRoute.TODAY ||
            PillboxTab.MEDBOX.matches(currentDestination?.route) || PillboxTab.PERIOD.matches(currentDestination?.route),
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                if (showBottomBar) {
                    PillboxFloatingBar {
                        PillboxBottomBar(
                            selectedTab = selectedTab,
                            onTabSelected = { tab ->
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    // 通知直达日期页时，恢复起点的栈会把刚弹出的日期页重新打开。
                                    restoreState = tab != PillboxTab.TODAY
                                }
                            },
                        )
                    }
                }
            },
        ) { innerPadding ->
            Column(Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) {
                val storageState by focus.storageState.collectAsState()
                val focusReady = storageState != FocusStorageState.LOADING &&
                    storageState != FocusStorageState.LOAD_FAILED
                val pillState by pillbox.storageState.collectAsState()
                val periodState by period.storageState.collectAsState()
                val route = currentDestination?.route
                val home = route == PillboxRoute.TODAY
                // 多个模块同时失败时仍保留页面操作空间，重试按钮分别指向各自的队列。
                if (!home || LocalAppPrivacy.current?.hideToday != true) Column(
                    Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()),
                ) {
                    if (home || PillboxTab.MEDBOX.matches(route) || pillState == StorageState.CLEAR_FAILED ||
                        (PillboxTab.PERIOD.matches(route) && !pillState.isLoaded)
                    ) {
                        HealthStorageNotice("药盒", pillState, pillbox::retryStorage)
                    }
                    if (home || PillboxTab.PERIOD.matches(route) || periodState == StorageState.CLEAR_FAILED) {
                        HealthStorageNotice("经期", periodState, period::retryStorage)
                    }
                    if (home || route == PillboxRoute.FOCUS || storageState == FocusStorageState.CLEAR_FAILED) {
                        FocusStorageNotice(storageState, focus::retryStorage)
                    }
                }
                NavHost(
                    navController = navController,
                    startDestination = PillboxRoute.TODAY,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    tabPage(PillboxRoute.TODAY) { entry ->
                        key(dataGeneration.intValue) {
                            var creating by rememberSaveable { mutableStateOf(false) }
                            if (creating && pillState.isLoaded) {
                                BoardEditor(null, today, pillbox, onClose = { creating = false }, onSaved = { creating = false })
                            }
                            TodayDestination(
                                visibleCards = cards,
                                dailyGoal = dailyGoal,
                                onCountdownStarted = onCountdownStarted,
                                onCreateBoard = { creating = true },
                                clock = medicationClock,
                                pillbox = pillbox,
                                period = period,
                                focus = focus,
                                focusReady = focusReady,
                                pillState = pillState,
                                periodReady = periodState.isLoaded,
                                today = today,
                                reminderWarning = reminderState?.warning,
                                nextReminder = reminder?.scheduledPlan?.collectAsState()?.value
                                    ?.takeIf { pillState == StorageState.SAVED }
                                    ?.nextDate(now),
                                onOpenReminder = {
                                    if (navController.currentBackStackEntry == entry) {
                                        navController.navigate(PillboxRoute.PILLBOX)
                                        navController.currentBackStackEntry?.savedStateHandle?.set(OPEN_REMINDER, true)
                                    }
                                },
                                onOpenMedbox = { navController.navigate(PillboxRoute.PILLBOX) { launchSingleTop = true } },
                                onOpenPillDate = { date ->
                                    // 转场期间旧页面仍可能收到点击，只允许当前的今日页发起跳转。
                                    if (navController.currentBackStackEntry == entry) {
                                        navController.navigate(PillboxRoute.pillboxDate(date))
                                    }
                                },
                                onOpenPeriod = { navController.navigate(PillboxRoute.PERIOD) { launchSingleTop = true } },
                                onQuickPeriod = { date, section ->
                                    if (navController.currentBackStackEntry == entry) {
                                        navController.navigate(PillboxRoute.periodDate(date, section)) { launchSingleTop = true }
                                    }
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
                    tabPage(PillboxRoute.PILLBOX) { entry ->
                        val openReminder by entry.savedStateHandle.getStateFlow(OPEN_REMINDER, false).collectAsState()
                        key(dataGeneration.intValue) {
                            if (pillState.isLoaded) MedboxDestination(
                                pillbox, medicationClock, today, date = null,
                                onOpenRefill = openRefill,
                                onOpenDate = { navController.navigate(PillboxRoute.pillboxDate(it)) },
                                onOpenCurrentBoard = {},
                                openReminder = openReminder,
                                onReminderOpened = { entry.savedStateHandle[OPEN_REMINDER] = false },
                                reminder = reminderState,
                            )
                        }
                    }
                    tabPage(
                        route = PillboxRoute.PILLBOX_DATE,
                        arguments = listOf(navArgument("date") { type = NavType.StringType }),
                    ) { entry ->
                        val date = entry.arguments?.getString("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                        key(dataGeneration.intValue) {
                            if (pillState.isLoaded) MedboxDestination(
                                pillbox, medicationClock, today, date,
                                onOpenRefill = openRefill,
                                onOpenDate = { navController.navigate(PillboxRoute.pillboxDate(it)) },
                                onOpenCurrentBoard = {
                                    if (!navController.popBackStack(PillboxRoute.PILLBOX, inclusive = false)) {
                                        navController.navigate(PillboxRoute.PILLBOX) { launchSingleTop = true }
                                    }
                                },
                                reminder = reminderState,
                            )
                        }
                    }
                    tabPage(PillboxRoute.PERIOD) {
                        key(dataGeneration.intValue) {
                            if (periodState.isLoaded) PeriodScreen(
                                period = period,
                                today = today,
                            )
                        }
                    }
                    tabPage(
                        route = PillboxRoute.PERIOD_DATE,
                        arguments = listOf(
                            navArgument("date") { type = NavType.StringType },
                            navArgument("section") { defaultValue = PeriodSection.CALENDAR.name },
                        ),
                    ) { entry ->
                        // 深链（通知或卡片）带来日期；格式不对时回到今天，不阻断页面。
                        val initialDate = entry.arguments
                            ?.getString("date")
                            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                            ?: today
                        key(dataGeneration.intValue) {
                            if (periodState.isLoaded) PeriodScreen(
                                period = period,
                                today = today,
                                initialDate = initialDate,
                                initialSection = PeriodSection.entries.firstOrNull {
                                    it.name == entry.arguments?.getString("section")
                                } ?: PeriodSection.CALENDAR,
                                onCloseSymptomEntry = {
                                    if (navController.currentBackStackEntry == entry) navController.popBackStack()
                                },
                            )
                        }
                    }
                    tabPage(PillboxRoute.FOCUS) {
                        key(dataGeneration.intValue) {
                            if (focusReady) FocusDestination(
                                focus, today, onCountdownStarted, alertSettings, dailyGoal, goalStore::save, tagStore,
                            )
                        }
                    }
                    composable(PillboxRoute.SETTINGS) {
                        var editingCards by remember { mutableStateOf(false) }
                        var editingPrivacy by remember { mutableStateOf(false) }
                        val privacy = LocalAppPrivacy.current
                        if (editingPrivacy && privacy != null) {
                            PrivacyControls(
                                locked = privacy.locked,
                                hideRecents = privacy.hideRecents,
                                hideToday = privacy.hideToday,
                                canLock = privacy.canLock,
                                busy = privacy.busy,
                                error = privacy.error,
                                onLock = privacy.onLock,
                                onRecents = privacy.onRecents,
                                onToday = privacy.onToday,
                                onBack = { editingPrivacy = false },
                            )
                            return@composable
                        }
                        var backup by rememberSaveable { mutableStateOf(false) }
                        if (backup) {
                            BackupScreen(
                                onBack = { backup = false },
                                onRestored = {
                                    cards = cardPreferences.read()
                                    dataGeneration.intValue++
                                },
                            )
                            return@composable
                        }
                        SettingsScreen(
                            onPrivacy = privacy?.let { { editingPrivacy = true } },
                            onBackup = { backup = true },
                            onOrganizeCards = { editingCards = true },
                            privacySettings = storage.privacySettings,
                            onCheckUpdates = updates?.let { it::checkManually },
                            dataOwner = storage.dataOwner,
                            loadClearCounts = storage::clearCounts,
                            awaitClear = { scope ->
                                val pillsSaved = !scope.includes(DataClearScope.MEDBOX) ||
                                    pillbox.storageState.first { it != StorageState.PENDING } == StorageState.SAVED
                                val periodSaved = !scope.includes(DataClearScope.PERIOD) ||
                                    period.storageState.first { it != StorageState.PENDING } == StorageState.SAVED
                                val focusSaved = !scope.includes(DataClearScope.FOCUS) ||
                                    focus.storageState.first { it != FocusStorageState.PENDING } == FocusStorageState.SAVED
                                pillsSaved && periodSaved && focusSaved
                            },
                            onBack = { navController.popBackStack() },
                        )
                        if (editingCards) {
                            TodayCardSheet(
                                initial = cards,
                                onSave = { next ->
                                    val saved = cardPreferences.save(next)
                                    if (saved) cards = next
                                    saved
                                },
                                onDismiss = { editingCards = false },
                            )
                        }
                    }
                }
            }
        }
    }
}


private fun isTabSwitch(from: String?, to: String?): Boolean {
    val current = PillboxTab.entries.firstOrNull { it.matches(from) } ?: return false
    return PillboxTab.entries.any { it != current && it.matches(to) }
}

@Composable
private fun FocusDestination(
    focus: FocusService,
    today: LocalDate,
    onCountdownStarted: () -> Unit,
    alertSettings: @Composable () -> Unit,
    dailyGoal: FocusGoal,
    onSaveGoal: suspend (FocusGoal) -> Boolean,
    tagStore: FocusTagStore,
) {
    val tags by tagStore.tags.collectAsState()
    LaunchedEffect(tagStore) { if (tagStore is RoomFocusTags) tagStore.reload() }
    var selectedTag by rememberSaveable { mutableStateOf<String?>(null) }
    val tagFilter = selectedTag?.takeIf { id -> id.isEmpty() || tags.any { it.id == id } }
    var tick by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val review = rememberFocusReviewState(today)
    var editing by remember { mutableStateOf<FocusSession?>(null) }
    var deleting by remember { mutableStateOf<FocusSession?>(null) }

    // 统一跟随会话快照刷新。切换日期时立即读取对应明细，计时每秒跳动时不重算历史。
    val revision by focus.version.collectAsState(0)
    val summary = remember(focus, today, tick, revision) { focus.todaySummary() }
    val sessions = remember(focus, today, revision) { focus.sessionsOn(today) }
    val records = remember(focus, revision, tags, tagFilter) { focus.reviewSessions(tags, tagFilter) }
    val week = remember(records, review.weekStart) { FocusWeeklyStats.summarize(records, review.weekStart) }
    val month = remember(records, review.month) { FocusMonthlyStats.summarize(records, review.month) }
    val historyDates = remember(records) { records.map { it.date }.distinct().sortedDescending() }
    val historyDate = review.selectedDate(historyDates)
    val historySessions = remember(records, historyDate) {
        records.filter { it.date == historyDate }.sortedBy { it.startedAt }
    }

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

    val breaks = focus.breaks
    FocusScreen(
        breakState = breaks?.state?.collectAsState()?.value,
        breakSaveFailed = breaks?.saveFailed?.collectAsState()?.value == true,
        onBreakAction = { id, action -> breaks != null && action.dispatch(breaks, id) },
        alertSettings = alertSettings,
        dailyGoal = dailyGoal,
        onSaveGoal = onSaveGoal,
        summary = summary,
        sessions = sessions,
        today = today,
        week = week,
        review = review,
        month = month,
        historyDates = historyDates,
        historyDate = historyDate,
        historySessions = historySessions,
        tags = tags,
        tagStore = tagStore,
        tagFilter = tagFilter,
        onTagFilter = { selectedTag = it },
        onStart = { seconds, tagId ->
            val result = if (seconds == null) focus.startFree(tagId) else focus.start(seconds, tagId)
            handle(result)
            if (seconds != null && result is WriteResult.Ok) onCountdownStarted()
            result is WriteResult.Ok
        },
        onPause = { handle(focus.pause(it)) },
        onResume = { handle(focus.resume(it)) },
        onFinish = { handle(focus.finish(it)) },
        onCancel = { handle(focus.cancel(it)) },
        onAddManual = { requestId, date, minutes, tagId ->
            val result = focus.addManual(requestId, date, minutes, tagId)
            errorMessage = null
            (result as? WriteResult.Error)?.let { focusErrorMessage(it.reason) }
        },
        onEditSession = { editing = it },
        onDeleteSession = { deleting = it },
        errorMessage = errorMessage,
    )

    editing?.let { session ->
        SessionEditorDialog(
            session = session,
            tags = tags,
            tagStore = tagStore,
            maxDate = today,
            onClose = { editing = null },
            onSave = { edit ->
                editing = null
                handle(focus.updateSession(edit))
            },
        )
    }
    deleting?.let { session ->
        DeleteSessionDialog(
            session = session,
            onClose = { deleting = null },
            onConfirm = { handle(focus.deleteSession(session.id)) },
        )
    }
}

/** 专注操作失败时的用户可读提示。 */
private fun focusErrorMessage(reason: WriteResult.Reason): String = when (reason) {
    WriteResult.Reason.WRITE_FAILED -> "存储尚未就绪，请稍后重试"
    WriteResult.Reason.NO_RUNNING_SESSION -> "当前没有进行中的专注"
    WriteResult.Reason.INVALID_DURATION -> "专注时长需要大于 0 分钟"
    WriteResult.Reason.SESSION_NOT_FOUND -> "这段会话已不存在"
    WriteResult.Reason.SESSION_RUNNING -> "这段会话还在进行中，先结束或取消"
    WriteResult.Reason.SESSION_NOT_EDITABLE -> "已取消的会话不能更正，可以直接删除"
    WriteResult.Reason.FUTURE_SESSION -> "归属日期不能晚于今天"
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
    visibleCards: List<TodayCard>,
    dailyGoal: FocusGoal,
    onCountdownStarted: () -> Unit,
    onCreateBoard: () -> Unit,
    clock: Clock,
    pillbox: PillboxModule,
    period: PeriodService,
    focus: FocusService,
    focusReady: Boolean,
    pillState: StorageState,
    periodReady: Boolean,
    today: LocalDate,
    reminderWarning: String?,
    nextReminder: LocalDate?,
    onOpenReminder: () -> Unit,
    onOpenMedbox: () -> Unit,
    onOpenPillDate: (LocalDate) -> Unit,
    onOpenPeriod: () -> Unit,
    onQuickPeriod: (LocalDate, PeriodSection) -> Unit,
    onOpenFocus: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    // 三个模块的版本号合并：任一模块写入后重新读取摘要。
    val revision by remember(pillbox, period, focus) {
        combine(pillbox.version, period.version, focus.version) { p, s, f -> p + s + f }
    }.collectAsState(0)

    val context = LocalContext.current.applicationContext
    val preferences = remember(context) { context.getSharedPreferences(YESTERDAY_PREFS, 0) }
    var ignoredKey by remember(preferences, today) { mutableStateOf(preferences.getString("ignored", null)) }
    val overview = remember(revision, today, focusReady, pillState, periodReady, ignoredKey) {
        TodayOverview.of(
            medication = pillbox.summaryOn(today),
            period = period.todaySummary(),
            focus = focus.todaySummary(),
            thumbnail = pillbox.thumbnail(today),
            // 自动结算也发出写入信号，今日页留在前台即可更新日、周统计。
            focusWeek = focus.weekSummary(today),
            yesterdayReview = pillbox.yesterdayReview(today, ignoredKey),
        )
    }

    var medicationError by remember(today, overview.medication) { mutableStateOf<String?>(null) }
    fun saveMedication(write: () -> WriteResult<*>) {
        medicationError = when {
            clock.today() != today -> "日期已变化，请核对今天的药板后再记录。"
            write() is WriteResult.Error -> "记录未更新，请查看药盒后重试。"
            else -> null
        }
    }

    TodayScreen(
        hideToday = LocalAppPrivacy.current?.hideToday == true,
        dailyGoal = dailyGoal,
        visibleCards = visibleCards,
        review = remember(revision, today, pillState, periodReady, focusReady, pillbox, period, focus) {
            { date: LocalDate -> reviewDay(date, pillbox, period, focus, today) }
        },
        onCreateBoard = onCreateBoard,
        medicationError = medicationError,
        overview = overview,
        today = today,
        onMarkTaken = { saveMedication { pillbox.markTaken(today) } },
        onUndo = { saveMedication { pillbox.undo(today) } },
        focusReady = focusReady,
        pillReady = pillState.isLoaded,
        periodReady = periodReady,
        onStartFocus = {
            if (focus.breaks?.state?.value != null ||
                focus.start(FocusPreset.QUICK_START_SECONDS) is WriteResult.Error
            ) onOpenFocus()
            else onCountdownStarted()
        },
        reminderWarning = reminderWarning,
        nextReminder = nextReminder,
        onOpenReminder = onOpenReminder,
        onOpenMedbox = onOpenMedbox,
        onOpenPillDate = onOpenPillDate,
        onViewYesterday = { prompt ->
            pillbox.yesterdayTarget(prompt, clock.today(), ignoredKey)?.let(onOpenPillDate)
        },
        onIgnoreYesterday = { prompt ->
            if (pillbox.yesterdayTarget(prompt, clock.today(), ignoredKey) != null) {
                preferences.edit().putString("ignored", prompt.ignoreKey).apply()
                ignoredKey = prompt.ignoreKey
            }
        },
        onOpenPeriod = onOpenPeriod,
        onQuickPeriod = onQuickPeriod,
        onOpenFocus = onOpenFocus,
        onOpenSettings = onOpenSettings,
    )
}

private const val OPEN_REMINDER = "openReminder"

@Composable
private fun MedboxDestination(
    pillbox: PillboxService,
    clock: Clock,
    today: LocalDate,
    date: LocalDate?,
    onOpenDate: (LocalDate) -> Unit,
    onOpenCurrentBoard: () -> Unit,
    reminder: ReminderUiState?,
    openReminder: Boolean = false,
    onOpenRefill: ((String) -> Unit)? = null,
    onReminderOpened: () -> Unit = {},
) {
    val view by remember(pillbox, date, today) { pillbox.observeBoard(date, today) }
        .collectAsState(initial = pillbox.boardView(date, today))
    MedboxScreen(
        view, pillbox, clock, today, date, onOpenDate, onOpenCurrentBoard,
        reminder = reminder, openReminder = openReminder, onReminderOpened = onReminderOpened,
        onOpenRefill = onOpenRefill,
    )
}

@Composable
private fun observeLocalTime(clock: Clock): State<ZonedDateTime> {
    fun now() = clock.now().atZone(clock.zone())
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(now(), context, clock, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) value = now()
        }
        lifecycle.addObserver(observer)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                value = now()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_TICK)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        value = now()
        awaitDispose {
            lifecycle.removeObserver(observer)
            context.unregisterReceiver(receiver)
        }
    }
}

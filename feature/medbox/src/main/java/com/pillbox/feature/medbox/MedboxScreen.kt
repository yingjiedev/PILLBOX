package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.pillboxPageScroll
import com.pillbox.core.designsystem.component.PageHeaderTopInset
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.calendarPageInset
import com.pillbox.core.designsystem.component.PillboxPageHeader
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.component.ReminderActionButton
import com.pillbox.core.designsystem.component.ReminderBell
import com.pillbox.core.designsystem.component.ReminderSettingsSheet
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.healthui.HealthKnowledgeEntry
import com.pillbox.core.model.health.HealthTopic
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.medbox.MedicationGuidance
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.medbox.PillSlot
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.medbox.PillboxView
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.store.StorageState
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

internal const val MEDICATION_GUIDANCE = MedicationGuidance.TEXT

@Composable
fun MedboxScreen(
    view: PillboxView,
    module: PillboxService,
    clock: Clock,
    today: LocalDate,
    requestedDate: LocalDate?,
    onOpenDate: (LocalDate) -> Unit,
    onOpenCurrentBoard: () -> Unit,
    modifier: Modifier = Modifier,
    reminder: ReminderUiState? = null,
    openReminder: Boolean = false,
    onReminderOpened: () -> Unit = {},
    onOpenRefill: ((String) -> Unit)? = null,
) {
    val board = view.board
    var selectedDate by rememberSaveable(requestedDate) {
        mutableStateOf(requestedDate?.takeIf { view.hasRequestedDate }?.toString())
    }
    var showBoardEditor by rememberSaveable { mutableStateOf(false) }
    var endingBoard by rememberSaveable { mutableStateOf<String?>(null) }
    var continuityBoard by rememberSaveable { mutableStateOf<String?>(null) }
    var continuityError by remember(board?.id) { mutableStateOf<String?>(null) }
    var showReminderSheet by rememberSaveable { mutableStateOf(false) }
    val reminderBell: (@Composable () -> Unit)? = if (reminder == null) null else {
        {
            val time = view.reminderSettings.time?.format(clockFormat)
            val active = board != null && view.reminderSettings.enabled && time != null
            val warning = reminder.warning?.takeIf { active }
            ReminderBell(
                description = "设置服药提醒",
                active = active,
                status = when {
                    board == null -> "请先建立药板"
                    time == null -> "未设置提醒"
                    !active -> "提醒已关闭，$time"
                    warning != null -> "提醒已开启，$time，$warning"
                    else -> "提醒已开启，$time"
                },
                onClick = { showReminderSheet = true },
            )
        }
    }
    var showGuidance by remember { mutableStateOf(false) }
    var calendarExpanded by rememberSaveable { mutableStateOf(false) }
    var correctingBoard by rememberSaveable { mutableStateOf<String?>(null) }
    val calendarPanel = remember { BringIntoViewRequester() }
    val calendarFocus = remember { FocusRequester() }
    val reminderPanel = remember { BringIntoViewRequester() }
    val reminderFocus = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    suspend fun showReminder() {
        reminderPanel.bringIntoView()
        if (inputMode.inputMode == InputMode.Keyboard) reminderFocus.requestFocus()
    }

    LaunchedEffect(openReminder, reminder, board != null) {
        if (openReminder && reminder != null && board != null) {
            // 跨页直达时先等卡片完成首次布局，避免定位请求被未挂载的节点忽略。
            withFrameNanos { }
            showReminder()
            onReminderOpened()
        }
    }

    var monthKey by rememberSaveable(requestedDate) {
        mutableStateOf(requestedDate?.let { YearMonth.from(it).toString() })
    }
    // 未手动翻月时，月历里的旧板日期仍需在跨月后留在回顾中，直到关闭编辑器。
    val boardSlot = view.slots.firstOrNull { it.date.toString() == selectedDate }
        ?: view.todaySlot?.takeIf { it.date.toString() == selectedDate }
    val month = monthKey?.let(YearMonth::parse)
        ?: selectedDate?.takeIf { boardSlot == null }?.let { YearMonth.from(LocalDate.parse(it)) }
        ?: YearMonth.from(today)
    val review = key(module, month, today) {
        val flow = remember { module.observeMonthReview(month, today) }
        flow.collectAsState(initial = remember { module.monthReview(month, today) }).value
    }

    fun showCalendar() {
        calendarExpanded = true
        scope.launch {
            withFrameNanos { }
            calendarPanel.bringIntoView()
            if (inputMode.inputMode == InputMode.Keyboard) calendarFocus.requestFocus()
        }
    }

    val selectedSlot = boardSlot
        ?: review.slots.firstOrNull { it.date.toString() == selectedDate }

    // 日期直达弹窗接管触摸前，连点的第二次可能落到下层药板。关闭前锁定原计划日。
    fun selectDate(date: LocalDate) {
        // 点击时读取最新选择。补记会使日历重组，此时捕获的 selectedSlot 在弹窗关闭后可能过期。
        if (selectedDate == null) selectedDate = date.toString()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .pillboxPageScroll(scrollState)
            .padding(horizontal = calendarPageInset())
            .padding(top = PageHeaderTopInset, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (board == null) {
            PillboxPageHeader(
                title = "药盒", modifier = Modifier.padding(start = 8.dp),
                subtitle = "先建立药板，再逐日记录服药", titleAction = reminderBell,
            )
        } else {
            MedboxHeader(
                today = today,
                titleAction = reminderBell,
                onCalendar = ::showCalendar,
                onNext = if (view.canStartNextBoard) ({ showBoardEditor = true }) else null,
            )
        }

        if (requestedDate != null && !view.hasRequestedDate) {
            Text(
                text = "$requestedDate 没有服药计划",
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
        }

        if (board == null) {
            PillboxCard {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = "还没有设置药板",
                        style = MaterialTheme.typography.titleLarge,
                        color = PillboxColor.OnSurface,
                    )
                    Text(
                        text = "建立药板后，这里会按 28 粒显示每一粒的日期与记录状态。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                    PillboxPrimaryButton(
                        text = "建立药板",
                        onClick = { showBoardEditor = true },
                    )
                }
            }
            HealthKnowledgeEntry(HealthTopic.MEDICATION, today)
        } else {
            if (!view.isCurrent) {
                TextButton(onClick = onOpenCurrentBoard, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("返回当前药板")
                }
            }
            BoardOverview(
                view = view,
                today = today,
                onOpenDate = ::selectDate,
                onShowRecords = ::showCalendar,
                onReminder = if (reminder == null) null else ({ scope.launch { showReminder() } }),
                reminderState = reminder,
                onMark = if (selectedSlot != null) null else { slot ->
                    if (slot.date != clock.today()) "日期已变化，请核对今天的药板后再记录。"
                    else module.markTaken(slot.boardId, slot.date, slot.dayRecord).recordErrorText()
                },
            )

            if (view.isCurrent && board.lastPlannedDate != null) {
                Text(
                    "记录至 ${board.endDate.recordLabel(today)} · 此后不再提醒本板",
                    Modifier.padding(horizontal = 8.dp),
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
            if (view.isCurrent && board.lastPlannedDate == null) {
                TextButton(
                    onClick = { correctingBoard = board.id },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("更正药板") }
            }

            if (view.canStartNextBoard) {
                PillboxPrimaryButton(
                    text = "确认下一板",
                    onClick = { showBoardEditor = true },
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }

            HealthKnowledgeEntry(HealthTopic.MEDICATION, today)

            BoardStatsCard(
                slots = view.slots,
                settings = view.reminderSettings,
                onShowGuidance = { showGuidance = true },
            )
            if (view.isCurrent && board.lastPlannedDate == null && board.endDate >= today) {
                if (onOpenRefill != null) {
                    TextButton(
                        onClick = { onOpenRefill(board.id) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("备药提醒") }
                }
                TextButton(
                    onClick = {
                        continuityError = null
                        continuityBoard = board.id
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(if (view.continuous) "自动接续下一板 · 已开启" else "自动接续下一板 · 已关闭") }
                TextButton(
                    onClick = { endingBoard = board.id },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("结束记录计划") }
            }

            PillMonthCard(
                review = review,
                onMonth = { monthKey = it?.toString() },
                onSelect = ::selectDate,
                expanded = calendarExpanded,
                onExpand = { calendarExpanded = it },
                modifier = Modifier.bringIntoViewRequester(calendarPanel).focusRequester(calendarFocus),
            )

            if (view.history.any { it.id != board.id }) {
                val historyBoards = view.history.filterNot { it.id == board.id }
                PillboxCard {
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "历史药板",
                            style = MaterialTheme.typography.titleMedium,
                            color = PillboxColor.OnSurface,
                        )
                        historyBoards.forEach { historyBoard ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .clickable { onOpenDate(historyBoard.startDate) }
                                    .padding(horizontal = 4.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${historyBoard.startDate} 至 ${historyBoard.endDate}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = PillboxColor.OnSurface,
                                )
                                Text(
                                    text = "查看",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PillboxColor.Accent,
                                )
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = MEDICATION_GUIDANCE,
            style = MaterialTheme.typography.bodySmall,
            color = PillboxColor.OnSurfaceMuted,
        )

        // 没有药板时提醒不会有任何排期，先让用户建立药板再设置提醒。
        if (board != null && !showReminderSheet) {
            reminder?.let {
                ReminderCard(
                    state = it,
                    settings = view.reminderSettings,
                    revealSettings = { reminderPanel.bringIntoView() },
                    modifier = Modifier.bringIntoViewRequester(reminderPanel).focusRequester(reminderFocus),
                )
            }
        }
    }

    if (board != null && board.id == continuityBoard && view.isCurrent && board.lastPlannedDate == null) {
        ContinuousBoardSheet(
            board = board, enabled = view.continuous, error = continuityError,
            onEnabledChange = { continuityError = module.setContinuous(board.id, it).errorText() },
            onDismiss = { continuityBoard = null },
        )
    }
    if (board != null && board.id == endingBoard && view.isCurrent && board.lastPlannedDate == null) {
        EndPlanScreen(board, today, module, reminder, onDismiss = { endingBoard = null }) {
            endingBoard = null
            selectedDate = null
            scope.launch { scrollState.scrollTo(0) }
        }
    }

    if (board != null && board.id == correctingBoard && view.isCurrent && board.lastPlannedDate == null) {
        BoardCorrectionScreen(board, today, module, onDismiss = { correctingBoard = null }) {
            correctingBoard = null
            selectedDate = null
            monthKey = null
            if (requestedDate != null) onOpenCurrentBoard() else scope.launch { scrollState.scrollTo(0) }
        }
    }

    if (showReminderSheet && reminder != null && !showBoardEditor) {
        ReminderSettingsSheet(title = "服药提醒", onDismiss = { showReminderSheet = false }) {
            if (board == null) {
                Text("建立药板后，就能设置每日提醒。", color = PillboxColor.OnSurfaceVariant)
                ReminderActionButton("去建立药板") { showBoardEditor = true }
            } else {
                ReminderFields(reminder, view.reminderSettings)
            }
        }
    }

    if (showBoardEditor) {
        BoardEditor(
            previous = board,
            today = today,
            module = module,
            onClose = { showBoardEditor = false },
            onSaved = {
                showBoardEditor = false
                selectedDate = null
                if (requestedDate != null) {
                    onOpenCurrentBoard()
                } else {
                    // 新板建立后重新露出进度和今天入口，末日仍可回到上一板打卡。
                    scope.launch { scrollState.scrollTo(0) }
                }
            },
        )
    }

    if (selectedSlot != null) key(selectedSlot.boardId, selectedSlot.date) {
        PillDetails(
            slot = selectedSlot,
            historyLabel = when {
                selectedSlot.date >= today -> null
                view.history.firstOrNull()?.id == selectedSlot.boardId -> "上一板"
                view.history.any { it.id == selectedSlot.boardId } -> "历史药板"
                view.board?.endDate?.isBefore(today) == true -> "已结束"
                else -> null
            },
            today = today,
            module = module,
            clock = clock,
            onClose = { selectedDate = null },
        )
    }

    if (showGuidance) {
        AlertDialog(
            onDismissRequest = { showGuidance = false },
            title = { Text("用药帮助") },
            text = { Text(MEDICATION_GUIDANCE) },
            confirmButton = {
                TextButton(onClick = { showGuidance = false }) { Text("知道了") }
            },
        )
    }
}

/** 药板统计：活性片、安慰剂与提醒时间。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoardStatsCard(
    slots: List<PillSlot>,
    settings: ReminderSettings,
    onShowGuidance: () -> Unit,
) {
    val activeTotal = slots.count { it.kind == PillKind.ACTIVE }
    val activeTaken = slots.count { it.kind == PillKind.ACTIVE && it.log != null }
    val placeboTotal = slots.count { it.kind == PillKind.PLACEBO }
    val placeboTaken = slots.count { it.kind == PillKind.PLACEBO && it.log != null }
    val reminderTitle = if (!settings.enabled && settings.time != null) "提醒已关闭" else "每日提醒"
    val reminderTime = settings.time?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: "未设置"

    PillboxCard {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stack = with(LocalDensity.current) { maxWidth < 244.sp.toDp() }
                val stats = buildList {
                    add("活性粉片" to "$activeTaken / $activeTotal")
                    if (placeboTotal > 0) add("安慰白片" to "$placeboTaken / $placeboTotal")
                    add(reminderTitle to reminderTime)
                }
                if (stack) {
                    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        stats.forEach { (label, value) ->
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(label, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
                                Text(value, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        stats.forEachIndexed { index, (label, value) ->
                            if (index > 0) VerticalRule()
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(label, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
                                Text(value, style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(PillboxColor.AccentContainer.copy(alpha = 0.55f))
                    .clickable(onClick = onShowGuidance)
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "用药帮助",
                    style = MaterialTheme.typography.titleMedium,
                    color = PillboxColor.OnAccentContainer,
                )
            }
        }
    }
}

/** 统计栏之间的竖线。 */
@Composable
private fun VerticalRule() {
    Box(
        modifier = Modifier
            .height(36.dp)
            .width(1.dp)
            .background(PillboxColor.Divider),
    )
}

@Composable
private fun PillDetails(
    slot: PillSlot,
    historyLabel: String?,
    today: LocalDate,
    module: PillboxService,
    clock: Clock,
    onClose: () -> Unit,
) {
    var showRecordEditor by rememberSaveable(slot.date) { mutableStateOf(false) }
    var error by rememberSaveable(slot.date) { mutableStateOf<String?>(null) }
    // 只确认眼前这条记录。换板、改期或记录发生变化后，需要重新核对。
    var confirmNotTaken by remember(slot) { mutableStateOf(false) }
    val log = slot.log
    val canEdit = slot.editable && slot.date <= today
    if (confirmNotTaken && canEdit && !slot.notTaken) {
        NotTakenDialog(
            slot = slot,
            today = today,
            onDismiss = { confirmNotTaken = false },
            onConfirm = {
                error = module.markNotTaken(slot.boardId, slot.date, slot.dayRecord).recordErrorText()
                confirmNotTaken = false
            },
        )
        return
    }
    if (showRecordEditor && canEdit) {
        RecordEditor(slot, clock, module, onClose = { showRecordEditor = false })
        return
    }

    val recordDetails: @Composable () -> Unit = {
        // 弹窗打开时页面顶部的提示不可操作。
        val state by module.storageState.collectAsState()
        when (state) {
            StorageState.PENDING -> Text("正在保存记录…")
            StorageState.SAVE_FAILED, StorageState.CLEAR_FAILED -> {
                Text(
                    if (state == StorageState.CLEAR_FAILED) "药盒清除尚未完成。" else "记录尚未保存，退出后可能丢失。",
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = module::retryStorage) { Text("重试保存") }
            }
            else -> Unit
        }
        if (log != null) {
            Text("实际服用 ${log.actualTime().format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss"))}")
        }
        if (slot.notTaken) {
            Text("这一天不再提醒。撤销后恢复为「未记录」，只安排仍有效的提醒。",
                style = MaterialTheme.typography.bodySmall)
        }
        if (canEdit && slot.recorded) {
            TextButton(
                onClick = { error = module.undo(slot.boardId, slot.date, slot.dayRecord).recordErrorText() },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("撤销记录") }
        }
        if (canEdit && !slot.notTaken) {
            TextButton(
                onClick = { error = null; confirmNotTaken = true },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("标记未服用") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    if (historyLabel != null && canEdit) {
        HistoricalPillDialog(
            slot = slot,
            boardLabel = historyLabel,
            onClose = onClose,
            onEdit = { error = null; showRecordEditor = true },
            recordDetails = recordDetails,
        )
        return
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("第 ${slot.index} 粒 · ${slot.kind.label}") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("计划日期 ${slot.date}")
                Text(slot.status(today))
                recordDetails()
                if (canEdit) Text(MEDICATION_GUIDANCE, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            if (canEdit) {
                val label = when {
                    log != null -> "更正时间"
                    slot.date == today -> "标记已服用"
                    else -> "补记服药"
                }
                TextButton(onClick = {
                    error = null
                    if (log == null && slot.date == clock.today()) {
                        error = module.markTaken(slot.boardId, slot.date, slot.dayRecord).recordErrorText()
                    } else {
                        showRecordEditor = true
                    }
                }) { Text(label) }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("关闭") } },
    )
}

internal fun PillSlot.status(today: LocalDate): String = when {
    log != null -> "已服用"
    notTaken -> "未服用"
    date > today -> "计划中"
    else -> "未记录"
}

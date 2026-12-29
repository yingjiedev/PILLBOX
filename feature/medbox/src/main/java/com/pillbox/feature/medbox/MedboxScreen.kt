package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.SevenColumnGrid
import com.pillbox.core.designsystem.component.calendarPageInset
import com.pillbox.core.designsystem.component.PillboxPageHeader
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.theme.PillboxColor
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

@OptIn(ExperimentalLayoutApi::class)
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
) {
    val board = view.board
    var selectedDate by rememberSaveable(requestedDate) {
        mutableStateOf(requestedDate?.takeIf { view.hasRequestedDate }?.toString())
    }
    var showBoardEditor by rememberSaveable { mutableStateOf(false) }
    var showGuidance by remember { mutableStateOf(false) }
    val boardHeader = remember { BringIntoViewRequester() }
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
    val month = monthKey?.let(YearMonth::parse) ?: YearMonth.from(today)
    val review = key(module, month, today) {
        val flow = remember { module.observeMonthReview(month, today) }
        flow.collectAsState(initial = remember { module.monthReview(month, today) }).value
    }

    // 今天的那一粒可能属于刚换下的上一块板；它不在当前板网格里，但「今天」按钮仍能定位并补记。
    val todaySlot = view.todaySlot
    val selectedSlot = view.slots.firstOrNull { it.date.toString() == selectedDate }
        ?: todaySlot?.takeIf { it.date.toString() == selectedDate }
        ?: review.slots.firstOrNull { it.date.toString() == selectedDate }

    // 日期直达弹窗接管触摸前，连点的第二次可能落到下层药板。关闭前锁定原计划日。
    fun selectDate(date: LocalDate) {
        // 点击时读取最新选择。补记会使日历重组，此时捕获的 selectedSlot 在弹窗关闭后可能过期。
        if (selectedDate == null) selectedDate = date.toString()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = calendarPageInset(), vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PillboxPageHeader(
            title = "药盒",
            subtitle = if (board == null) "先建立药板，再逐日记录服药" else null,
            trailing = {
                if (board != null && view.canStartNextBoard) IconButton(modifier = Modifier.size(48.dp), onClick = { showBoardEditor = true }) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "确认下一板",
                        tint = PillboxColor.OnSurface,
                        modifier = Modifier.size(26.dp),
                    )
                }
            },
        )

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
                        style = MaterialTheme.typography.headlineMedium,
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
                onShowBoard = { scope.launch { boardHeader.bringIntoView() } },
                onReminder = if (reminder == null) null else ({ scope.launch { showReminder() } }),
                reminderState = reminder,
                onMark = if (selectedSlot != null) null else { date ->
                    if (date != clock.today()) "日期已变化，请核对今天的药板后再记录。"
                    else module.markTaken(date).errorText()
                },
            )

            PillboxCard {
                Column(
                    modifier = Modifier.bringIntoViewRequester(boardHeader).padding(vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
                    ) {
                        Text(
                            text = if (view.isCurrent) "当前药板" else "已结束的药板",
                            style = MaterialTheme.typography.titleMedium,
                            color = PillboxColor.OnSurface,
                        )
                        Text(
                            text = "${board.startDate} 至 ${board.endDate}",
                            style = MaterialTheme.typography.bodySmall,
                            color = PillboxColor.OnSurfaceVariant,
                        )
                    }

                    if (todaySlot != null && todaySlot.boardId == board.id) {
                        Text(
                            "今天 · 第 ${todaySlot.index} 粒",
                            modifier = Modifier.padding(horizontal = 14.dp),
                            style = MaterialTheme.typography.titleMedium,
                            color = PillboxColor.Accent,
                        )
                    }
                    Text(
                        "第 1–${board.activeCount} 粒为活性片，其余为安慰剂",
                        modifier = Modifier.padding(horizontal = 14.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                    PillGrid(view.slots, today, selectedSlot?.date, ::selectDate)

                    if (view.canStartNextBoard) {
                        PillboxPrimaryButton(
                            text = "确认下一板",
                            onClick = { showBoardEditor = true },
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                    }
                }
            }

            BoardStatsCard(
                slots = view.slots,
                settings = view.reminderSettings,
                onShowGuidance = { showGuidance = true },
            )

            PillMonthCard(
                review = review,
                onMonth = { monthKey = it?.toString() },
                onSelect = ::selectDate,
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
        if (board != null) {
            reminder?.let {
                ReminderCard(
                    state = it,
                    settings = view.reminderSettings,
                    modifier = Modifier.bringIntoViewRequester(reminderPanel).focusRequester(reminderFocus),
                )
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

    if (selectedSlot != null) {
        PillDetails(
            slot = selectedSlot,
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

/**
 * 28 粒点阵。
 *
 * 每行 7 粒，共 4 行，与优思悦 28 粒板的实物包装一致；
 * 每行上方标出周次；今天那一粒带外环。
 */
@Composable
private fun PillGrid(
    slots: List<PillSlot>,
    today: LocalDate,
    selectedDate: LocalDate?,
    onSelect: (LocalDate) -> Unit,
) {
    val labelSize = MaterialTheme.typography.labelSmall.fontSize
    val labelWidth = with(LocalDensity.current) { labelSize.toDp() * 3.1f }
    val todayColumn = slots.indexOfFirst { it.date == today }.takeIf { it >= 0 }?.rem(7)
    SevenColumnGrid(minCellWidth = labelWidth, selectedColumn = todayColumn) {
        slots.chunked(PILL_COLUMNS).forEachIndexed { rowIndex, row ->
            Text(
                text = weekLabel(rowIndex),
                modifier = Modifier.padding(horizontal = 14.dp),
                style = MaterialTheme.typography.labelSmall,
                color = PillboxColor.OnSurfaceMuted,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                row.forEach { slot ->
                    PillDot(
                        slot = slot,
                        today = today,
                        selected = slot.date == selectedDate,
                        onClick = { onSelect(slot.date) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(PILL_COLUMNS - row.size) {
                    Box(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * 周次标签。
 *
 * 按行号给出「第 N 周」，行数由药板粒数决定（28 粒为 4 行）。
 * 用查表而不是 `else` 兜底，避免行数超过表长时重复显示同一个周次。
 */
private fun weekLabel(rowIndex: Int): String = when (rowIndex) {
    0 -> "第一周"
    1 -> "第二周"
    2 -> "第三周"
    3 -> "第四周"
    4 -> "第五周"
    else -> "第 ${rowIndex + 1} 周"
}

/**
 * 一粒药。
 *
 * 已服用为填色圆点带勾，未记录为空心圆，计划中为浅色填空圆；
 * 今天与选中态用外环区分。读屏一次性读出粒序、日期、类型与状态。
 *
 * 药片图案与触控区域分开布局，窄屏保持七列并可横向滚动。
 * 日期和药片类型也显示在图案下方，横向触控范围为整格。
 */
@Composable
private fun PillDot(
    slot: PillSlot,
    today: LocalDate,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isToday = slot.date == today
    val status = slot.status(today)
    val taken = slot.log != null
    val planned = slot.date > today
    val ring = isToday || selected
    // 安慰剂片用白色并加细描边，与粉色活性片区分。
    // 颜色只作辅助识别，类型同时写进读屏描述。
    val placebo = slot.kind == PillKind.PLACEBO

    Column(
        modifier = modifier
            .heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "第 ${slot.index} 粒，${slot.date}，${slot.kind.label}，$status"
            }
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .then(if (isToday) Modifier.border(2.dp, PillboxColor.Accent, CircleShape) else Modifier)
                .clip(CircleShape)
                .then(
                    if (ring) {
                        Modifier.background(PillboxColor.AccentContainer.copy(alpha = 0.55f))
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            taken && !placebo -> PillboxColor.Accent
                            taken -> PillboxColor.Surface
                            planned && !placebo -> PillboxColor.AccentContainer
                            planned -> PillboxColor.Surface
                            ring -> Color.White
                            else -> Color.Transparent
                        },
                    )
                    .then(
                        when {
                            // 安慰剂片始终带描边，形状上就能与活性片分开。
                            placebo -> Modifier.border(
                                width = 1.dp,
                                color = PillboxColor.OnSurfaceMuted,
                                shape = CircleShape,
                            )
                            !taken && !planned -> Modifier.border(
                                width = if (ring) 2.dp else 1.dp,
                                color = if (ring) {
                                    PillboxColor.Accent
                                } else {
                                    PillboxColor.OnSurfaceMuted
                                },
                                shape = CircleShape,
                            )
                            else -> Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (taken) {
                    Text(
                        text = "✓",
                        modifier = Modifier.clearAndSetSemantics {},
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (placebo) {
                            PillboxColor.OnSurfaceMuted
                        } else {
                            Color.White
                        },
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Text(
            text = "${slot.date.monthValue}/${slot.date.dayOfMonth}",
            modifier = Modifier.clearAndSetSemantics {},
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall,
            color = if (isToday) PillboxColor.Accent else PillboxColor.OnSurfaceVariant,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/** 药板统计：活性片、安慰剂与提醒时间。 */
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
                val stats = listOf(
                    "活性粉片" to "$activeTaken / $activeTotal",
                    "安慰白片" to "$placeboTaken / $placeboTotal",
                    reminderTitle to reminderTime,
                )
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
    today: LocalDate,
    module: PillboxService,
    clock: Clock,
    onClose: () -> Unit,
) {
    var showRecordEditor by rememberSaveable(slot.date) { mutableStateOf(false) }
    var error by rememberSaveable(slot.date) { mutableStateOf<String?>(null) }
    val log = slot.log
    // 可写与否由药盒模块给出：刚换板的上一块板在最后一天仍可补记。
    val canEdit = slot.editable && slot.date <= today
    if (showRecordEditor && canEdit) {
        RecordEditor(slot, clock, module, onClose = { showRecordEditor = false })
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
                if (canEdit) {
                    if (log != null) {
                        TextButton(onClick = { error = module.undo(slot.date).errorText() }) { Text("撤销记录") }
                    }
                    Text(MEDICATION_GUIDANCE, style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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
                        error = module.markTaken(slot.date).errorText()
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
    date > today -> "计划中"
    else -> "未记录"
}

private const val PILL_COLUMNS = 7

package com.pillbox.feature.period

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.pillboxPageScroll
import com.pillbox.core.designsystem.component.FirstPickerMonth
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.component.YearMonthPickerButton
import com.pillbox.core.designsystem.component.PageHeaderTopInset
import com.pillbox.core.designsystem.component.calendarPageInset
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.healthui.HealthKnowledgeEntry
import com.pillbox.core.model.health.HealthTopic
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.levelOf
import com.pillbox.core.model.navigation.PeriodSection
import com.pillbox.core.model.period.BleedingAmountPreview
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.EndCheck as EndCheckState
import com.pillbox.core.model.period.EndCheckAction
import com.pillbox.core.model.period.endChecks
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.reviewMonth
import com.pillbox.core.model.store.StorageState
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch

internal sealed interface SymptomChange {
    data class Field(val field: SymptomField, val before: SymptomLevel?, val after: SymptomLevel?) : SymptomChange
    data class Common(val symptom: CommonSymptom, val selected: Boolean) : SymptomChange
}

/**
 * 经期页。
 *
 * 经期模块拥有出血区间；页面只负责选中日期、切月与把写操作交给模块。
 * 选中日期是症状面板（#7）的唯一输入，由本页维护并通过 [initialDate] 支持深链进入。
 */
@Composable
fun PeriodScreen(
    period: PeriodService,
    today: LocalDate,
    modifier: Modifier = Modifier,
    initialDate: LocalDate = today,
    initialSection: PeriodSection = PeriodSection.CALENDAR,
    onCloseSymptomEntry: () -> Unit = {},
) {
    // 月历、月度回顾与快记从同一个日期派生，切月时不会读到前一个月的选中日。
    var selected by rememberSaveable(initialDate) { mutableStateOf(initialDate) }
    val month = YearMonth.from(selected)
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingChange by remember(period) { mutableStateOf<BleedingAmountPreview?>(null) }
    // 切换日期后，上一条写入错误不再适用。
    var message by remember(selected) { mutableStateOf<String?>(null) }
    var showSymptoms by rememberSaveable { mutableStateOf(initialSection == PeriodSection.SYMPTOMS) }

    // 记录变化后从同一份持久化记录重算界面，不再依赖本地修订号。
    val records by period.observeRecords().collectAsState()
    val checks = remember(records, today) { records.endChecks(today).associateBy { it.period.id } }
    var pickingEnd by remember(period, today, selected) { mutableStateOf<EndCheckState?>(null) }

    val review = remember(records, month, today) {
        records.reviewMonth(month, today)
    }
    // 估算随记录与服药计划变化重算；补录、删除记录后区间随之改变。
    val estimate by remember(period, today) { period.observeEstimate(today) }
        .collectAsState(initial = period.estimate(today))
    // 估算区间内的日期在月历上用另一种样式表示，与实际出血区分开。
    val estimatedDates = remember(estimate) {
        estimate.range?.let { range ->
            generateSequence(range.start) { it.plusDays(1) }
                .takeWhile { !it.isAfter(range.end) }
                .toSet()
        }.orEmpty()
    }
    val selectedPeriods = review.bleedingByDate[selected].orEmpty()
    // 面板只显示选中日期的记录；切换日期时重新读取，不沿用上一天的编辑态。
    val selectedSymptom = review.symptomDays.firstOrNull { it.date == selected }

    fun showMonth(target: YearMonth) {
        if (target == month) return
        selected = if (target == YearMonth.from(today)) today
        else target.atDay(selected.dayOfMonth.coerceAtMost(target.lengthOfMonth()))
    }

    var expanded by rememberSaveable { mutableStateOf(true) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val reviewRequester = remember { BringIntoViewRequester() }
    val reviewFocus = remember { FocusRequester() }
    val bleedingRequester = remember { BringIntoViewRequester() }
    val inputMode = LocalInputModeManager.current
    val bleedingFocus = remember { FocusRequester() }

    // 只滚到标题会让操作区留在屏幕外。把标题下面的一屏一起带入视口。
    suspend fun reveal(header: BringIntoViewRequester) {
        header.bringIntoView(Rect(0f, 0f, 1f, scrollState.viewportSize.toFloat()))
        // 只滚动时，键盘仍留在页首，下一次 Tab 会把用户带回月历。
        if (inputMode.inputMode == InputMode.Keyboard) {
            if (header == reviewRequester) reviewFocus.requestFocus() else bleedingFocus.requestFocus()
        }
    }

    var pendingEntry by rememberSaveable { mutableStateOf(initialSection == PeriodSection.BLEEDING) }
    LaunchedEffect(initialSection) {
        if (pendingEntry) {
            withFrameNanos { }
            reveal(bleedingRequester)
            pendingEntry = false
        }
    }

    fun openSymptom(date: LocalDate) {
        selected = date
        showSymptoms = true
    }

    // 结束、编辑和删除共用同一份预览。只有失去全部区间覆盖的日期需要另行选择。
    fun requestChange(original: BleedingPeriod, replacement: BleedingPeriod?): Boolean {
        val preview = period.previewPeriodChange(original.id, replacement)
        if (preview == null || preview.original != original) {
            message = "记录已变化，请重新核对。"
            return false
        }
        message = null
        if (preview.requiresConfirmation || replacement == null) {
            pendingChange = preview
            return true
        }
        val result = period.upsertPeriod(replacement)
        if (result is WriteResult.Ok) {
            selected = selected.coerceIn(replacement.startDate, replacement.endDate ?: today)
            editingId = null
        } else {
            message = result.errorMessage()
        }
        return result is WriteResult.Ok
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .pillboxPageScroll(scrollState)
            .padding(horizontal = calendarPageInset()).padding(top = PageHeaderTopInset, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 已展开的月历在常见长屏上独占首屏，避免只露出下方回顾卡的圆角。
        val firstPage = with(LocalDensity.current) { scrollState.viewportSize.toDp().coerceAtMost(700.dp) }
        Column(if (expanded && selected <= today) Modifier.heightIn(min = firstPage) else Modifier) {
            PeriodCalendar(
                today = today,
                selected = selected,
                expanded = expanded,
                periods = records.periods,
                amounts = records.amounts,
                noteDates = records.notes.keys,
                estimatedDates = estimatedDates,
                onSelect = { selected = it },
                onMonth = ::showMonth,
                onToggle = { expanded = !expanded },
                onReview = { scope.launch { reveal(reviewRequester) } },
            )
            PeriodDayCard(
                date = selected,
                today = today,
                periods = selectedPeriods,
                amount = records.amounts[selected],
                onAmount = { date, amount ->
                    val result = period.setAmount(date, amount)
                    message = if (result == WriteResult.Error(WriteResult.Reason.INVALID_RANGE)) {
                        "日期或出血区间已变化，请重新核对。"
                    } else result.errorMessage()
                },
                symptom = selectedSymptom,
                note = records.notes[selected],
                onNote = { date, text -> period.setNote(date, text) is WriteResult.Ok },
                message = message,
                onEdit = { editingId = it.id },
                onEnd = { requestChange(it, it.copy(endDate = selected)) },
                openInterval = { interval ->
                    checks[interval.id]?.let { check ->
                        var last by remember(interval, today, check.threshold) {
                            mutableStateOf<Pair<EndCheckState, EndCheckAction>?>(null)
                        }
                        fun defer(action: EndCheckAction) {
                            val result = period.deferEndCheck(check, action)
                            message = result.errorMessage()
                            if (result is WriteResult.Ok) last = check to action
                        }
                        EndCheck(
                            start = interval.startDate,
                            today = today,
                            due = check.due,
                            threshold = check.threshold,
                            onThreshold = { message = period.setEndCheckThreshold(it).errorMessage() },
                            onSelect = { pickingEnd = check },
                            onOngoing = { defer(EndCheckAction.ONGOING) },
                            onLater = { defer(EndCheckAction.LATER) },
                        )
                        val next = check.deferredUntil
                        if (next != null && next > today && check.threshold != 0) {
                            EndCheckResult(next, last?.let { (previous, action) ->
                                {
                                    val result = period.undoEndCheck(previous, action)
                                    message = result.errorMessage()
                                    if (result is WriteResult.Ok) last = null
                                }
                            })
                        }
                    }
                },
                onStart = { message = period.startBleeding(selected).errorMessage() },
                onSymptoms = { openSymptom(selected) },
                modifier = Modifier.focusRequester(bleedingFocus).bringIntoViewRequester(bleedingRequester),
            )
            HealthKnowledgeEntry(HealthTopic.PERIOD, today)
        }

        PeriodMonthReviewCard(
            modifier = Modifier.bringIntoViewRequester(reviewRequester),
            headingModifier = Modifier.focusRequester(reviewFocus).focusable(),
            month = month,
            review = review,
            amounts = records.amounts,
            selected = selected,
            onViewBleeding = { date ->
                selected = date
                scope.launch { reveal(bleedingRequester) }
            },
            onViewSymptom = ::openSymptom,
        )

        PeriodEstimateCard(estimate = estimate)

        Text(
            text = "出血日期根据你的历史记录估算，实际时间可能有偏差。" +
                "涉及漏服、补服或调整用药，请查阅当地药品说明书或咨询药师。",
            style = MaterialTheme.typography.bodySmall,
            color = PillboxColor.OnSurfaceVariant,
        )
    }

    if (showSymptoms) {
        // 快记的错误只在本次打开的这一天显示，关闭后保留原月历或回顾的位置。
        val panelDate = selected
        val storage by period.storageState.collectAsState()
        var error by remember(selected) { mutableStateOf<String?>(null) }
        // 撤销只对本次打开的日期生效，不把症状值写入系统保存的界面状态。
        var lastChange by remember(selected, period) { mutableStateOf<SymptomChange?>(null) }
        val common = records.commonSymptoms[selected].orEmpty()
        val change = lastChange?.takeIf {
            when (it) {
                is SymptomChange.Field -> selectedSymptom?.levelOf(it.field) == it.after
                is SymptomChange.Common -> (it.symptom in common) == it.selected
            }
        }
        fun isRecorded(symptom: CommonSymptom) =
            symptom in period.observeRecords().value.commonSymptoms[selected].orEmpty()

        SymptomPanel(
            date = selected,
            today = today,
            onSelectMonth = ::showMonth,
            symptom = selectedSymptom,
            error = error,
            onRetrySave = if (storage == StorageState.SAVE_FAILED) period::retryStorage else null,
            saved = storage == StorageState.SAVED,
            change = change,
            commonSymptoms = common,
            preferences = records.commonPreferences,
            onPreferences = { period.setCommonPreferences(it) is WriteResult.Ok },
            onCommonChange = { symptom, checked ->
                if (panelDate == selected && isRecorded(symptom) != checked) {
                    val result = period.setCommonSymptom(selected, symptom, checked)
                    error = result.errorMessage()
                    if (result is WriteResult.Ok) lastChange = SymptomChange.Common(symptom, checked)
                }
            },
            onSelect = { field, level ->
                val before = period.symptoms(selected)?.levelOf(field)
                if (panelDate == selected && before != level) {
                    val result = period.setSymptom(selected, field, level)
                    error = result.errorMessage()
                    if (result is WriteResult.Ok) lastChange = SymptomChange.Field(field, before, level)
                }
            },
            onUndo = undo@{
                if (panelDate != selected || change == null || lastChange !== change) return@undo
                val result = when (change) {
                    is SymptomChange.Field -> {
                        if (period.symptoms(selected)?.levelOf(change.field) != change.after) return@undo
                        period.setSymptom(selected, change.field, change.before)
                    }
                    is SymptomChange.Common -> {
                        if (isRecorded(change.symptom) != change.selected) return@undo
                        period.setCommonSymptom(selected, change.symptom, !change.selected)
                    }
                }
                error = result.errorMessage()
                if (result is WriteResult.Ok) lastChange = null
            },
            onDismiss = {
                showSymptoms = false
                if (initialSection == PeriodSection.SYMPTOMS) onCloseSymptomEntry()
            },
        )
    }

    pickingEnd?.takeIf { checks[it.period.id] == it }?.let { check ->
        EndDatePicker(
            start = check.period.startDate,
            today = today,
            onDismiss = { pickingEnd = null },
            onConfirm = { end ->
                val preview = period.previewEndCheck(check, end)
                when {
                    preview == null -> false
                    preview.requiresConfirmation -> {
                        pendingChange = preview
                        pickingEnd = null
                        true
                    }
                    period.confirmPeriodChange(preview, removeUncovered = false) is WriteResult.Ok -> {
                        pickingEnd = null
                        selected = end
                        message = null
                        true
                    }
                    else -> false
                }
            },
        )
    }

    records.periods.firstOrNull { it.id == editingId }?.let { target ->
        EditPeriodDialog(
            period = target,
            today = today,
            onDismiss = { editingId = null },
            onDelete = { requestChange(target, null) },
            onSave = { startDate, endDate ->
                requestChange(target, target.copy(startDate = startDate, endDate = endDate))
            },
        )
    }

    pendingChange?.let { preview ->
        if (preview.requiresConfirmation) {
            BleedingAmountDialog(
                preview = preview,
                onDismiss = { pendingChange = null },
                onConfirm = { removeUncovered ->
                    val result = period.confirmPeriodChange(preview, removeUncovered)
                    if (result is WriteResult.Ok) {
                        // 选择保留时仍可直接查看和更正原来选中日期的出血量。
                        val updated = preview.replacement
                        if (updated != null && (removeUncovered || selected !in preview.uncovered)) {
                            selected = selected.coerceIn(updated.startDate, updated.endDate ?: today)
                        }
                        editingId = null
                        pendingChange = null
                    }
                    result is WriteResult.Ok
                },
            )
        } else AlertDialog(
            onDismissRequest = { pendingChange = null },
            title = { Text("删除这段出血记录？") },
            text = { Text("删除后月历、当月回顾与今日摘要会同步更新，删除的记录无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        editingId = null
                        message = period.deletePeriod(preview.original.id).errorMessage()
                        pendingChange = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingChange = null }) { Text("取消") }
            },
        )
    }
}

private fun WriteResult<*>.errorMessage(): String? = when (this) {
    is WriteResult.Ok -> null
    is WriteResult.Error -> when (reason) {
        WriteResult.Reason.INVALID_RANGE -> "日期不合法：结束日不能早于开始日，也不能晚于今天。"
        WriteResult.Reason.FUTURE_SYMPTOM -> "未来日期不能提前填写快记。"
        WriteResult.Reason.INVALID_SYMPTOM_VALUE -> "这一项的取值不匹配，请重新选择。"
        else -> "保存失败，请重试。"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditPeriodDialog(
    period: BleedingPeriod,
    today: LocalDate,
    onDismiss: () -> Unit,
    onDelete: () -> Boolean,
    onSave: (LocalDate, LocalDate?) -> Boolean,
) {
    var start by rememberSaveable(period.id) { mutableStateOf(period.startDate) }
    var end by rememberSaveable(period.id) { mutableStateOf(period.endDate ?: today) }
    var ongoing by rememberSaveable(period.id) { mutableStateOf(period.isOngoing) }
    var editingEnd by rememberSaveable(period.id) { mutableStateOf(!ongoing) }
    val active = if (editingEnd) end else start
    val latest = YearMonth.from(today)
    var month by rememberSaveable(period.id) { mutableStateOf(minOf(YearMonth.from(active), latest)) }
    var failed by remember { mutableStateOf(false) }
    val last = if (ongoing) today else end
    val invalid = last < start || last > today || start > today
    val dates = remember(month, start, last) {
        (1..month.lengthOfMonth()).map { month.atDay(it) }.filter { it in start..last }.toSet()
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PillboxColor.Surface,
    ) {
        val scroll = rememberScrollState()
        val activeDayRequester = remember { BringIntoViewRequester() }
        // 大字号下，所选日期可能同时落在横向和纵向视口之外。仅在定位端点时滚动。
        // 弹层展开时视口高度多次变化，这时发起定位会与日期格的焦点滚动相互取消。
        LaunchedEffect(active, editingEnd, month, sheetState.currentValue, scroll.viewportSize) {
            if (sheetState.currentValue == SheetValue.Expanded && scroll.viewportSize > 0 &&
                month == YearMonth.from(active)
            ) {
                withFrameNanos { }
                activeDayRequester.bringIntoView()
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(scroll),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("编辑出血区间", Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineLarge)
                @Composable
                fun DateChoice(isEnd: Boolean, modifier: Modifier) {
                    val date = if (isEnd) end else start
                    val label = if (isEnd) "结束" else "开始"
                    val value = when {
                        isEnd && ongoing -> "仍在进行"
                        date.year != today.year -> formatFullDay(date)
                        else -> formatDay(date)
                    }
                    val selected = editingEnd == isEnd
                    Row(modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium)
                        .background(if (selected) PillboxColor.PeriodContainer else Color.Transparent)
                        .border(if (selected) 2.dp else 1.dp,
                            if (selected) PillboxColor.Period else PillboxColor.Outline, MaterialTheme.shapes.medium)
                        .selectable(selected) {
                            if (isEnd) ongoing = false
                            editingEnd = isEnd
                            month = minOf(YearMonth.from(date), latest)
                        }.padding(8.dp), horizontalArrangement = Arrangement.Center) {
                        Text("$label  $value", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (LocalDensity.current.fontScale > 1.25f || start.year != end.year) {
                    DateChoice(false, Modifier.fillMaxWidth())
                    DateChoice(true, Modifier.fillMaxWidth())
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DateChoice(false, Modifier.weight(1f))
                        DateChoice(true, Modifier.weight(1f))
                    }
                }
                if (!invalid) Text("共 ${last.toEpochDay() - start.toEpochDay() + 1} 天",
                    color = PillboxColor.Accent, style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { month = month.minusMonths(1) }, enabled = month > FirstPickerMonth) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "编辑区间上个月")
                    }
                    YearMonthPickerButton(month, onSelect = { month = it }, maximum = latest,
                        actionLabel = "选择编辑年月", modifier = Modifier.weight(1f))
                    IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < latest) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "编辑区间下个月")
                    }
                }
                CalendarDays(
                    month, today, active, dates, emptySet(), rangeEnd = last,
                    rangeStart = start, activeDayRequester = activeDayRequester,
                ) { date ->
                    failed = false
                    if (editingEnd) end = date else {
                        start = date
                        editingEnd = !ongoing
                        if (editingEnd) month = YearMonth.from(end).coerceAtMost(latest)
                    }
                }
                Row(Modifier.fillMaxWidth().toggleable(ongoing, role = Role.Switch) {
                    ongoing = it
                    editingEnd = !it
                    failed = false
                    month = YearMonth.from(if (it) start else end).coerceAtMost(latest)
                }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("仍在进行", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(checked = ongoing, onCheckedChange = null)
                }
                TextButton(onClick = { failed = !onDelete() }, modifier = Modifier.align(Alignment.Start)) {
                    Text("删除这段记录", color = MaterialTheme.colorScheme.error)
                }
            }
            if (invalid || failed) Text(when {
                start > today || last > today -> "不能记录今天之后的出血。"
                last < start -> "结束日期不能早于开始日期。"
                else -> "保存失败，请重试。"
            }, color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(.36f)) { Text("取消") }
                PillboxPrimaryButton("保存修改", { failed = !onSave(start, end.takeUnless { ongoing }) },
                    Modifier.weight(.64f), enabled = !invalid)
            }
        }
    }
}

internal fun weekdayName(date: LocalDate): String =
    date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA)

/** 月内日期，例如「12 月 7 日」。 */
internal fun formatDay(date: LocalDate): String = "${date.monthValue} 月 ${date.dayOfMonth} 日"

/** 带年份的日期，用于编辑，例如「2026 年 12 月 7 日」。 */
internal fun formatFullDay(date: LocalDate): String =
    "${date.year} 年 ${date.monthValue} 月 ${date.dayOfMonth} 日"

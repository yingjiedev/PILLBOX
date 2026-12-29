package com.pillbox.feature.period

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.FirstPickerMonth
import com.pillbox.core.designsystem.component.LastPickerMonth
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxPageHeader
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.component.PillboxSegmented
import com.pillbox.core.designsystem.component.SevenColumnGrid
import com.pillbox.core.designsystem.component.calendarPageInset
import com.pillbox.core.designsystem.component.YearMonthPickerButton
import com.pillbox.core.designsystem.component.weekdayRangeLabel
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.navigation.PeriodSection
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.MonthGrid
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.reviewMonth
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 经期页。
 *
 * 经期模块拥有出血区间；页面只负责选中日期、切月与把写操作交给模块。
 * 选中日期是症状面板（#7）的唯一输入，由本页维护并通过 [initialDate] 支持深链进入。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeriodScreen(
    period: PeriodService,
    today: LocalDate,
    initialDate: LocalDate = today,
    initialSection: PeriodSection = PeriodSection.CALENDAR,
    modifier: Modifier = Modifier,
) {
    // 月历、月度回顾与快记从同一个日期派生，切月时不会读到前一个月的选中日。
    var selected by rememberSaveable(initialDate) { mutableStateOf(initialDate) }
    val month = YearMonth.from(selected)
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<BleedingPeriod?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    // 换了日期或月份，上一条写入错误就不再适用于当前选中日。
    LaunchedEffect(selected) { message = null }

    // 记录变化后从同一份持久化记录重算界面，不再依赖本地修订号。
    val records by period.observeRecords().collectAsState()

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

    fun refresh(result: WriteResult<*>) {
        when (result) {
            is WriteResult.Ok -> {
                // 记录已写入快照，Flow 会驱动界面重算。
                message = null
            }

            is WriteResult.Error -> message = when (result.reason) {
                WriteResult.Reason.INVALID_RANGE -> "日期不合法：结束日不能早于开始日，也不能晚于今天。"
                WriteResult.Reason.FUTURE_SYMPTOM -> "未来日期不能提前填写快记。"
                WriteResult.Reason.INVALID_SYMPTOM_VALUE -> "这一项的取值不匹配，请重新选择。"
                else -> "保存失败，请重试。"
            }
        }
    }

    fun showMonth(target: YearMonth) {
        if (target == month) return
        selected = if (target == YearMonth.from(today)) today
        else target.atDay(selected.dayOfMonth.coerceAtMost(target.lengthOfMonth()))
    }

    var expanded by rememberSaveable { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    // 首次填写或清空最后一项时，上方回顾会伸缩。沿用快记到页尾的距离。
    var symptomBottomOffset by remember(selected) { mutableStateOf<Int?>(null) }
    LaunchedEffect(selectedSymptom) {
        val offset = symptomBottomOffset ?: return@LaunchedEffect
        symptomBottomOffset = null
        withFrameNanos { }
        if (!scrollState.isScrollInProgress) scrollState.scrollTo(scrollState.maxValue - offset)
    }
    val scope = rememberCoroutineScope()
    val bleedingRequester = remember { BringIntoViewRequester() }
    val symptomRequester = remember { BringIntoViewRequester() }
    val inputMode = LocalInputModeManager.current
    val symptomFocus = remember { FocusRequester() }
    val bleedingFocus = remember { FocusRequester() }

    // 只滚到标题会让操作区留在屏幕外。把标题下面的一屏一起带入视口。
    suspend fun reveal(header: BringIntoViewRequester) {
        header.bringIntoView(Rect(0f, 0f, 1f, scrollState.viewportSize.toFloat()))
        // 只滚动时，键盘仍留在页首，下一次 Tab 会把用户带回月历。
        if (inputMode.inputMode == InputMode.Keyboard) {
            val target = if (header == symptomRequester) symptomFocus else bleedingFocus
            target.requestFocus()
        }
    }

    var pendingEntry by rememberSaveable { mutableStateOf(initialSection != PeriodSection.CALENDAR) }
    LaunchedEffect(initialSection) {
        if (pendingEntry) {
            withFrameNanos { }
            reveal(if (initialSection == PeriodSection.SYMPTOMS) symptomRequester else bleedingRequester)
            pendingEntry = false
        }
    }

    fun openSymptom(date: LocalDate) {
        selected = date

        scope.launch { reveal(symptomRequester) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = calendarPageInset(), vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillboxPageHeader(
            title = "经期",
            trailing = {
                YearMonthPickerButton(
                    value = month, onSelect = ::showMonth, actionLabel = "选择月历年月",
                    modifier = Modifier.widthIn(max = 196.dp),
                )
            },
        )
        val monday = selected.with(DayOfWeek.MONDAY)
        val weekDates = remember(monday, records, today) {
            (0L..6L).map { monday.plusDays(it) }.filter { day ->
                records.periods.any { day >= it.startDate && day <= (it.endDate ?: today) }
            }.toSet()
        }
        PillboxCard {
            Column(Modifier.padding(top = 10.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    val labelWidth = with(LocalDensity.current) { MaterialTheme.typography.bodyLarge.fontSize.toDp() }
                    PillboxSegmented(
                        options = listOf("周历", "月历"),
                        selectedIndex = if (expanded) 1 else 0,
                        onSelect = { expanded = it == 1 },
                        modifier = Modifier.width(maxOf(132.dp, labelWidth * 4 + 64.dp)),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (expanded) {
                            IconButton(onClick = { showMonth(month.minusMonths(1)) }, enabled = month > FirstPickerMonth) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上个月")
                            }
                        }
                        TextButton(
                            onClick = { selected = today },
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            enabled = selected != today,
                        ) { Text("回到今天") }
                        if (expanded) {
                            IconButton(onClick = { showMonth(month.plusMonths(1)) }, enabled = month < LastPickerMonth) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下个月")
                            }
                        }
                    }
                }
                // 360 dp 的窗口扣除页边距后正好够七个 48 dp 的日期格，网格不再套内边距。
                SevenColumnGrid(selectedColumn = selected.dayOfWeek.value - 1, columnRangeLabel = ::weekdayRangeLabel) {
                    WeekdayHeader()
                    if (expanded) {
                        MonthCalendar(month, today, selected, review.bleedingByDate.keys, estimatedDates,
                            onSelect = { selected = it })
                    } else {
                        Row(Modifier.fillMaxWidth()) {
                            repeat(7) { column ->
                                val date = monday.plusDays(column.toLong())
                                CalendarCell(
                                    date, date == today, date == selected, date in weekDates,
                                    date.minusDays(1) in weekDates, date.plusDays(1) in weekDates,
                                    date in estimatedDates, onClick = { selected = date },
                                    modifier = Modifier.weight(1f), week = true,
                                    enabled = YearMonth.from(date) in FirstPickerMonth..LastPickerMonth,
                                )
                            }
                        }
                    }
                }
                if (expanded || estimate.hasRange) CalendarLegend(showEstimate = estimate.hasRange)
                Column(
                    Modifier.fillMaxWidth().focusRequester(bleedingFocus)
                        .bringIntoViewRequester(bleedingRequester).padding(start = 12.dp, end = 12.dp, top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val first = selectedPeriods.firstOrNull()
                    SelectedDayHeader(selected) {
                        when {
                            selected > today && first == null -> Text("未来日期还没有出血记录，也不能提前记录。")
                            first == null -> Text("该日没有出血记录。", color = PillboxColor.OnSurfaceVariant)
                            else -> {
                                Text("出血第 ${selected.toEpochDay() - first.startDate.toEpochDay() + 1} 天",
                                    style = MaterialTheme.typography.titleMedium, color = PillboxColor.OnSurfaceVariant)
                                if (selectedPeriods.size == 1) IntervalSummary(first, today)
                            }
                        }
                    }
                    selectedPeriods.forEachIndexed { index, interval ->
                        if (index > 0) HorizontalDivider(color = PillboxColor.Divider)
                        if (selectedPeriods.size > 1) IntervalSummary(interval, today)
                        if (selected > today) {
                            Text("未来日期的已有记录仅供查看。")
                        } else {
                            if (interval.isOngoing) {
                                Text("尚未记录结束日，不会自动补齐。", style = MaterialTheme.typography.bodySmall)
                                PillboxPrimaryButton("结束于 ${formatDay(selected)}", {
                                    refresh(period.upsertPeriod(interval.copy(endDate = selected)))
                                })
                                TextButton(onClick = { editingId = interval.id }) { Text("编辑出血记录") }
                            } else {
                                PillboxPrimaryButton("编辑出血记录", { editingId = interval.id })
                            }
                        }
                    }
                    if (selected <= today && first == null) {
                        PillboxPrimaryButton("记录 ${formatDay(selected)}开始出血", { refresh(period.startBleeding(selected)) })
                    }
                }
            }
        }
        if (selected <= today) {
            PillboxCard {
                FlowRow(Modifier.fillMaxWidth().padding(18.dp).heightIn(min = 68.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("当天症状", style = MaterialTheme.typography.titleLarge)
                        Text(selectedSymptom?.summary() ?: "暂无快记", color = PillboxColor.OnSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    OutlinedButton(onClick = { openSymptom(selected) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.Add, null)
                        Text("记症状")
                    }
                }
            }
        }
        if (selected <= today && selectedPeriods.isNotEmpty() && selectedPeriods.none { it.isOngoing }) {
            TextButton(onClick = { refresh(period.startBleeding(selected)) }) { Text("在此日再记一段出血") }
        }

        PeriodMonthReviewCard(
            month = month,
            review = review,
            selected = selected,
            onViewBleeding = { date ->
                selected = date

                scope.launch { reveal(bleedingRequester) }
            },
            onViewSymptom = ::openSymptom,
        )

        PeriodEstimateCard(estimate = estimate)

        SymptomPanel(
            date = selected,
            today = today,
            onSelectMonth = ::showMonth,
            symptom = selectedSymptom,
            onSelect = { field, value ->
                val offset = scrollState.maxValue - scrollState.value
                val result = period.setSymptom(selected, field, value)
                if (result is WriteResult.Ok) symptomBottomOffset = offset
                refresh(result)
            },
            modifier = Modifier.focusRequester(symptomFocus),
            headerModifier = Modifier.bringIntoViewRequester(symptomRequester),
        )

        message?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Text(
            text = "出血日期根据你的历史记录估算，实际时间可能有偏差。" +
                "涉及漏服、补服或调整用药，请查阅当地药品说明书或咨询药师。",
            style = MaterialTheme.typography.bodySmall,
            color = PillboxColor.OnSurfaceVariant,
        )
    }

    records.periods.firstOrNull { it.id == editingId }?.let { target ->
        EditPeriodDialog(
            period = target,
            today = today,
            onDismiss = { editingId = null },
            onDelete = { pendingDelete = target },
            onSave = { startDate, endDate ->
                val result = period.upsertPeriod(target.copy(startDate = startDate, endDate = endDate))
                if (result is WriteResult.Ok) {
                    selected = selected.coerceIn(startDate, endDate ?: today)
                    editingId = null
                }
                result is WriteResult.Ok
            },
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这段出血记录？") },
            text = { Text("删除后月历、当月回顾与今日摘要会同步更新，删除的记录无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        editingId = null
                        refresh(period.deletePeriod(target.id))
                        pendingDelete = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
}

/** 先给完整日期和星期留位置，空间不足时缩小或隐藏水滴。 */
@Composable
private fun SelectedDayHeader(date: LocalDate, details: @Composable () -> Unit) {
    val density = LocalDensity.current
    val large = density.fontScale >= 1.4f
    val label = if (large) formatDay(date).replace(" ", "") else formatDay(date)
    val title = "$label ${weekdayName(date)}"
    val style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineLarge
    val titleWidth = rememberTextMeasurer().measure(title, style, softWrap = false).size.width
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = maxWidth - with(density) { titleWidth.toDp() } - 8.dp
        val dropWidth = minOf(available, maxWidth * .32f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = style)
                details()
            }
            if (!large && dropWidth >= 48.dp) {
                Image(painterResource(R.drawable.period_drop), null, Modifier.width(dropWidth))
            }
        }
    }
}

/** 周一到周日的表头。 */
@Composable
private fun WeekdayHeader() {
    Row(modifier = Modifier.fillMaxWidth()) {
        DayOfWeek.entries.forEach { day ->
            Text(
                text = day.getDisplayName(TextStyle.SHORT, Locale.CHINA).takeLast(1),
                style = MaterialTheme.typography.labelMedium,
                color = PillboxColor.OnSurfaceMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * 月历。
 *
 * 布局来自 [MonthGrid]：首行补上月留白，末行补下月留白，按真实星期与月长生成。
 */
@Composable
private fun MonthCalendar(
    month: YearMonth,
    today: LocalDate,
    selected: LocalDate,
    bleedingDates: Set<LocalDate>,
    estimatedDates: Set<LocalDate>,
    rangeStart: LocalDate? = null,
    rangeEnd: LocalDate? = null,
    activeDayRequester: BringIntoViewRequester? = null,
    onSelect: (LocalDate) -> Unit,
) {
    val grid = remember(month) { MonthGrid(month) }

    Column(
        // 指定实际行列，避免读屏把多行日期按列推断为一维列表。
        modifier = Modifier.semantics { collectionInfo = CollectionInfo(grid.rows, 7) },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (row in 0 until grid.rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
            ) {
                for (column in 0..6) {
                    val date = grid.dateAt(row, column)
                    if (date == null) {
                        Box(modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    } else {
                        CalendarCell(
                            date = date,
                            isToday = date == today,
                            isSelected = if (rangeStart == null) date == selected else date == rangeStart || date == rangeEnd,
                            editor = rangeStart != null,
                            enabled = rangeStart == null || date <= today,
                            isBleeding = date in bleedingDates,
                            joinsPrevious = column > 0 && date.minusDays(1) in bleedingDates,
                            joinsNext = column < 6 && date.plusDays(1) in bleedingDates,
                            isEstimated = date in estimatedDates,
                            onClick = { onSelect(date) },
                            modifier = Modifier.weight(1f)
                                .then(if (date == selected && activeDayRequester != null) {
                                    Modifier.bringIntoViewRequester(activeDayRequester)
                                } else Modifier)
                                .semantics { collectionItemInfo = CollectionItemInfo(row, 1, column, 1) },
                        )
                    }
                }
            }
        }
    }
}

/** 月历中的一格。 */
@Composable
private fun CalendarCell(
    date: LocalDate,
    isToday: Boolean,
    isSelected: Boolean,
    isBleeding: Boolean,
    joinsPrevious: Boolean,
    joinsNext: Boolean,
    isEstimated: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    week: Boolean = false,
    editor: Boolean = false,
    enabled: Boolean = true,
) {
    // 实际出血与估算用不同的读屏文案：一个是事实，一个是推测。
    val description = buildString {
        append("${date.year} 年 ${date.monthValue} 月 ${date.dayOfMonth} 日，${weekdayName(date)}")
        if (isToday) append("，今天")
        if (editor) insert(0, "编辑日期，")
        if (isBleeding && !editor) {
            append("，已记录出血")
            // 落在估算区间内但已实际记录时，优先说明事实。
            if (isEstimated) append("，也在估算范围内")
        } else if (isEstimated) {
            append("，估算可能开始出血")
        }
    }

    val dayColor = when {
        !enabled -> PillboxColor.OnSurfaceMuted.copy(alpha = .45f)
        isSelected -> Color.White
        isBleeding -> PillboxColor.OnAccentContainer
        isEstimated -> PillboxColor.PeriodOnContainer
        else -> PillboxColor.OnSurface
    }
    val dayWeight = if (isBleeding || isSelected || isToday) FontWeight.Bold else FontWeight.Normal

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .selectable(selected = isSelected, enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (isBleeding) {
            val start = if (joinsPrevious) 0.dp else 24.dp
            val end = if (joinsNext) 0.dp else 24.dp
            Box(
                Modifier.fillMaxWidth().align(if (week) Alignment.BottomCenter else Alignment.Center)
                    .heightIn(min = if (week) 4.dp else 34.dp)
                    .background(PillboxColor.PeriodContainer, RoundedCornerShape(start, end, end, start)),
            )
        }
        if (week && isToday && !isSelected) {
            Box(Modifier.align(Alignment.BottomCenter).size(6.dp).background(PillboxColor.Accent, CircleShape))
        }
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 38.dp, minHeight = 38.dp)
                .clip(CircleShape)
                .background(if (isSelected) PillboxColor.Period else Color.Transparent)
                .then(
                    if (isToday && !isSelected && !week) {
                        Modifier.border(BorderStroke(1.dp, PillboxColor.OnSurface), CircleShape)
                    } else Modifier,
                )
                // 估算与连续的实际记录使用不同轮廓，选中底色上保留白色虚线。
                .then(
                    if (isEstimated && !isBleeding) {
                        Modifier.drawBehind {
                            drawCircle(
                                color = if (isSelected) Color.White else PillboxColor.Period,
                                radius = size.minDimension / 2 - 2.dp.toPx(),
                                style = Stroke(
                                    width = 1.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f)),
                                ),
                            )
                        }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                modifier = Modifier.clearAndSetSemantics {},
                style = if (week) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                fontWeight = dayWeight,
                color = dayColor,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 实际记录用连续色带表示，虚线表示估算。 */
@Composable
private fun CalendarLegend(showEstimate: Boolean) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(20.dp, 10.dp)
                    .clip(CircleShape)
                    .background(PillboxColor.PeriodContainer),
            )
            Text(
                text = " 已记录出血",
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceVariant,
            )
        }
        if (showEstimate) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .drawBehind {
                            drawCircle(
                                color = PillboxColor.Period,
                                radius = size.minDimension / 2 - 1.dp.toPx(),
                                style = Stroke(
                                    width = 1.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)),
                                ),
                            )
                        },
                )
                Text(
                    text = " 估算日期",
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun IntervalSummary(interval: BleedingPeriod, today: LocalDate) {
    val days = (interval.endDate ?: today).toEpochDay() - interval.startDate.toEpochDay() + 1
    fun day(date: LocalDate) = if (date.year == today.year) formatDay(date) else formatFullDay(date)
    Text(
        if (interval.isOngoing) "${day(interval.startDate)} 起 · 持续中（第 ${maxOf(days, 1L)} 天）"
        else "${day(interval.startDate)} – ${day(interval.endDate!!)} · 共 $days 天",
        style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditPeriodDialog(
    period: BleedingPeriod,
    today: LocalDate,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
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
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = PillboxColor.Surface,
    ) {
        val scroll = rememberScrollState()
        val activeDayRequester = remember { BringIntoViewRequester() }
        // 大字号下，所选日期可能同时落在横向和纵向视口之外。仅在定位端点时滚动。
        LaunchedEffect(active, editingEnd, month, scroll.viewportSize) {
            if (scroll.viewportSize > 0 && month == YearMonth.from(active)) {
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
                SevenColumnGrid(selectedColumn = active.dayOfWeek.value - 1, columnRangeLabel = ::weekdayRangeLabel) {
                    WeekdayHeader()
                    MonthCalendar(month, today, active, dates, emptySet(), rangeEnd = last,
                        rangeStart = start, activeDayRequester = activeDayRequester, onSelect = { date ->
                            failed = false
                            if (editingEnd) end = date else {
                                start = date
                                editingEnd = !ongoing
                                if (editingEnd) month = YearMonth.from(end).coerceAtMost(latest)
                            }
                        })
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
                TextButton(onClick = onDelete, modifier = Modifier.align(Alignment.Start)) {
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

private fun weekdayName(date: LocalDate): String =
    date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA)

/** 月内日期，例如「12 月 7 日」。 */
internal fun formatDay(date: LocalDate): String = "${date.monthValue} 月 ${date.dayOfMonth} 日"

/** 带年份的日期，用于编辑，例如「2026 年 12 月 7 日」。 */
internal fun formatFullDay(date: LocalDate): String =
    "${date.year} 年 ${date.monthValue} 月 ${date.dayOfMonth} 日"

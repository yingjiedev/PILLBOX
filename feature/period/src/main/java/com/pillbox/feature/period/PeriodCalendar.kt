package com.pillbox.feature.period

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.R as DesignR
import com.pillbox.core.designsystem.component.FirstPickerMonth
import com.pillbox.core.designsystem.component.LastPickerMonth
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.component.PillboxButtonStyle
import com.pillbox.core.designsystem.component.PillboxPageTitle
import com.pillbox.core.designsystem.component.SevenColumnGrid
import com.pillbox.core.designsystem.component.YearMonthPickerDialog
import com.pillbox.core.designsystem.component.weekdayRangeLabel
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.MonthGrid
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** 周历和月历共享选中日期。补齐首尾两周，跨月的实录不在月界处断开。 */
@Composable
internal fun PeriodCalendar(
    today: LocalDate,
    selected: LocalDate,
    expanded: Boolean,
    periods: List<BleedingPeriod>,
    amounts: Map<LocalDate, BleedingAmount>,
    noteDates: Set<LocalDate>,
    estimatedDates: Set<LocalDate>,
    onSelect: (LocalDate) -> Unit,
    onMonth: (YearMonth) -> Unit,
    onToggle: () -> Unit,
    onReview: () -> Unit,
) {
    val month = YearMonth.from(selected)
    val bleedingDates = remember(month, periods, today) { MonthGrid(month).bleedingDates(periods, today) }
    FlowRow(
        Modifier.fillMaxWidth().padding(start = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.Top,
    ) {
        PillboxPageTitle("经期")
        PillboxButton(
            "月度回顾", onReview, style = PillboxButtonStyle.Text,
            trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        )
    }
    MonthControls(month, onMonth)
    CalendarDays(month, today, selected, bleedingDates, estimatedDates,
        weekOnly = !expanded, amounts = amounts, noteDates = noteDates, onSelect = onSelect)
    CalendarLegend(
        showEstimate = estimatedDates.isNotEmpty(),
        expanded = expanded,
        onToggle = onToggle,
        onToday = if (selected == today) null else ({ onSelect(today) }),
    )
}

@Composable
private fun MonthControls(month: YearMonth, onMonth: (YearMonth) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { open = true }
                .semantics {
                    contentDescription = "选择月历年月，${month.year} 年 ${month.monthValue} 月"
                    liveRegion = LiveRegionMode.Polite
                }.padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${month.year}年${month.monthValue}月", style = MaterialTheme.typography.bodyLarge,
                color = PillboxColor.OnSurfaceVariant)
            Icon(Icons.Outlined.KeyboardArrowDown, null)
        }
        Row {
            IconButton(modifier = Modifier.size(48.dp), onClick = { onMonth(month.minusMonths(1)) }, enabled = month > FirstPickerMonth) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上个月")
            }
            IconButton(modifier = Modifier.size(48.dp), onClick = { onMonth(month.plusMonths(1)) }, enabled = month < LastPickerMonth) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下个月")
            }
        }
    }
    if (open) {
        YearMonthPickerDialog(
            value = month,
            onDismiss = { open = false },
            onConfirm = {
                open = false
                onMonth(it)
            },
        )
    }
}

/** 编辑区间时只允许选择当月且不晚于今天的端点，点击不会改动外层月历。 */
@Composable
internal fun CalendarDays(
    month: YearMonth,
    today: LocalDate,
    selected: LocalDate,
    bleedingDates: Set<LocalDate>,
    estimatedDates: Set<LocalDate>,
    weekOnly: Boolean = false,
    rangeStart: LocalDate? = null,
    rangeEnd: LocalDate? = null,
    activeDayRequester: BringIntoViewRequester? = null,
    amounts: Map<LocalDate, BleedingAmount> = emptyMap(),
    noteDates: Set<LocalDate> = emptySet(),
    onSelect: (LocalDate) -> Unit,
) {
    val grid = remember(month) { MonthGrid(month) }
    val rows = if (weekOnly) 1 else grid.rows
    val first = if (weekOnly) selected.with(DayOfWeek.MONDAY) else grid.firstVisibleDate
    val wash = ImageBitmap.imageResource(DesignR.drawable.journal_wash)
    val editor = rangeStart != null
    SevenColumnGrid(selectedColumn = selected.dayOfWeek.value - 1, columnRangeLabel = ::weekdayRangeLabel) {
        WeekdayHeader()
        Column(Modifier.semantics { collectionInfo = CollectionInfo(rows, 7) }) {
            repeat(rows) { row ->
                val monday = first.plusWeeks(row.toLong())
                val strokes = remember(monday, bleedingDates) {
                    val spans = mutableListOf<IntRange>()
                    var start = 0
                    for (column in 0..7) {
                        if (column == 7 || monday.plusDays(column.toLong()) !in bleedingDates) {
                            if (column > start) spans += start until column
                            start = column + 1
                        }
                    }
                    spans
                }
                Row(Modifier.fillMaxWidth().drawBehind {
                    val cell = size.width / 7
                    for (span in strokes) {
                        drawWash(wash, (span.first * cell).roundToInt(), ((span.last + 1) * cell).roundToInt())
                    }
                }) {
                    repeat(7) { column ->
                        val date = monday.plusDays(column.toLong())
                        val dateMonth = YearMonth.from(date)
                        val outside = dateMonth != month
                        if ((editor && outside) || dateMonth !in FirstPickerMonth..LastPickerMonth) {
                            Box(Modifier.weight(1f).heightIn(min = 48.dp))
                        } else {
                            CalendarCell(
                                date = date,
                                isToday = date == today,
                                isSelected = if (editor) date == rangeStart || date == rangeEnd else date == selected,
                                isBleeding = date in bleedingDates,
                                amount = amounts[date],
                                hasNote = !editor && date in noteDates,
                                isEstimated = date in estimatedDates,
                                outside = outside,
                                editor = editor,
                                enabled = !editor || date <= today,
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
}

/** 保留水彩笔锋，只拉伸中段。每段实录在每一行只画一次，日期格之间没有接缝。 */
internal fun DrawScope.drawWash(
    wash: ImageBitmap,
    left: Int,
    right: Int,
    height: Int = minOf(size.height, 34.dp.toPx()).roundToInt(),
    alpha: Float = .60f,
) {
    val width = right - left
    val edge = minOf(width / 3, height / 2)
    val tip = wash.width / 11
    val top = ((size.height - height) / 2).roundToInt()
    fun slice(from: Int, length: Int, x: Int, w: Int) {
        drawImage(
            wash, srcOffset = IntOffset(from, 0), srcSize = IntSize(length, wash.height),
            dstOffset = IntOffset(x, top), dstSize = IntSize(w, height), alpha = alpha,
        )
    }
    slice(0, tip, left, edge)
    slice(tip, wash.width - 2 * tip, left + edge, width - 2 * edge)
    slice(wash.width - tip, tip, right - edge, edge)
}

/** 周一到周日的表头。 */
@Composable
private fun WeekdayHeader() {
    Row(modifier = Modifier.fillMaxWidth()) {
        DayOfWeek.entries.forEach { day ->
            Text(
                text = day.getDisplayName(TextStyle.SHORT, Locale.CHINA).takeLast(1),
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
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
    amount: BleedingAmount?,
    hasNote: Boolean,
    outside: Boolean,
    isEstimated: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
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
        if (!editor && amount != null) append("，出血量${amount.label}")
        if (hasNote) append("，有私密备注")
    }

    val dayColor = when {
        !enabled -> PillboxColor.OnSurfaceMuted.copy(alpha = .45f)
        isSelected -> Color.White
        outside -> PillboxColor.OnSurfaceMuted
        isBleeding -> PillboxColor.OnSurface
        isEstimated -> PillboxColor.PeriodOnContainer
        else -> PillboxColor.OnSurface
    }
    val diameter = with(LocalDensity.current) { maxOf(34.dp, 26.sp.toDp()).coerceAtMost(48.dp) }

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .selectable(selected = isSelected, enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(diameter)
                .clip(CircleShape)
                .background(if (isSelected) PillboxColor.JournalRose else Color.Transparent)
                .then(
                    if (isToday && !isSelected) {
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
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = FontFamily.Serif,
                fontSize = if (outside && !isSelected) 16.sp else 18.sp,
                lineHeight = 21.sp,
                color = dayColor,
                textAlign = TextAlign.Center,
            )
        }
        if (hasNote) {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 1.dp).size(6.dp)
                    .background(PillboxColor.JournalRose, CircleShape)
                    .border(1.dp, PillboxColor.Surface, CircleShape).testTag("note-marker"),
            )
        }
    }
}

/** 实际记录用连续色带表示，虚线表示估算。 */
@Composable
private fun CalendarLegend(
    showEstimate: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onToday: (() -> Unit)?,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(DesignR.drawable.journal_wash), null, Modifier.size(24.dp, 12.dp),
                contentScale = ContentScale.FillBounds, alpha = .72f)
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
        if (onToday != null) {
            TextButton(onClick = onToday, modifier = Modifier.heightIn(min = 48.dp)) { Text("回到今天") }
        }
        IconButton(modifier = Modifier.size(48.dp), onClick = onToggle) {
            Icon(
                if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                if (expanded) "切换至周历" else "切换至月历", tint = PillboxColor.OnSurfaceMuted,
            )
        }
    }
}

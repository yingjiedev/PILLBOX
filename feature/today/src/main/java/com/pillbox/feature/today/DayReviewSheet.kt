package com.pillbox.feature.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.component.PillboxEntryIcon
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusDayStat
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.period.PeriodDayReview
import com.pillbox.core.model.today.DayReview
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** 只展示所选本地日期的快照。跳转保留同一归属日，不在摘要里写入。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DayReviewSheet(
    review: DayReview,
    onOpenPill: (LocalDate) -> Unit,
    onOpenPeriod: (LocalDate) -> Unit,
    onOpenSymptom: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val date = review.date
    val scroll = key(date) { rememberScrollState() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        ),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = PillboxColor.Surface,
        scrimColor = Color(0x55422B4A),
        dragHandle = null,
    ) {
        Column(
            Modifier.fillMaxWidth().testTag("day-summary").semantics { paneTitle = "当天记录" }
                .background(Brush.verticalGradient(listOf(PillboxColor.BackgroundTop, PillboxColor.Surface)))
                .padding(horizontal = 20.dp).padding(top = 9.dp, bottom = 14.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(34.dp, 4.dp)
                .background(Color(0xFFD8CBD4), CircleShape))
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                FlowRow(
                    Modifier.weight(1f).testTag("day-summary-date").semantics(mergeDescendants = true) { heading() },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${date.year}年", style = MaterialTheme.typography.bodyLarge, color = PillboxColor.OnSurfaceMuted)
                    Text("${date.monthValue}月${date.dayOfMonth}日", style = MaterialTheme.typography.headlineMedium)
                    Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA),
                        color = PillboxColor.OnSurfaceMuted, style = MaterialTheme.typography.bodyLarge)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp).testTag("day-summary-close")) {
                    Icon(Icons.Outlined.Close, "关闭当天记录", tint = PillboxColor.OnSurfaceMuted)
                }
            }
            HorizontalDivider(color = PillboxColor.Divider)
            // 日期与关闭按钮留在滚动区上方，展开多项症状或放大字号时始终可操作。
            BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                val stacked = maxWidth < with(LocalDensity.current) { 16.sp.toDp() * 13 + 76.dp }
                Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                    MedicationLine(review, stacked) { onOpenPill(date) }
                    HorizontalDivider(color = PillboxColor.Divider)
                    val period = review.period
                    val canOpen = period != null && !review.isFuture
                    DayReviewLine("period", "经期", period?.bleedingLabel(), EntrySymbol.Period, stacked,
                        onClick = if (canOpen) ({ onOpenPeriod(date) }) else null)
                    DayReviewLine("symptoms", "症状", period?.symptomLabel(), EntrySymbol.Symptoms, stacked,
                        onClick = if (canOpen) ({ onOpenSymptom(date) }) else null)
                    val note = period?.let { if (it.hasNote) "有私密备注" else "无私密备注" }
                    DayReviewLine("note", "备注", note, EntrySymbol.Privacy, stacked)
                    DayReviewLine("focus", "专注", review.focus?.totalLabel(), EntrySymbol.Focus, stacked)
                }
            }
        }
    }
}

@Composable
private fun MedicationLine(review: DayReview, stacked: Boolean, onOpen: () -> Unit) {
    val state = when (val medication = review.medication) {
        is PillTodaySummary.Configured -> medication.state
        else -> {
            val value = when (medication) {
                PillTodaySummary.NotConfigured -> "未建立药板"
                PillTodaySummary.NoPlanForToday -> "当天没有服药计划"
                else -> null
            }
            DayReviewLine("medication", "药盒", value, EntrySymbol.Medbox, stacked)
            return
        }
    }
    val record = state.record
    val status = when (record) {
        is PillRecordState.Taken -> "已服用"
        PillRecordState.NotTaken -> "未服用"
        PillRecordState.NotRecorded -> if (review.isFuture) "计划中" else "未记录"
    }
    val link: @Composable () -> Unit = {
        TaskLink("查看药片", onOpen, Icons.Outlined.ChevronRight, Modifier.testTag("day-summary-pill"))
    }
    Column(
        Modifier.fillMaxWidth().testTag("day-summary-medication").semantics(mergeDescendants = true) {}
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillboxEntryIcon(EntrySymbol.Medbox)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("药盒 · $status", style = MaterialTheme.typography.titleMedium)
                DayReviewValue("第 ${state.pillIndex} 粒 · ${state.pillKind.label}")
                if (record is PillRecordState.Taken) {
                    // 补记可能发生在另一日，保留当时的时区偏移。
                    val actual = record.takenAt.atOffset(ZoneOffset.ofTotalSeconds(record.offsetMinutes * 60))
                    val pattern = if (actual.toLocalDate() == review.date) "HH:mm" else "uuuu年M月d日 HH:mm"
                    DayReviewValue("实际服用 ${actual.format(DateTimeFormatter.ofPattern(pattern, Locale.CHINA))}")
                }
            }
            if (!stacked) link()
        }
        if (stacked) link()
    }
}

@Composable
private fun DayReviewLine(
    tag: String,
    label: String,
    value: String?,
    symbol: EntrySymbol,
    stacked: Boolean,
    onClick: (() -> Unit)? = null,
) {
    val action = if (onClick == null) Modifier else Modifier.clip(MaterialTheme.shapes.small)
        .clickable(role = Role.Button, onClickLabel = "查看当天$label", onClick = onClick)
    Row(
        Modifier.fillMaxWidth().testTag("day-summary-$tag").then(action)
            .heightIn(min = 48.dp).padding(vertical = 6.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PillboxEntryIcon(symbol, enabled = value != null)
        if (stacked || (value?.length ?: 0) > 18) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                DayReviewValue(value)
            }
        } else {
            Text(label, style = MaterialTheme.typography.titleMedium)
            DayReviewValue(value, Modifier.weight(1f), TextAlign.End)
        }
        if (onClick != null) {
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = PillboxColor.OnSurfaceMuted)
        }
    }
}

@Composable
private fun DayReviewValue(value: String?, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    Text(
        value ?: "暂时无法读取", modifier, textAlign = align,
        style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant,
    )
}

private fun PeriodDayReview.bleedingLabel(): String {
    val day = bleedingDay
    val level = amount?.label
    // 删除区间后保留的出血量仍归原日，不能据此推算出血第几天。
    return when {
        day != null -> "出血第 $day 天 · ${level ?: "出血量未填"}"
        level != null -> "出血量 · $level"
        else -> "暂无出血记录"
    }
}

private fun PeriodDayReview.symptomLabel(): String = buildList {
    symptoms?.pain?.let { add(it.label) }
    symptoms?.mood?.let { add("心情${it.label}") }
    symptoms?.energy?.let { add("精力" + it.label.removePrefix("精力")) }
    symptoms?.sleep?.let { add("睡眠" + it.label.removePrefix("睡眠")) }
    commonSymptoms.sortedBy { it.ordinal }.forEach { add(it.label) }
}.joinToString(" · ").ifEmpty { "未填写" }

private fun FocusDayStat.totalLabel(): String {
    if (sessionCount == 0) return "暂无已完成的专注"
    val duration = if (totalSeconds in 1..59) "不足 1 分钟" else formatDuration(totalSeconds)
    return "$duration · $sessionCount 段"
}

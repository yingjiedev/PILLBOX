package com.pillbox.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.component.PageHeaderTopInset
import com.pillbox.core.designsystem.component.PillboxEntryIcon
import com.pillbox.core.designsystem.component.calendarPageInset
import com.pillbox.core.designsystem.component.pillboxPageScroll
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.navigation.PeriodSection
import com.pillbox.core.model.today.MedicationOverview
import com.pillbox.core.model.today.DayReview
import com.pillbox.core.model.today.TodayOverview
import com.pillbox.core.model.today.YesterdayPrompt
import java.time.LocalDate

private enum class DatePickerMode { BROWSE, BACKFILL }

/** 周历只负责定位。首页的摘要、打卡和撤销始终属于本地今天。 */
@Composable
fun TodayScreen(
    review: (LocalDate) -> DayReview,
    overview: TodayOverview,
    today: LocalDate,
    onCreateBoard: () -> Unit,
    onMarkTaken: () -> Unit,
    onUndo: () -> Unit,
    onStartFocus: () -> Unit,
    onOpenMedbox: () -> Unit,
    reminderWarning: String?,
    nextReminder: LocalDate?,
    onOpenReminder: () -> Unit,
    onOpenPillDate: (LocalDate) -> Unit,
    onViewYesterday: (YesterdayPrompt) -> Unit,
    onIgnoreYesterday: (YesterdayPrompt) -> Unit,
    onOpenPeriod: () -> Unit,
    onQuickPeriod: (LocalDate, PeriodSection) -> Unit,
    medicationError: String?,
    onOpenFocus: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    focusReady: Boolean = true,
    pillReady: Boolean = true,
    periodReady: Boolean = true,
) {
    var showQuickAdd by rememberSaveable { mutableStateOf(false) }
    var datePicker by rememberSaveable { mutableStateOf<DatePickerMode?>(null) }
    // 只保留选中的本地日期，返回时从各模块重新读取记录。
    var reviewDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val configured = overview.medication != MedicationOverview.NotConfigured

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val viewport = maxHeight
        val compact = viewport < 560.dp
        val artworkHeight = (viewport - 494.dp).coerceIn(88.dp, 186.dp)
        val twoColumns = periodReady && focusReady && maxWidth >= 344.dp && LocalDensity.current.fontScale <= 1.25f
        Column(
            modifier = Modifier.widthIn(max = 560.dp)
                .pillboxPageScroll(rememberScrollState())
                .padding(horizontal = calendarPageInset()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 让剩余高度留在插画、周历和卡片之间，保持卡片内部间距稳定。
            Column(
                Modifier.fillMaxWidth().heightIn(min = viewport)
                    .padding(top = PageHeaderTopInset, bottom = if (compact) 0.dp else 5.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    TodayHeader(
                        today, onOpenSettings, { showQuickAdd = true }, { datePicker = DatePickerMode.BROWSE },
                        artworkHeight = artworkHeight,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WeekDates(today, overview.thumbnail.takeIf { pillReady }) { reviewDate = it }
                    if (pillReady) {
                        TaskCard(Modifier.padding(top = if (compact) 0.dp else 10.dp)) {
                            Column(Modifier.padding(top = 4.dp, bottom = 9.dp)) {
                                MedicationTask(
                                    overview.medication, onMarkTaken, onUndo,
                                    if (configured) onOpenMedbox else onCreateBoard, reminderWarning, nextReminder, onOpenReminder,
                                    onOpenRecord = { onOpenPillDate(today) },
                                )
                                overview.yesterdayPrompt?.let { prompt ->
                                    YesterdayHint(prompt.date, { onViewYesterday(prompt) }, { onIgnoreYesterday(prompt) })
                                }
                                medicationError?.let {
                                    Text(
                                        it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                    val periodCard: @Composable (Modifier) -> Unit = { card ->
                        PeriodTask(card, overview.period, today, onOpenPeriod) {
                            onQuickPeriod(today, PeriodSection.BLEEDING)
                        }
                    }
                    val focusCard: @Composable (Modifier) -> Unit = { card ->
                        FocusTask(card, overview.focus, onOpenFocus, onStartFocus)
                    }
                    if (twoColumns) {
                        Row(
                            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val card = Modifier.weight(1f).fillMaxHeight()
                            periodCard(card)
                            focusCard(card)
                        }
                    } else {
                        if (periodReady) periodCard(Modifier)
                        if (focusReady) focusCard(Modifier)
                    }
                }
            }
            if (pillReady) {
                overview.backfillDate?.let { Backfill(it, onOpenPillDate) }
                overview.thumbnail?.let { BoardProgress(it, onOpenMedbox) }
            }
            if (focusReady) FocusDetails(overview.focus, overview.focusWeek)
        }
    }

    datePicker?.let { mode ->
        ChooseDate(
            today, overview.thumbnail.takeIf { pillReady },
            backfill = mode == DatePickerMode.BACKFILL,
            onDismiss = { datePicker = null },
        ) {
            datePicker = null
            if (mode == DatePickerMode.BACKFILL) onOpenPillDate(it) else reviewDate = it
        }
    }
    reviewDate?.let { date ->
        DayReviewSheet(
            review = review(date),
            onOpenPill = onOpenPillDate,
            onOpenPeriod = { onQuickPeriod(it, PeriodSection.BLEEDING) },
            onOpenSymptom = { onQuickPeriod(it, PeriodSection.SYMPTOMS) },
            onDismiss = { reviewDate = null },
        )
    }
    if (showQuickAdd) {
        QuickAddDialog(
            configured = configured,
            pillReady = pillReady,
            onDismiss = { showQuickAdd = false },
            onOpenMedbox = {
                showQuickAdd = false
                if (configured) datePicker = DatePickerMode.BACKFILL else onCreateBoard()
            },
            onOpenPeriod = {
                showQuickAdd = false
                onQuickPeriod(today, PeriodSection.BLEEDING)
            },
            onOpenSymptom = {
                showQuickAdd = false
                onQuickPeriod(today, PeriodSection.SYMPTOMS)
            },
        )
    }
}

/**
 * 快速记录入口。
 *
 * 补记服药、记录经期与症状快记都在各自模块里完成，
 * 这里只提供入口，不复制记录逻辑（约定 §3.1）。
 */
@Composable
private fun QuickAddDialog(
    configured: Boolean,
    pillReady: Boolean,
    onDismiss: () -> Unit,
    onOpenMedbox: () -> Unit,
    onOpenPeriod: () -> Unit,
    onOpenSymptom: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PillboxColor.Surface,
        title = { Text("快速记录", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickAction(
                    if (configured) "补记服药" else "建立药板",
                    EntrySymbol.Medbox, onOpenMedbox, enabled = pillReady,
                )
                QuickAction("记录经期", EntrySymbol.Period, onOpenPeriod)
                QuickAction("记录症状", EntrySymbol.Symptoms, onOpenSymptom)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun QuickAction(label: String, icon: EntrySymbol, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        PillboxEntryIcon(icon, enabled)
        Text(
            label, Modifier.weight(1f).padding(horizontal = 12.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) PillboxColor.OnSurface else PillboxColor.OnSurfaceMuted,
        )
        Icon(Icons.Outlined.ChevronRight, null, tint = PillboxColor.OnSurfaceVariant)
    }
}

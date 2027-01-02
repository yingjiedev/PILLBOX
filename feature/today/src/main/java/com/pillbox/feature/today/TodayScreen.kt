package com.pillbox.feature.today

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.component.PageHeaderTopInset
import com.pillbox.core.designsystem.component.PillboxEntryIcon
import com.pillbox.core.designsystem.component.calendarPageInset
import com.pillbox.core.designsystem.component.pillboxPageScroll
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusGoal
import com.pillbox.core.model.focus.RunningState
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
    visibleCards: List<TodayCard> = TodayCard.entries,
    hideToday: Boolean = false,
    dailyGoal: FocusGoal = FocusGoal(),
) {
    // 私密模式只需要日期、入口和排列。摘要、可写操作和已展开的对话框都不进入组合树。
    if (hideToday) {
        PrivateToday(today, visibleCards, onOpenSettings, onOpenMedbox, onOpenPeriod, onOpenFocus, modifier)
        return
    }
    var showQuickAdd by rememberSaveable { mutableStateOf(false) }
    var datePicker by rememberSaveable { mutableStateOf<DatePickerMode?>(null) }
    // 只保留选中的本地日期，返回时从各模块重新读取记录。
    var reviewDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val configured = overview.medication != MedicationOverview.NotConfigured
    val cards = visibleCards.distinct().filter { card ->
        when (card) {
            TodayCard.MEDBOX -> pillReady
            TodayCard.PERIOD -> periodReady
            TodayCard.FOCUS -> focusReady
        }
    }

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val viewport = maxHeight
        val compact = viewport < 560.dp
        val artworkHeight = (viewport - 494.dp).coerceIn(88.dp, 186.dp)
        val twoColumns = maxWidth >= 344.dp && LocalDensity.current.fontScale <= 1.25f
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
                verticalArrangement = if (visibleCards.size < 2) Arrangement.spacedBy(12.dp) else Arrangement.SpaceBetween,
            ) {
                Column {
                    TodayHeader(
                        today, onOpenSettings, { showQuickAdd = true }, { datePicker = DatePickerMode.BROWSE },
                        artworkHeight = artworkHeight,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WeekDates(today, overview.thumbnail.takeIf { TodayCard.MEDBOX in cards }) { reviewDate = it }
                    // 隐藏摘要不会终止计时，也不应让已经开启的提醒静默失败。
                    if (pillReady && TodayCard.MEDBOX !in cards) {
                        val dose = overview.medication as? MedicationOverview.Scheduled
                        if (dose?.reminderTime != null && reminderWarning != null) {
                            TextButton(
                                onClick = onOpenReminder,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("today-home-reminder")
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("服药提醒", color = PillboxColor.OnSurface)
                                    Text(reminderWarning, color = MaterialTheme.colorScheme.error)
                                }
                                Icon(Icons.Outlined.ChevronRight, null)
                            }
                        }
                        medicationError?.let { MedicationFailure(it) }
                    }
                    if (focusReady && TodayCard.FOCUS !in cards) {
                        overview.focus.running?.let { session ->
                            TaskLink(
                                if (session.state == RunningState.PAUSED) "专注已暂停，返回计时" else "专注进行中，返回计时",
                                onOpenFocus, Icons.Outlined.ChevronRight, Modifier.fillMaxWidth().testTag("today-home-running"),
                            )
                        }
                    }
                    if (visibleCards.isEmpty()) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("已隐藏全部卡片", color = PillboxColor.OnSurfaceMuted)
                            TextButton(onOpenSettings, Modifier.testTag("today-home-restore").heightIn(min = 48.dp)) {
                                Text("前往设置整理卡片")
                            }
                        }
                    }
                    TodayCardRows(cards, twoColumns) { card, layout ->
                        val item = layout.testTag("today-home-${card.name}")
                        when (card) {
                            TodayCard.MEDBOX -> {
                                val gap = if (!compact && cards.first() == card) 10.dp else 0.dp
                                TaskCard(item.padding(top = gap)) {
                                    Column(Modifier.padding(top = 4.dp, bottom = 9.dp)) {
                                        MedicationTask(
                                            overview.medication, onMarkTaken, onUndo,
                                            if (configured) onOpenMedbox else onCreateBoard,
                                            reminderWarning, nextReminder, onOpenReminder,
                                            onOpenRecord = { onOpenPillDate(today) },
                                        )
                                        overview.yesterdayPrompt?.let { prompt ->
                                            YesterdayHint(prompt.date, { onViewYesterday(prompt) }, { onIgnoreYesterday(prompt) })
                                        }
                                        medicationError?.let { MedicationFailure(it) }
                                    }
                                }
                            }
                            TodayCard.PERIOD -> PeriodTask(item, overview.period, today, onOpenPeriod) {
                                onQuickPeriod(today, PeriodSection.BLEEDING)
                            }
                            TodayCard.FOCUS -> FocusTask(item, overview.focus, dailyGoal, onOpenFocus, onStartFocus)
                        }
                    }
                }
            }
            cards.forEach { card ->
                when (card) {
                    TodayCard.MEDBOX -> {
                        overview.backfillDate?.let { Backfill(it, onOpenPillDate) }
                        overview.thumbnail?.let { BoardProgress(it, onOpenMedbox) }
                    }
                    TodayCard.FOCUS -> FocusDetails(overview.focus, overview.focusWeek)
                    TodayCard.PERIOD -> Unit
                }
            }
        }
    }

    datePicker?.let { mode ->
        ChooseDate(
            today, overview.thumbnail.takeIf { TodayCard.MEDBOX in cards || (pillReady && mode == DatePickerMode.BACKFILL) },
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

@Composable
private fun PrivateToday(
    today: LocalDate,
    visibleCards: List<TodayCard>,
    onOpenSettings: () -> Unit,
    onOpenMedbox: () -> Unit,
    onOpenPeriod: () -> Unit,
    onOpenFocus: () -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize().testTag("today-private"), contentAlignment = Alignment.TopCenter) {
        val artworkHeight = (maxHeight - 494.dp).coerceIn(88.dp, 186.dp)
        Column(
            Modifier.widthIn(max = 560.dp).pillboxPageScroll(rememberScrollState())
                .padding(horizontal = calendarPageInset()).padding(top = PageHeaderTopInset, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                TodayHeader(today, onOpenSettings, onQuick = null, onChooseDate = null, artworkHeight = artworkHeight)
            }
            visibleCards.distinct().forEach { card ->
                val (symbol, title, open) = when (card) {
                    TodayCard.MEDBOX -> Triple(EntrySymbol.Medbox, "药盒", onOpenMedbox)
                    TodayCard.PERIOD -> Triple(EntrySymbol.Period, "经期", onOpenPeriod)
                    TodayCard.FOCUS -> Triple(EntrySymbol.Focus, "专注", onOpenFocus)
                }
                TaskCard(
                    Modifier.testTag("today-private-${card.name}").clip(MaterialTheme.shapes.medium)
                        .clickable(role = Role.Button, onClickLabel = "打开$title", onClick = open),
                ) {
                    TaskTitle(symbol, title, Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }
            }
        }
    }
}

/** 只合并相邻的小卡，药盒始终独占一行。 */
@Composable
private fun TodayCardRows(
    cards: List<TodayCard>,
    twoColumns: Boolean,
    content: @Composable (TodayCard, Modifier) -> Unit,
) {
    var index = 0
    while (index < cards.size) {
        val first = cards[index]
        val next = cards.getOrNull(index + 1)
        if (twoColumns && first != TodayCard.MEDBOX && next != null && next != TodayCard.MEDBOX) {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val cell = Modifier.weight(1f).fillMaxHeight()
                content(first, cell)
                content(next, cell)
            }
            index += 2
        } else {
            content(first, Modifier)
            index++
        }
    }
}

@Composable
private fun MedicationFailure(message: String) {
    Text(
        message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
    )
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

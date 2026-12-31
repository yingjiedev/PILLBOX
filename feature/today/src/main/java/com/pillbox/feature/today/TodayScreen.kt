package com.pillbox.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.WaterDrop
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.pillboxPageScroll
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.calendarPageInset
import com.pillbox.core.designsystem.component.pillboxShadow
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.navigation.PeriodSection
import com.pillbox.core.model.today.MedicationOverview
import com.pillbox.core.model.today.TodayOverview
import java.time.LocalDate

private enum class DatePickerMode { BROWSE, BACKFILL }

/** 周历只负责定位。首页的摘要、打卡和撤销始终属于本地今天。 */
@Composable
fun TodayScreen(
    overview: TodayOverview,
    today: LocalDate,
    onCreateBoard: () -> Unit,
    onMarkTaken: () -> Unit,
    onUndo: () -> Unit,
    onStartFocus: () -> Unit,
    onOpenMedbox: () -> Unit,
    reminderWarning: String?,
    onOpenReminder: () -> Unit,
    onOpenPillDate: (LocalDate) -> Unit,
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
    val configured = overview.medication != MedicationOverview.NotConfigured

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val viewport = maxHeight
        val compact = viewport < 560.dp
        // 短屏优先给日期、三行操作和系统安全区留出空间。
        val artworkHeight = (viewport - 374.dp).coerceIn(88.dp, 186.dp)
        val taskSpacing = ((viewport - 442.dp) / 10).coerceIn(6.dp, 23.dp)
        Column(
            modifier = Modifier.widthIn(max = 560.dp)
                .pillboxPageScroll(rememberScrollState())
                .padding(horizontal = calendarPageInset()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 让剩余高度留在插画、周历和卡片之间，避免长屏把药盒这一行单独撑开。
            Column(
                Modifier.fillMaxWidth().heightIn(min = viewport)
                    .padding(top = if (compact) 0.dp else 8.dp, bottom = if (compact) 0.dp else 19.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    TodayHeader(
                        today, onOpenSettings, { showQuickAdd = true }, { datePicker = DatePickerMode.BROWSE },
                        artworkHeight = artworkHeight,
                    )
                }
                WeekDates(today, overview.thumbnail.takeIf { pillReady }, onOpenPillDate)
                if (pillReady || periodReady || focusReady) {
                    PillboxCard(Modifier.pillboxShadow(MaterialTheme.shapes.large)) {
                        Column(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(top = if (compact) 2.dp else 9.dp, bottom = if (compact) 6.dp else 18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (pillReady) {
                                MedicationTask(
                                    overview.medication, onMarkTaken, onUndo,
                                    if (configured) onOpenMedbox else onCreateBoard, reminderWarning, onOpenReminder,
                                )
                                medicationError?.let {
                                    Text(
                                        it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            // 药盒操作自身已为铃铛和撤销保留 48 dp，下面两行按正文留白。
                            if (periodReady || focusReady) {
                                Column(verticalArrangement = Arrangement.spacedBy(taskSpacing)) {
                                    if (periodReady) {
                                        PeriodTask(overview.period, today, onOpenPeriod) {
                                            onQuickPeriod(today, PeriodSection.BLEEDING)
                                        }
                                    }
                                    if (focusReady) FocusTask(overview.focus, onOpenFocus, onStartFocus)
                                }
                            }
                        }
                    }
                }
            }
            if (pillReady) {
                overview.medication.backfillDate?.let { Backfill(it, onOpenPillDate) }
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
            onOpenPillDate(it)
        }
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
                    Icons.Outlined.DateRange, onOpenMedbox, enabled = pillReady,
                )
                QuickAction("记录经期", Icons.Outlined.WaterDrop, onOpenPeriod)
                QuickAction("记录症状", Icons.Outlined.Edit, onOpenSymptom)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun QuickAction(label: String, icon: ImageVector, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(icon, null)
        Text(
            label, Modifier.weight(1f).padding(horizontal = 12.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) PillboxColor.OnSurface else PillboxColor.OnSurfaceMuted,
        )
        Icon(Icons.Outlined.ChevronRight, null, tint = PillboxColor.OnSurfaceVariant)
    }
}

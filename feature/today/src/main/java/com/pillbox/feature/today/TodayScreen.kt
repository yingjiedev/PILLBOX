package com.pillbox.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.today.TodayOverview
import java.time.LocalDate

/** 周历只负责定位。首页的摘要、打卡和撤销始终属于本地今天。 */
@Composable
fun TodayScreen(
    overview: TodayOverview,
    today: LocalDate,
    onMarkTaken: () -> Unit,
    onUndo: () -> Unit,
    onStartFocus: () -> Unit,
    onOpenMedbox: () -> Unit,
    onOpenPillDate: (LocalDate) -> Unit,
    onOpenPeriod: () -> Unit,
    onOpenSymptom: (LocalDate) -> Unit,
    onOpenFocus: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    focusReady: Boolean = true,
    pillReady: Boolean = true,
    periodReady: Boolean = true,
) {
    var showQuickAdd by rememberSaveable { mutableStateOf(false) }

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val compact = maxHeight < 630.dp
        val gap = if (compact) 6.dp else 16.dp
        Column(
            modifier = Modifier.widthIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = if (compact) 0.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            TodayCalendar(
                today = today,
                onOpenDate = onOpenPillDate,
                onSettings = onOpenSettings,
                onAdd = { showQuickAdd = true },
            )
            if (pillReady) {
                MedicationCard(overview.medication, onMarkTaken, onUndo, onOpenMedbox, onOpenPillDate)
                overview.thumbnail?.let { BoardProgress(it, onOpenMedbox) }
            }
            SummaryTiles(
                period = overview.period.takeIf { periodReady },
                focus = overview.focus.takeIf { focusReady },
                onOpenPeriod = onOpenPeriod,
                onOpenFocus = onOpenFocus,
                onStartFocus = onStartFocus,
            )
            if (focusReady) FocusDetails(overview.focus, overview.focusWeek)
        }
    }

    if (showQuickAdd) {
        QuickAddDialog(
            onDismiss = { showQuickAdd = false },
            onOpenMedbox = {
                showQuickAdd = false
                onOpenMedbox()
            },
            onOpenPeriod = {
                showQuickAdd = false
                onOpenPeriod()
            },
            onOpenSymptom = {
                showQuickAdd = false
                onOpenSymptom(today)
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
    onDismiss: () -> Unit,
    onOpenMedbox: () -> Unit,
    onOpenPeriod: () -> Unit,
    onOpenSymptom: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("快速记录") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "补记服药请在药盒中选择日期后记录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                TextButton(onClick = onOpenMedbox) { Text("补记服药") }
                TextButton(onClick = onOpenPeriod) { Text("记录经期") }
                TextButton(onClick = onOpenSymptom) { Text("记录症状") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

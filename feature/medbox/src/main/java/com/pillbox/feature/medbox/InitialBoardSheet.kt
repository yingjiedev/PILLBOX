package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.CalendarDateDialog
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.InitialBoardPlan
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.medbox.initialBoardPlan
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InitialBoardSheet(today: LocalDate, module: PillboxService, onClose: () -> Unit, onSaved: () -> Unit) {
    var date by rememberSaveable { mutableStateOf(today) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var index by rememberSaveable { mutableIntStateOf(1) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val plan = initialBoardPlan(date, index)
    val continuous = plan?.canContinue(today) == true

    ModalBottomSheet(
        onDismissRequest = onClose,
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
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFFFFF0F5), Color.White)))
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp),
        ) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(34.dp, 4.dp)
                    .background(Color(0xFFDAC8D0), CircleShape))
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("建立药板", Modifier.weight(1f).semantics { heading() },
                        fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, "关闭建立药板", tint = PillboxColor.OnSurfaceMuted)
                    }
                }
                StartDate(date, today, plan, index) { picking = true }
                HorizontalDivider(color = Color(0xFFECDCE4))
                PillPosition(index) {
                    index = it
                    error = null
                }
                HorizontalDivider(color = Color(0xFFECDCE4))
                if (plan != null) {
                    PlanSummary(plan, today, continuous)
                }
            }
            val message = if (plan == null) "整板日期超出范围，请调整日期或粒序。" else error
            if (message != null) {
                Text(message, Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Assertive },
                    color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = {
                    error = module.createBoard(date, index, continuous).errorText()
                    if (error == null) onSaved()
                },
                enabled = plan != null,
                shape = CircleShape,
                modifier = Modifier.padding(top = 20.dp).fillMaxWidth().heightIn(min = 52.dp),
            ) { Text("保存药板", fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
    if (picking) {
        CalendarDateDialog(
            title = "选择开始记录日期",
            initial = date,
            onDismiss = { picking = false },
            onConfirm = {
                date = it
                error = null
                picking = false
            },
        )
    }
}

@Composable
private fun StartDate(date: LocalDate, today: LocalDate, plan: InitialBoardPlan?, index: Int, onClick: () -> Unit) {
    val weekday = "周" + "一二三四五六日"[date.dayOfWeek.value - 1]
    val caption = when {
        date == today -> "今天 · $weekday"
        date.year != today.year -> "${date.year}年 · $weekday"
        else -> weekday
    }
    val largeText = LocalDensity.current.fontScale > 1.3f
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = if (largeText) 6.dp else 16.dp)) {
        val compact = maxWidth < 314.dp || LocalDensity.current.fontScale > 1.1f
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick)
                    .clearAndSetSemantics {
                        contentDescription = "选择开始记录日期"
                        stateDescription = "${date.year}年${date.recordLabel(date)}，$weekday"
                    },
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text("开始记录日期", color = PillboxColor.OnSurfaceMuted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (largeText) {
                        Text(date.recordLabel(date), Modifier.weight(1f, fill = false),
                            color = PillboxColor.JournalDate, fontSize = 23.sp, lineHeight = 32.sp)
                    } else {
                        PocketDate(date)
                    }
                    Icon(Icons.Outlined.DateRange, null, Modifier.size(22.dp), tint = PillboxColor.OnSurfaceMuted)
                }
                Text(caption, color = PillboxColor.OnSurfaceMuted, style = MaterialTheme.typography.bodyMedium)
            }
            if (plan != null && !compact) MiniPocket(plan.startDate, Modifier.fillMaxWidth(.46f), index)
        }
    }
}

@Composable
private fun PillPosition(index: Int, onChange: (Int) -> Unit) {
    val largeText = LocalDensity.current.fontScale > 1.3f
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = if (largeText) 8.dp else 14.dp)) {
        val stacked = maxWidth < 312.dp || LocalDensity.current.fontScale > 1.1f
        val label = "当天从第几粒开始？"
        val style = MaterialTheme.typography.titleMedium
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (stacked) Text(label, style = style)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!stacked) Text(label, Modifier.weight(1f), style = style)
                Row(
                    Modifier.background(Color(0xFFFBE7F0), CircleShape),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val colors = IconButtonDefaults.iconButtonColors(contentColor = PillboxColor.Accent)
                    IconButton(
                        onClick = { onChange(index - 1) }, enabled = index > 1,
                        modifier = Modifier.size(48.dp), colors = colors,
                    ) {
                        Icon(Icons.Outlined.Remove, "减少一粒")
                    }
                    Text(
                        "$index",
                        Modifier.widthIn(min = 54.dp).background(Color(0xFFFFF6FA), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                            .clearAndSetSemantics {
                                contentDescription = "当天第 $index 粒"
                                liveRegion = LiveRegionMode.Polite
                            },
                        fontFamily = FontFamily.Serif, fontSize = 21.sp, lineHeight = 28.sp,
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    )
                    IconButton(
                        onClick = { onChange(index + 1) }, enabled = index < PillBoard.DEFAULT_PILL_COUNT,
                        modifier = Modifier.size(48.dp), colors = colors,
                    ) { Icon(Icons.Outlined.Add, "增加一粒") }
                }
            }
        }
    }
}

@Composable
private fun PlanSummary(plan: InitialBoardPlan, today: LocalDate, continuous: Boolean) {
    val start = plan.startDate
    val end = plan.endDate
    val crossYear = start.year != end.year
    val from = start.recordLabel(if (crossYear) end else today)
    val through = end.recordLabel(if (crossYear) start else end)
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            val scale = LocalDensity.current.fontScale
            val stacked = scale > 1.15f || (crossYear && (maxWidth < 314.dp || scale > 1f))
            val style = MaterialTheme.typography.titleMedium
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("本板日期", color = PillboxColor.OnSurfaceMuted, style = MaterialTheme.typography.bodyMedium)
                    val separator = if (scale > 1.3f && (crossYear || start.year != today.year)) "\n至 " else " — "
                    Text("$from$separator$through", style = style)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("本板日期", color = PillboxColor.OnSurfaceMuted)
                    Text("$from — $through", style = style, fontSize = if (crossYear) 14.sp else 16.sp)
                }
            }
        }
        val hint = when {
            continuous -> "每板自动接续，可在药盒关闭。不会自动打卡。"
            end < today -> "本板已结束，不会自动接续或打卡。"
            else -> "仅建立本板计划，不会自动打卡。"
        }
        Text(hint, color = PillboxColor.OnSurfaceMuted, style = MaterialTheme.typography.bodyMedium)
    }
}

package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** 滚轮只编辑草稿。已有记录限定最早日期，关闭时保持核对页原值。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LastDateSheet(
    first: LocalDate,
    last: LocalDate,
    earliest: LocalDate,
    selected: LocalDate,
    today: LocalDate,
    onDismiss: () -> Unit,
    onSelect: (LocalDate) -> Unit,
) {
    val lower = maxOf(first, earliest)
    val minIndex = ChronoUnit.DAYS.between(first, lower.coerceAtMost(last)).toInt()
    val count = ChronoUnit.DAYS.between(first, last).toInt() + 1
    val initial = ChronoUnit.DAYS.between(first, selected.coerceIn(first, last)).toInt()
    val wheel = key(first, last, selected) { rememberLazyListState(maxOf(initial, minIndex)) }
    val center by remember(wheel) {
        derivedStateOf {
            val layout = wheel.layoutInfo
            val middle = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index
                ?: wheel.firstVisibleItemIndex
        }
    }
    val moving = wheel.isScrollInProgress
    // 拖动中可查看锁定的日期。松手后回到可选范围，同时校正辅助功能翻页留下的偏移。
    LaunchedEffect(wheel, moving, center, minIndex) {
        if (!moving && (center < minIndex || wheel.firstVisibleItemScrollOffset != 0)) {
            wheel.scrollToItem(maxOf(center, minIndex))
        }
    }
    val date = first.plusDays(maxOf(center, minIndex).toLong())
    val ready = !moving && center >= minIndex && date in lower..last

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false,
        dragHandle = null,
        containerColor = PillboxColor.BackgroundTop,
        scrimColor = Color(0x55261823),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(36.dp, 4.dp).background(PillboxColor.Track, CircleShape))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Box(Modifier.size(36.dp).background(PillboxColor.Divider, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, "关闭日期选择", tint = PillboxColor.OnSurface)
                    }
                }
                Column(Modifier.weight(1f).padding(top = 8.dp)) {
                    Text(
                        if (LocalDensity.current.fontScale > 1.5f) "最后记录日" else "修改最后记录日",
                        Modifier.semantics { heading() },
                        fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = PillboxColor.OnSurface,
                    )
                    Text(
                        if (lower > last) "已有记录超出本板范围，无法修改。"
                        else "可选 ${lower.recordLabel(today)} 至 ${last.recordLabel(today)}",
                        fontSize = 14.sp, lineHeight = 21.sp, color = PillboxColor.OnSurfaceVariant,
                    )
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val density = LocalDensity.current
                val stacked = maxWidth < with(density) { 18.sp.toDp() * 15 + 16.dp }
                val rowHeight = with(density) {
                    val content = 28.sp.toDp() + if (stacked) 21.sp.toDp() else 0.dp
                    maxOf(48.dp, content + if (stacked) 24.dp else 8.dp).roundToPx().toDp()
                }
                val paddingRows = if (stacked) 1 else 2
                Box(
                    Modifier.fillMaxWidth().height(rowHeight)
                        .background(PillboxColor.JournalSelection, RoundedCornerShape(26.dp)),
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(rowHeight * (paddingRows * 2 + 1))
                        .selectableGroup().semantics { contentDescription = "最后记录日滚轮" },
                    state = wheel,
                    contentPadding = PaddingValues(vertical = rowHeight * paddingRows),
                    flingBehavior = rememberSnapFlingBehavior(wheel),
                ) {
                    items(count) { index ->
                        val day = first.plusDays(index.toLong())
                        val allowed = day >= lower
                        val active = allowed && center == index
                        val color = when {
                            !allowed -> PillboxColor.ControlOutline
                            active -> PillboxColor.Accent
                            abs(center - index) == 1 -> PillboxColor.OnSurface
                            else -> PillboxColor.OnSurfaceMuted
                        }
                        var focused by remember { mutableStateOf(false) }
                        Box(
                            Modifier.fillMaxWidth().height(rowHeight)
                                .onFocusChanged { focused = it.isFocused }
                                .then(if (focused) Modifier.border(2.dp, PillboxColor.Accent, RoundedCornerShape(26.dp)) else Modifier)
                                .selectable(selected = active, enabled = allowed, role = Role.RadioButton) {
                                    if (allowed) wheel.requestScrollToItem(index)
                                }
                                .semantics {
                                    contentDescription = day.toString()
                                    if (!allowed) stateDescription = "之后仍有记录，不能提前至这一天"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            LastDateLabel(day, day == today, !allowed, active, stacked, color)
                        }
                    }
                }
            }
            Button(
                onClick = { if (ready) onSelect(date) },
                enabled = ready,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PillboxColor.Accent, contentColor = PillboxColor.OnAccent),
            ) {
                Text(
                    "使用 ${date.recordLabel(today)}", fontSize = 19.sp, lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun LastDateLabel(
    date: LocalDate,
    isToday: Boolean,
    locked: Boolean,
    active: Boolean,
    stacked: Boolean,
    color: Color,
) {
    val label = "${date.monthValue}月${date.dayOfMonth}日"
    val weekday = "周${"一二三四五六日"[date.dayOfWeek.value - 1]}"
    val weight = if (active) FontWeight.Bold else FontWeight.Normal
    val status: @Composable () -> Unit = {
        if (locked) {
            Icon(Icons.Outlined.Lock, null, Modifier.size(16.dp), tint = color)
            Text("不可选", color = color, fontSize = 14.sp, lineHeight = 21.sp)
        } else if (isToday) {
            Text("今天", color = color, fontWeight = weight, fontSize = 16.sp, lineHeight = 21.sp)
        }
    }
    if (stacked) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = color, fontWeight = weight, fontSize = if (active) 21.sp else 18.sp, lineHeight = 28.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(weekday, color = color, fontWeight = weight, fontSize = 14.sp, lineHeight = 21.sp)
                status()
            }
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, Modifier.weight(.43f), color = color, fontWeight = weight,
                fontSize = if (active) 23.sp else 18.sp, lineHeight = 28.sp, textAlign = TextAlign.End,
            )
            Text(
                weekday, Modifier.weight(.22f), color = color, fontWeight = weight,
                fontSize = 16.sp, lineHeight = 21.sp, textAlign = TextAlign.Center,
            )
            Row(Modifier.weight(.35f), verticalAlignment = Alignment.CenterVertically) { status() }
        }
    }
}

package com.pillbox.feature.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.theme.PillboxColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class TodayCard { MEDBOX, PERIOD, FOCUS }

/** 草稿只包含在今日显示的卡片，空列表表示全部隐藏。只有点「完成」才尝试写入。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodayCardSheet(
    initial: List<TodayCard>,
    onSave: suspend (List<TodayCard>) -> Boolean,
    onDismiss: () -> Unit,
) {
    var visible by remember { mutableStateOf(initial.distinct()) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val hidden = TodayCard.entries.filterNot { it in visible }

    fun update(cards: List<TodayCard>) {
        if (saving) return
        visible = cards
        failed = false
    }

    fun move(card: TodayCard, offset: Int) {
        val index = visible.indexOf(card)
        val target = index + offset
        if (index >= 0 && target in visible.indices) {
            update(visible.toMutableList().apply { add(target, removeAt(index)) })
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !saving },
        ),
        sheetGesturesEnabled = !saving,
        dragHandle = null,
        modifier = Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        ),
        containerColor = PillboxColor.BackgroundTop,
    ) {
        Column(
            Modifier.fillMaxWidth().testTag("today-card-sheet").semantics { paneTitle = "整理今日卡片" }
                .verticalScroll(scroll).padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 22.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(34.dp, 4.dp)
                .background(PillboxColor.Track, CircleShape))
            Spacer(Modifier.height(10.dp))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text("整理今日卡片", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                TextButton(
                    onClick = { update(TodayCard.entries) },
                    enabled = !saving,
                    modifier = Modifier.testTag("today-card-reset").heightIn(min = 48.dp),
                ) {
                    Text("恢复默认", color = PillboxColor.JournalRose)
                }
            }
            Text(
                "隐藏卡片后，记录和提醒仍会保留。",
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceMuted,
            )
            Spacer(Modifier.height(16.dp))
            CardGroupTitle("在今日显示")
            if (visible.isEmpty()) {
                Text("已全部隐藏", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceMuted)
            }
            visible.forEachIndexed { index, card ->
                key(card) {
                    CardOrderRow(
                        card = card,
                        enabled = !saving,
                        index = index,
                        count = visible.size,
                        onMove = { move(card, it) },
                        onToggle = { update(visible - card) },
                    )
                }
            }
            CardGroupTitle("已隐藏")
            if (hidden.isEmpty()) {
                Text("暂无隐藏卡片", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceMuted)
            }
            hidden.forEach { card ->
                key(card) {
                    CardOrderRow(card = card, enabled = !saving, onToggle = { if (card !in visible) update(visible + card) })
                }
            }
            Spacer(Modifier.height(18.dp))
            if (failed) {
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    scroll.scrollTo(scroll.maxValue)
                }
                Text(
                    "保存失败，请重试。",
                    Modifier.testTag("today-card-error").semantics { liveRegion = LiveRegionMode.Assertive },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Button(
                enabled = !saving,
                onClick = save@{
                    if (saving) return@save
                    saving = true
                    val draft = visible.toList()
                    scope.launch {
                        val saved = try {
                            onSave(draft)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            false
                        } finally {
                            saving = false
                        }
                        if (saved) onDismiss() else failed = true
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("today-card-done").heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PillboxColor.JournalRose),
            ) {
                Text(when {
                    saving -> "正在保存"
                    failed -> "重试保存"
                    else -> "完成"
                })
            }
        }
    }
}

@Composable
private fun CardGroupTitle(label: String) {
    Text(
        label, Modifier.padding(vertical = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge, color = PillboxColor.OnSurfaceMuted,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardOrderRow(
    card: TodayCard,
    enabled: Boolean,
    index: Int = -1,
    count: Int = 0,
    onMove: (Int) -> Unit = {},
    onToggle: () -> Unit,
) {
    val (icon, label) = when (card) {
        TodayCard.MEDBOX -> EntrySymbol.Medbox to "药盒"
        TodayCard.PERIOD -> EntrySymbol.Period to "经期"
        TodayCard.FOCUS -> EntrySymbol.Focus to "专注"
    }
    val visible = index >= 0
    val action = if (visible) "隐藏" else "显示"
    val tag = if (visible) "hide" else "show"
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("today-card-row-${card.name}")
            .background(PillboxColor.Surface, MaterialTheme.shapes.medium)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        TaskTitle(
            icon, label,
            Modifier.semantics(mergeDescendants = true) {
                stateDescription = if (visible) "第 ${index + 1} 位，共 $count 张" else "已隐藏"
                liveRegion = LiveRegionMode.Polite
            },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (visible) {
                IconButton(
                    onClick = { onMove(-1) },
                    modifier = Modifier.size(48.dp).testTag("today-card-up-${card.name}"),
                    enabled = enabled && index > 0,
                ) {
                    Icon(Icons.Outlined.ArrowUpward, "上移$label")
                }
                IconButton(
                    onClick = { onMove(1) },
                    modifier = Modifier.size(48.dp).testTag("today-card-down-${card.name}"),
                    enabled = enabled && index < count - 1,
                ) {
                    Icon(Icons.Outlined.ArrowDownward, "下移$label")
                }
            }
            TextButton(
                onClick = onToggle,
                enabled = enabled,
                modifier = Modifier.testTag("today-card-$tag-${card.name}")
                    .semantics { contentDescription = "$action$label" }.heightIn(min = 48.dp),
            ) {
                Text(action, color = PillboxColor.JournalRose)
            }
        }
    }
}

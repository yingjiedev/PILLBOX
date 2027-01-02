package com.pillbox.feature.period

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.YearMonthPickerDialog
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.healthui.HealthKnowledgeAction
import com.pillbox.core.model.health.HealthTopic
import com.pillbox.core.model.health.showPainEducation
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.label
import com.pillbox.core.model.contract.levelOf
import com.pillbox.core.model.contract.levels
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.CommonSymptomPreferences
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.SymptomDay
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch

/** 只读写月历选中的日期。选中态以已存记录为准，写入失败时保留原值。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SymptomPanel(
    date: LocalDate,
    today: LocalDate,
    onSelectMonth: (YearMonth) -> Unit,
    symptom: SymptomDay?,
    error: String?,
    onRetrySave: (() -> Unit)?,
    saved: Boolean,
    change: SymptomChange?,
    commonSymptoms: Set<CommonSymptom>,
    preferences: CommonSymptomPreferences,
    onPreferences: (CommonSymptomPreferences) -> Boolean,
    onCommonChange: (CommonSymptom, Boolean) -> Unit,
    onUndo: () -> Unit,
    onSelect: (SymptomField, SymptomLevel?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = Color(0xFFFFFBFC),
        scrimColor = Color(0xFF361629).copy(alpha = .41f),
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth().semantics { paneTitle = "状态快记" }) {
            Spacer(
                Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp)
                    .size(32.dp, 4.dp).background(Color(0xFFCABDC6), RoundedCornerShape(2.dp)),
            )
            SymptomHeader(date, today, keyboard, showPainEducation(symptom?.pain, date, today), onSelectMonth) {
                scope.launch {
                    sheet.hide()
                    if (!sheet.isVisible) onDismiss()
                }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
            ) {
                if (date <= today) {
                    SymptomField.entries.forEachIndexed { index, field ->
                        if (index > 0) HorizontalDivider(color = Color(0xFFE2D7DF))
                        SymptomFieldRow(field, symptom?.levelOf(field)) { onSelect(field, it) }
                    }
                    HorizontalDivider(color = Color(0xFFE2D7DF))
                    key(date) {
                        CommonSymptoms(commonSymptoms, preferences, onCommonChange, onPreferences)
                    }
                } else {
                    Text(
                        "${formatDay(date)}还没到，未来日期不能提前填写快记。",
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        color = PillboxColor.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (error != null || onRetrySave != null) {
                // 后台落盘失败时快照仍可用，重试写入不能再次点选并清除原值。
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        error ?: "记录尚未保存，退出后可能丢失。",
                        modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Assertive },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (onRetrySave != null) {
                        TextButton(onClick = onRetrySave, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("重试保存")
                        }
                    }
                }
            } else if (date <= today) {
                SymptomFeedback(change, saved, onUndo)
            }
        }
    }
}

@Composable
private fun SymptomHeader(
    date: LocalDate,
    today: LocalDate,
    keyboard: Boolean,
    showKnowledge: Boolean,
    onSelectMonth: (YearMonth) -> Unit,
    onClose: () -> Unit,
) {
    val month = YearMonth.from(date)
    var open by rememberSaveable(month) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (keyboard) focus.requestFocus()
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlowRow(
            Modifier.weight(1f, fill = false).clip(RoundedCornerShape(8.dp)).focusRequester(focus)
                .clickable(role = Role.Button, onClickLabel = "切换年月") { open = true }
                .heightIn(min = 48.dp).semantics {
                    heading()
                    contentDescription = "选择快记年月，${month.year} 年 ${month.monthValue} 月"
                    stateDescription = "${formatFullDay(date)}，${weekdayName(date)}"
                    liveRegion = LiveRegionMode.Polite
                },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val day = if (date.year == today.year) formatDay(date) else formatFullDay(date)
            Text(
                day.replace(" ", ""),
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 21.sp,
                lineHeight = 28.sp,
                color = PillboxColor.OnSurface,
            )
            Text(weekdayName(date), style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
        }
        // 入口显示前后占用相同宽度，日期不重新折行，关闭按钮不会移到选项上方。
        val compact = LocalDensity.current.fontScale > 1.15f
        Box(Modifier.width(if (compact) 48.dp else 112.dp), contentAlignment = Alignment.Center) {
            if (showKnowledge) {
                key(date) {
                    HealthKnowledgeAction(HealthTopic.PAIN, today) { action ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).then(action)
                                .heightIn(min = 48.dp).semantics { contentDescription = "痛经舒缓知识" },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(22.dp), tint = PillboxColor.Accent)
                            if (!compact) Text("舒缓知识", color = PillboxColor.Accent, fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Close, "关闭状态快记", Modifier.size(24.dp), tint = PillboxColor.OnSurfaceVariant)
        }
    }
    if (open) {
        YearMonthPickerDialog(
            value = month,
            onDismiss = { open = false },
            onConfirm = {
                open = false
                onSelectMonth(it)
            },
        )
    }
}

@Composable
private fun SymptomFeedback(
    change: SymptomChange?,
    saved: Boolean,
    onUndo: () -> Unit,
) {
    val compact = LocalDensity.current.fontScale > 1.15f
    val minHeight = with(LocalDensity.current) {
        if (compact) maxOf(48.dp, 20.sp.toDp() * 2) else 48.dp
    }
    val message = if (change != null && !saved) "正在保存" else when (change) {
        null -> "点选即保存，再点取消"
        is SymptomChange.Common -> change.symptom.label + if (change.selected) "已保存" else "已清除"
        is SymptomChange.Field -> {
            val (field, _, value) = change
            when {
                value == null -> "${field.label}已清除"
                field == SymptomField.MOOD -> "情绪${value.label}已保存"
                field == SymptomField.ENERGY -> "精力${value.shortLabel()}已保存"
                else -> "${value.label}已保存"
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .background(if (change == null) Color.Transparent else PillboxColor.AccentContainer, RoundedCornerShape(12.dp))
            .heightIn(min = minHeight).padding(start = if (change == null) 0.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (change != null && saved && !compact) {
            Icon(Icons.Outlined.CheckCircleOutline, null, Modifier.size(20.dp), tint = PillboxColor.Accent)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            message,
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = if (change == null) PillboxColor.OnSurfaceMuted else PillboxColor.OnSurface,
            textAlign = if (change == null) TextAlign.Center else TextAlign.Start,
        )
        if (change != null) {
            TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("撤销", color = PillboxColor.Accent, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SymptomFieldRow(
    field: SymptomField,
    current: SymptomLevel?,
    onSelect: (SymptomLevel?) -> Unit,
) {
    val levels = remember(field) { field.levels() }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        // 为「未填写」和最长的「无痛经」预留宽度，点选或取消时各列不会左右移动。
        val density = LocalDensity.current
        val headingWidth = maxOf(56.dp, with(density) { 12.sp.toDp() } * 3 + 10.dp, maxWidth * .19f)
        val cell = with(density) { maxOf(48.dp, 13.sp.toDp() * (if (levels.size == 4) 3 else 2) + 4.dp) }
        if (maxWidth >= headingWidth + cell * levels.size) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SymptomHeading(field, current, Modifier.width(headingWidth))
                SymptomOptions(field, levels, levels.size, current, onSelect)
            }
        } else {
            val columns = if (maxWidth >= cell * levels.size) levels.size else 2
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SymptomHeading(field, current)
                SymptomOptions(field, levels, columns, current, onSelect)
            }
        }
    }
}

@Composable
private fun SymptomHeading(field: SymptomField, current: SymptomLevel?, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.clearAndSetSemantics {
            heading()
            contentDescription = "${field.label}当前取值：${current?.label ?: "未填写"}"
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(field.label, style = MaterialTheme.typography.titleMedium, color = PillboxColor.OnSurface)
        // 大字号下标题也可能折行，隐藏文字时仍保留原有高度。
        Text(
            "未填写", Modifier.alpha(if (current == null) 1f else 0f),
            fontSize = 12.sp, lineHeight = 17.sp, color = PillboxColor.OnSurfaceMuted,
        )
    }
}

internal fun SymptomLevel.shortLabel(): String = when (this) {
    is SymptomLevel.Pain -> if (level == PainLevel.NONE) label else label.removeSuffix("痛经")
    is SymptomLevel.Energy -> label.removePrefix("精力")
    else -> label
}

@Composable
private fun SymptomOptions(
    field: SymptomField,
    levels: List<SymptomLevel>,
    columns: Int,
    current: SymptomLevel?,
    onSelect: (SymptomLevel?) -> Unit,
) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        levels.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { level ->
                    val selected = level == current
                    Column(
                        Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
                            .selectable(selected, role = Role.RadioButton) { onSelect(if (selected) null else level) }
                            .semantics { contentDescription = "${field.label}，${level.label}" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        SymptomGlyph(level, selected, Modifier.fillMaxWidth().height(40.dp))
                        Text(
                            text = level.shortLabel().removePrefix("睡眠"),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = if (selected) PillboxColor.JournalRose else PillboxColor.JournalInk,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

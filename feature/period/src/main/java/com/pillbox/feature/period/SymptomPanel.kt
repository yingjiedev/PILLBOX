package com.pillbox.feature.period

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.YearMonthPickerButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.label
import com.pillbox.core.model.contract.levels
import com.pillbox.core.model.contract.levelOf
import com.pillbox.core.model.period.SymptomDay
import java.time.LocalDate
import java.time.YearMonth

/**
 * 每日快记面板。
 *
 * 四项（痛经、情绪、精力、睡眠）各自独立填写：
 * 点选一个取值即写入，再点一次同一个取值即清除该项，回到「未填写」。
 * 「未填写」与用户主动选择的「无痛经」用不同的文字与形状区分，不只靠颜色。
 *
 * @param date 当前选中的日期；面板只读写这一天的记录。
 * @param symptom 该日已有的记录；null 表示这一天还没有填写过。
 * @param onSelect 写入或清除一项；[value] 为 null 表示清除该项。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SymptomPanel(
    date: LocalDate,
    today: LocalDate,
    onSelectMonth: (YearMonth) -> Unit,
    symptom: SymptomDay?,
    onSelect: (SymptomField, SymptomLevel?) -> Unit,
    modifier: Modifier = Modifier,
    headerModifier: Modifier = Modifier,
) {
    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(
                modifier = headerModifier,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            text = if (date == today) "今日状态快记" else "状态快记",
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleLarge,
                            color = PillboxColor.OnSurface,
                        )
                    }
                    YearMonthPickerButton(
                        value = YearMonth.from(date),
                        onSelect = onSelectMonth,
                        actionLabel = "选择快记年月",
                    )
                }
                Text(
                    text = if (date > today) "${formatDay(date)}还没到，未来日期不能提前填写快记。"
                    else "${formatDay(date)} 的四项状态，每项可单独填写",
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
            if (date > today) return@Column

            SymptomField.entries.forEach { field ->
                SymptomFieldRow(
                    field = field,
                    current = symptom?.levelOf(field),
                    onSelect = { value -> onSelect(field, value) },
                )
            }

            Text(
                text = "「未填写」表示没有记录；「无痛经」等是你主动选择的状态，两者不会互相替代。",
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceMuted,
            )
        }
    }
}

/** 一项快记：彩色瓦片标题、当前取值与可选值。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SymptomFieldRow(
    field: SymptomField,
    current: SymptomLevel?,
    onSelect: (SymptomLevel?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(field.tileColor())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clearAndSetSemantics {}
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.7f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = field.emoji(), style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    text = "${field.label} · ${current?.label ?: "未填写"}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (current == null) PillboxColor.OnSurfaceMuted else PillboxColor.OnSurface,
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = "${field.label}当前取值：${current?.label ?: "未填写"}"
                    },
                )
            }
            if (current != null) {
                TextButton(
                    onClick = { onSelect(null) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "清除${field.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            field.levels().forEach { level ->
                SymptomChoice(
                    label = level.label,
                    selected = level == current,
                    onClick = {
                        // 再点一次同一个取值即清除该项，回到「未填写」。
                        onSelect(if (level == current) null else level)
                    },
                )
            }
        }
    }
}

/** 字段对应的浅色瓦片。 */
private fun SymptomField.tileColor(): Color = when (this) {
    SymptomField.PAIN -> PillboxColor.TileRose
    SymptomField.MOOD -> PillboxColor.TileSand
    SymptomField.ENERGY -> PillboxColor.TileMint
    SymptomField.SLEEP -> PillboxColor.TileLilac
}

private fun SymptomField.emoji(): String = when (this) {
    SymptomField.PAIN -> "🩹"
    SymptomField.MOOD -> "😊"
    SymptomField.ENERGY -> "💡"
    SymptomField.SLEEP -> "🌙"
}

/**
 * 一个可选值。
 *
 * 选中态同时用形状（描边加粗）与文字表达，颜色只作辅助识别。
 */
@Composable
private fun SymptomChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = CircleShape
    Surface(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        shape = shape,
        color = if (selected) PillboxColor.PeriodContainer else PillboxColor.Background,
        contentColor = if (selected) PillboxColor.PeriodOnContainer else PillboxColor.OnSurfaceVariant,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) PillboxColor.Period else PillboxColor.Outline,
        ),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

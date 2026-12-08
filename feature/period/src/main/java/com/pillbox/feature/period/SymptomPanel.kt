package com.pillbox.feature.period

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.label
import com.pillbox.core.model.contract.levels
import com.pillbox.core.model.contract.levelOf
import com.pillbox.core.model.period.SymptomDay
import java.time.LocalDate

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
    symptom: SymptomDay?,
    onSelect: (SymptomField, SymptomLevel?) -> Unit,
    modifier: Modifier = Modifier,
) {
    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PillboxHeader(
                title = "状态快记",
                subtitle = "${formatDay(date)} 的四项状态，每项可单独填写",
            )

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
                color = PillboxColor.OnSurfaceVariant,
            )
        }
    }
}

/** 一项快记：标题、当前取值与可选值。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SymptomFieldRow(
    field: SymptomField,
    current: SymptomLevel?,
    onSelect: (SymptomLevel?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = field.label,
                style = MaterialTheme.typography.titleMedium,
                color = PillboxColor.OnSurface,
            )
            // 当前取值用文字说明，未填写时明确写「未填写」。
            Text(
                text = current?.label ?: "未填写",
                style = MaterialTheme.typography.bodyMedium,
                color = if (current == null) PillboxColor.OnSurfaceMuted else PillboxColor.Period,
                modifier = Modifier.semantics {
                    contentDescription = "${field.label}当前取值：${current?.label ?: "未填写"}"
                },            )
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

        if (current != null) {
            TextButton(
                onClick = { onSelect(null) },
                modifier = Modifier.semantics {
                    contentDescription = "清除${field.label}"
                },
            ) {
                Text("清除${field.label}")
            }
        }
    }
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
    val shape = RoundedCornerShape(20.dp)
    Surface(
        modifier = Modifier
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics {
                contentDescription = if (selected) "$label，已选择" else label
            },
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
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

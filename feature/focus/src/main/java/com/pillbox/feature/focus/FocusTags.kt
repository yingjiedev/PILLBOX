package com.pillbox.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusTag
import com.pillbox.core.model.focus.FocusTagStore

/** 历史只引用 id。重命名立即生效，删除后归入无标签，即使再次建立同名标签也不挪动旧记录。 */
internal fun List<FocusTag>.resolveTag(id: String?): FocusTag? =
    if (id == null) null else firstOrNull { it.id == id }

@Composable
internal fun SessionTagLabel(tag: FocusTag, testTag: String) {
    Text(
        tag.name,
        Modifier.testTag(testTag).background(PillboxColor.JournalSelection, MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = PillboxColor.OnAccentContainer, style = MaterialTheme.typography.bodySmall,
    )
}

/** 计时、补记和更正分别持有草稿。打开管理面板不会隐式改变所选标签。 */
@Composable
internal fun FocusTagPicker(
    source: String,
    tags: List<FocusTag>,
    store: FocusTagStore,
    selected: String?,
    modifier: Modifier = Modifier,
    onSelect: (String?) -> Unit,
) {
    var managing by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "本次标签（可选）", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant,
            )
            TextButton(
                onClick = {
                    focus.clearFocus()
                    managing = true
                },
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("tag-$source-manage").semantics { contentDescription = "管理专注标签" },
            ) { Text("管理", color = PillboxColor.Accent) }
        }
        TagChoices(source, tags, tags.resolveTag(selected)?.id.orEmpty(), filter = false) { id ->
            focus.clearFocus()
            onSelect(id?.takeIf { it.isNotEmpty() })
        }
    }
    if (managing) FocusTagManager(tags, store) { managing = false }
}

/** 周和月共享筛选。null 为全部，空字符串仅含无标签，其余为目录 id。 */
@Composable
internal fun FocusTagFilter(tags: List<FocusTag>, selected: String?, onSelect: (String?) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
        Text(
            "按标签筛选", Modifier.padding(bottom = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant,
        )
        TagChoices("filter", tags, selected, filter = true, onSelect = onSelect)
    }
}

private data class TagChoice(val value: String?, val label: String, val suffix: String)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagChoices(
    source: String,
    tags: List<FocusTag>,
    selected: String?,
    filter: Boolean,
    onSelect: (String?) -> Unit,
) {
    val choices = remember(tags, filter) {
        buildList {
            if (filter) add(TagChoice(null, "全部", "all"))
            add(TagChoice("", "无标签", "none"))
            tags.forEach { add(TagChoice(it.id, it.name, it.id)) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 6.dp
        val font = MaterialTheme.typography.bodyMedium.fontSize
        val minChip = with(LocalDensity.current) { font.toDp() * 3 + 28.dp }
        val fit = ((maxWidth + gap) / (minChip + gap)).toInt().coerceIn(1, if (filter) 5 else 4)
        // 均分短标签，避免最后一项单独占满一行，看起来像主操作。
        val rows = (choices.size + fit - 1) / fit
        val columns = (choices.size + rows - 1) / rows
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            maxItemsInEachRow = columns,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            choices.forEach { choice ->
                val active = choice.value == selected
                val shape = RoundedCornerShape(24.dp)
                // 长标签独占一行，可在窄屏继续换行。默认三项与「无标签」等宽。
                val wide = choice.label.codePointCount(0, choice.label.length) > 3
                val width = if (wide) Modifier.fillMaxWidth() else Modifier.weight(1f)
                Row(
                    modifier = width.clip(shape)
                        .background(if (active) PillboxColor.JournalSelection else Color.White)
                        .then(if (active) Modifier.border(1.dp, PillboxColor.Accent, shape) else Modifier)
                        .testTag("tag-$source-${choice.suffix}")
                        .selectable(active, role = Role.RadioButton) { onSelect(choice.value) }
                        .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (active) {
                        Icon(Icons.Outlined.Check, null, Modifier.size(17.dp), tint = PillboxColor.Accent)
                    }
                    Text(
                        choice.label, Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                        color = if (active) PillboxColor.Accent else PillboxColor.OnSurfaceVariant,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

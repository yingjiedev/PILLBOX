package com.pillbox.app.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.data.backup.BackupConflict
import com.pillbox.core.data.backup.BackupPreview
import com.pillbox.core.data.backup.BackupRange
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.component.PillboxButtonStyle
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxEntryIcon
import com.pillbox.core.designsystem.component.PillboxPageBackground
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.component.PillboxSectionTitle
import com.pillbox.core.designsystem.theme.PillboxColor
import java.time.format.DateTimeFormatter
import java.util.Locale

private val reviewDate = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA)
private val reviewDay = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)

/** 每次导入只在内存中保留选择。调用方提供面向用户且不含异常详情的错误文案。 */
@Composable
internal fun BackupReview(
    preview: BackupPreview,
    busy: Boolean,
    error: String?,
    onConfirm: (Set<String>) -> Unit,
    onCancel: () -> Unit,
) {
    val replacements = remember(preview) { mutableStateMapOf<String, Unit>() }
    val list = remember(preview) { LazyListState() }
    var confirming by remember(preview) { mutableStateOf(false) }
    val count = replacements.size
    val conflicts = preview.conflicts
    val skipped = preview.skippedCount - count
    val total = preview.addedCount + preview.skippedCount
    val impact = "新增 ${preview.addedCount} 条 · 替换 $count 条 · 跳过 $skipped 条"
    val explanation = when {
        conflicts.isEmpty() -> "没有需要选择的冲突。"
        count == 0 -> "全部冲突保留本机记录。"
        count == conflicts.size -> "将用备份替换全部 $count 条冲突记录。"
        else -> "选中的 $count 条用备份替换，其余 ${conflicts.size - count} 条冲突保留本机记录。"
    }
    val choose: (BackupConflict, Boolean) -> Unit = { row, incoming ->
        if (!busy) {
            if (incoming) replacements[row.id] = Unit else replacements.remove(row.id)
        }
    }

    BackHandler(enabled = !confirming) { if (!busy) onCancel() }
    LaunchedEffect(error, busy, list) {
        if (error != null && !busy) list.scrollToItem(0)
    }
    PillboxPageBackground {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            val large = LocalDensity.current.fontScale > 1.25f || maxWidth < 310.dp
            val compact = !large && maxHeight >= 490.dp
            // 短值按选稿并排对照。较长的时间、跨日会话及大字号保留完整值和来源。
            val table = !large && conflicts.size in 1..2 && conflicts.all { it.fitsTable() }
            val sharedYear = if (table) conflicts.map { it.date.year }.distinct().singleOrNull() else null
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCancel, enabled = !busy, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回，取消导入")
                    }
                    Column(Modifier.weight(1f)) {
                        Text("核对备份", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                        ReviewDetail("共 $total 条记录")
                    }
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth().testTag("transfer-review-list"),
                    state = list,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (error != null && !busy) {
                        item("failure") {
                            Text(
                                error, Modifier.padding(horizontal = 4.dp).testTag("transfer-review-error")
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    item("inventory") {
                        PillboxCard {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                InventoryRow(EntrySymbol.Medbox, "药盒", preview.medication, large)
                                HorizontalDivider(color = PillboxColor.Divider)
                                InventoryRow(EntrySymbol.Period, "经期", preview.period, large)
                                HorizontalDivider(color = PillboxColor.Divider)
                                InventoryRow(EntrySymbol.Focus, "专注", preview.focus, large)
                                if (preview.addedFocusTags > 0) {
                                    Text("将新增 ${preview.addedFocusTags} 个专注标签", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    preview.medicationWarning?.let { message ->
                        item("warning") {
                            PillboxCard(containerColor = PillboxColor.TileSand) {
                                Text(message, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    if (table) {
                        item("table") {
                            PillboxCard {
                                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                    ConflictHeading(conflicts.size)
                                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                                        listOf(sharedYear?.let { "${it}年" } ?: "记录", "本机", "备份").forEachIndexed { index, label ->
                                            Column(
                                                Modifier.weight(1f),
                                                horizontalAlignment = if (index == 0) Alignment.Start else Alignment.CenterHorizontally,
                                            ) { ReviewDetail(label) }
                                        }
                                    }
                                    conflicts.forEachIndexed { index, row ->
                                        ConflictOptions(index, row, row.id in replacements, !busy, true, choose, sharedYear != null)
                                    }
                                }
                            }
                        }
                    } else if (conflicts.isNotEmpty()) {
                        item("heading") { ConflictHeading(conflicts.size) }
                        // 列表只用序号作定位，避免把冲突标识保存到系统状态或泄漏给测试工具。
                        itemsIndexed(conflicts, key = { index, _ -> index }) { index, row ->
                            PillboxCard {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ConflictOptions(index, row, row.id in replacements, !busy, false, choose)
                                }
                            }
                        }
                    }
                    if (!compact) item("impact") { ReviewImpact(impact, explanation, count > 0) }
                }
                if (compact) ReviewImpact(impact, explanation, count > 0)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillboxButton(
                        "取消", onCancel, Modifier.weight(1f).testTag("transfer-review-cancel"),
                        enabled = !busy, style = PillboxButtonStyle.Secondary,
                    )
                    PillboxPrimaryButton(
                        when {
                            busy -> "正在导入…"
                            error != null -> "重试导入"
                            else -> "确认导入"
                        },
                        { confirming = true },
                        Modifier.weight(1.65f).testTag("transfer-review-confirm"),
                        enabled = !busy,
                    )
                }
            }
        }
    }

    if (confirming && !busy) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("确认导入备份？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(impact)
                    Text(explanation)
                    preview.medicationWarning?.let { Text(it) }
                    Text("优先保留本机设置。空机可沿用备份设置，锁屏提醒详情不会导入。")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (confirming && !busy) {
                            confirming = false
                            onConfirm(replacements.keys.toSet())
                        }
                    },
                    modifier = Modifier.testTag("transfer-review-import").heightIn(min = 48.dp),
                ) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("返回核对")
                }
            },
        )
    }
}

@Composable
private fun InventoryRow(icon: EntrySymbol, title: String, range: BackupRange, large: Boolean) {
    val first = range.first
    val last = range.last
    val dates = when {
        first == null || last == null -> "无记录"
        first == last -> first.format(reviewDate)
        else -> first.format(reviewDate) + " – " + last.format(if (first.year == last.year) reviewDay else reviewDate)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PillboxEntryIcon(icon)
        if (large) {
            Column(Modifier.weight(1f)) {
                Text("$title · ${range.count} 条", style = MaterialTheme.typography.titleMedium)
                ReviewDetail(dates)
            }
        } else {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { ReviewDetail(dates) }
            Text("${range.count} 条", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun ConflictHeading(count: Int) = PillboxSectionTitle("逐条核对 $count 条冲突")

private fun BackupConflict.display(incoming: Boolean): String = when {
    id.startsWith("note:") || field.contains("备注") -> "内容已隐藏"
    incoming -> backupValue
    else -> localValue
}

private fun BackupConflict.shortValue(incoming: Boolean): String =
    if (field == "服药记录") display(incoming).substringBefore(" · ") else display(incoming)

private fun BackupConflict.fitsTable(): Boolean =
    field.length <= 4 && shortValue(false).length <= 4 && shortValue(true).length <= 4

@Composable
private fun ConflictOptions(
    index: Int,
    row: BackupConflict,
    incoming: Boolean,
    enabled: Boolean,
    table: Boolean,
    choose: (BackupConflict, Boolean) -> Unit,
    yearInHeader: Boolean = false,
) {
    val date = row.date.format(reviewDate)
    val option: @Composable (Boolean, Modifier) -> Unit = { fromBackup, modifier ->
        val value = row.display(fromBackup)
        val source = if (fromBackup) "备份" else "本机"
        val tag = if (fromBackup) "backup" else "local"
        val selected = incoming == fromBackup
        val ink = if (selected) PillboxColor.OnAccent else PillboxColor.OnSurfaceVariant
        val shape = if (table) CircleShape else MaterialTheme.shapes.small
        Row(
            modifier.clip(shape).background(if (selected) PillboxColor.Accent else PillboxColor.Outline)
                .testTag("transfer-review-$tag-$index")
                .selectable(selected, enabled = enabled, role = Role.RadioButton) { choose(row, fromBackup) }
                .semantics { contentDescription = "$date，${row.field}，$source，$value" }
                .heightIn(min = 48.dp).padding(horizontal = if (table) 4.dp else 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        ) {
            Column(Modifier.weight(1f, fill = !table).clearAndSetSemantics {}) {
                if (!table) Text(source, color = ink, style = MaterialTheme.typography.bodySmall)
                Text(
                    if (table) row.shortValue(fromBackup) else value, color = ink,
                    style = if (table) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
                )
            }
            if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = ink)
        }
    }
    if (table) {
        Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.field, style = MaterialTheme.typography.labelLarge)
                ReviewDetail(if (yearInHeader) row.date.format(reviewDay) else date)
            }
            Row(Modifier.weight(2f).background(PillboxColor.Outline, CircleShape).selectableGroup()) {
                option(false, Modifier.weight(1f))
                option(true, Modifier.weight(1f))
            }
        }
        if (row.field == "服药记录") {
            listOf(false, true).forEach { fromBackup ->
                val time = row.display(fromBackup).substringAfter(" · ", "")
                if (time.isNotEmpty()) {
                    val source = if (fromBackup) "备份" else "本机"
                    Text(
                        "$source · $time", color = PillboxColor.OnSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    } else {
        Text("${row.field} · $date", style = MaterialTheme.typography.labelLarge)
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            option(false, Modifier.fillMaxWidth())
            option(true, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ReviewImpact(impact: String, explanation: String, replacing: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).testTag("transfer-review-impact")
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            impact, style = MaterialTheme.typography.titleMedium,
            color = if (replacing) PillboxColor.Accent else PillboxColor.OnSurface,
        )
        ReviewDetail(explanation)
    }
}

@Composable
private fun ReviewDetail(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
}

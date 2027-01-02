package com.pillbox.feature.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusTag
import com.pillbox.core.model.focus.FocusTagStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class TagEdit(val tag: FocusTag?, val deleting: Boolean = false)

/** 标签名草稿只在此对话框存活。只有保存成功才回到列表，拒写时可使用同一份输入重试。 */
@Composable
internal fun FocusTagManager(tags: List<FocusTag>, store: FocusTagStore, onClose: () -> Unit) {
    var edit by remember { mutableStateOf<TagEdit?>(null) }
    val busy = remember { mutableStateOf(false) }
    val task = edit
    Dialog(
        onDismissRequest = {
            if (!busy.value) {
                if (task == null) onClose() else edit = null
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            modifier = Modifier.safeDrawingPadding().imePadding().padding(16.dp)
                .widthIn(max = 420.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.large, color = PillboxColor.Surface,
        ) {
            key(task) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (task == null) {
                        TagDirectory(tags, onEdit = { edit = it }, onClose = onClose)
                    } else {
                        TagEditor(task, tags, store, busy, onClose = { edit = null })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagDirectory(tags: List<FocusTag>, onEdit: (TagEdit) -> Unit, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "管理标签", Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        TextButton(onClick = onClose, modifier = Modifier.tagAction("close")) { Text("完成") }
    }
    PillboxButton(
        "新建标签", { onEdit(TagEdit(null)) },
        modifier = Modifier.fillMaxWidth().testTag("tag-add"),
    )
    if (tags.isEmpty()) {
        Text("还没有标签，也可以直接开始专注。", style = MaterialTheme.typography.bodyMedium)
    }
    tags.forEach { tag ->
        HorizontalDivider(color = PillboxColor.Divider)
        FlowRow(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(tag.name, style = MaterialTheme.typography.titleMedium, color = PillboxColor.JournalInk)
            FlowRow {
                TextButton(
                    onClick = { onEdit(TagEdit(tag)) },
                    modifier = Modifier.tagAction("rename-${tag.id}")
                        .semantics { contentDescription = "重命名，${tag.name}" },
                ) { Text("重命名") }
                TextButton(
                    onClick = { onEdit(TagEdit(tag, deleting = true)) },
                    modifier = Modifier.tagAction("delete-${tag.id}")
                        .semantics { contentDescription = "删除标签，${tag.name}" },
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagEditor(
    task: TagEdit,
    tags: List<FocusTag>,
    store: FocusTagStore,
    busy: MutableState<Boolean>,
    onClose: () -> Unit,
) {
    val original = task.tag
    var name by remember { mutableStateOf(original?.name.orEmpty()) }
    var failure by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val title = when {
        task.deleting -> "删除这个标签？"
        original == null -> "新建标签"
        else -> "重命名标签"
    }
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    if (task.deleting) {
        Text("删除「${requireNotNull(original).name}」后，原有记录归入无标签，专注时长和次数不变。")
    } else {
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                failure = null
            },
            label = { Text("标签名称") },
            supportingText = { Text("1–16 个字符") },
            enabled = !busy.value,
            singleLine = true,
            isError = failure != null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().testTag("tag-name"),
        )
        if (original != null) {
            Text("使用这个标签的历史记录会同步更新。", style = MaterialTheme.typography.bodyMedium)
        }
    }
    failure?.let {
        Text(
            it, Modifier.testTag("tag-error").semantics { liveRegion = LiveRegionMode.Assertive },
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
        )
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(
            enabled = !busy.value,
            onClick = onClose,
            modifier = Modifier.tagAction("cancel"),
        ) { Text("取消") }
        TextButton(
            enabled = !busy.value,
            onClick = {
                focus.clearFocus()
                failure = if (task.deleting) null else FocusTag.validationError(name, tags, original?.id)
                if (!busy.value && failure == null) {
                    val cleanName = name.trim()
                    busy.value = true
                    scope.launch {
                        val success = try {
                            when {
                                task.deleting -> store.delete(requireNotNull(original).id)
                                original == null -> store.create(cleanName)
                                else -> store.rename(original.id, cleanName)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            false
                        } finally {
                            busy.value = false
                        }
                        if (success) onClose() else failure = if (task.deleting) {
                            "标签删除失败，请重试。"
                        } else {
                            "标签保存失败，请重试。"
                        }
                    }
                }
            },
            modifier = Modifier.tagAction(if (task.deleting) "confirm-delete" else "save"),
        ) {
            if (task.deleting) Text("确认删除", color = MaterialTheme.colorScheme.error) else Text("保存")
        }
    }
}

private fun Modifier.tagAction(suffix: String): Modifier =
    sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("tag-$suffix")

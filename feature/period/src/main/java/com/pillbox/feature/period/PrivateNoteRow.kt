package com.pillbox.feature.period

import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.sensitiveContent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.component.PillboxButtonStyle
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.period.PrivateNote
import java.time.LocalDate

@Composable
internal fun PrivateNoteRow(date: LocalDate, note: PrivateNote?, onSave: (String?) -> Boolean) {
    // 只保留当前日期这一次查看的状态。正文收起后不生成文字和读屏节点。
    var visible by remember(date, note) { mutableStateOf(false) }
    var editing by remember(date, note) { mutableStateOf(false) }
    var masked by remember(date, note) { mutableStateOf(false) }
    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    DisposableEffect(lifecycle, date, note) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                visible = false
                masked = editing
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    fun edit() {
        visible = false
        masked = false
        editing = true
    }

    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        HorizontalDivider(color = PillboxColor.Divider)
        if (note == null) {
            PillboxButton(
                text = "添加私密备注", onClick = ::edit, modifier = Modifier.testTag("note-add"),
                style = PillboxButtonStyle.Text, trailingIcon = Icons.Outlined.Edit,
            )
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(17.dp), tint = PillboxColor.OnSurfaceMuted)
                Text(
                    "私密备注", Modifier.weight(1f).padding(start = 6.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, color = PillboxColor.JournalInk,
                )
                IconButton(onClick = { visible = !visible }, modifier = Modifier.size(48.dp).testTag("note-visibility")) {
                    Icon(
                        if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        if (visible) "隐藏备注" else "显示备注",
                        Modifier.size(21.dp), tint = PillboxColor.OnSurfaceVariant,
                    )
                }
                IconButton(onClick = ::edit, modifier = Modifier.size(48.dp).testTag("note-edit")) {
                    Icon(Icons.Outlined.Edit, "编辑私密备注", Modifier.size(21.dp), tint = PillboxColor.JournalRose)
                }
            }
            if (visible) {
                Text(
                    note.text, Modifier.testTag("note-body").sensitiveContent(),
                    style = MaterialTheme.typography.bodyMedium, color = PillboxColor.JournalInk,
                )
            }
        }
    }
    if (editing) {
        NoteEditor(
            date = date, initial = note?.text.orEmpty(), masked = masked, onReveal = { masked = false },
            onClose = { editing = false }, onSave = onSave,
        )
    }
}

private enum class NoteStep { EDIT, DELETE, DISCARD }

@Composable
private fun NoteEditor(
    date: LocalDate,
    initial: String,
    masked: Boolean,
    onReveal: () -> Unit,
    onClose: () -> Unit,
    onSave: (String?) -> Boolean,
) {
    // 未保存的正文只留在本次编辑内存中，不放入系统可恢复状态。
    var draft by remember { mutableStateOf(initial) }
    var step by remember { mutableStateOf(NoteStep.EDIT) }
    var failed by remember { mutableStateOf(false) }
    fun dismiss() {
        when {
            step != NoteStep.EDIT -> {
                step = NoteStep.EDIT
                failed = false
            }
            initial != draft -> step = NoteStep.DISCARD
            else -> onClose()
        }
    }
    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(decorFitsSystemWindows = false)) {
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val retryFocus = remember { FocusRequester() }
        fun submit() {
            // 使用对话框自己的窗口，失败时给反馈和重试操作留出空间。
            keyboard?.hide()
            focus.clearFocus(force = true)
            if (onSave(if (step == NoteStep.DELETE) null else draft)) onClose() else failed = true
        }
        Surface(
            modifier = Modifier.imePadding().safeDrawingPadding().fillMaxWidth(),
            shape = MaterialTheme.shapes.large, color = PillboxColor.Surface,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = if (typing) 8.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(if (typing) 6.dp else 12.dp),
            ) {
                val title = when {
                    step == NoteStep.DISCARD -> "放弃未保存的修改？"
                    masked -> "私密备注已隐藏"
                    step == NoteStep.DELETE -> "删除这一天的私密备注？"
                    else -> "私密备注"
                }
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Text(formatFullDay(date), color = PillboxColor.OnSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                when {
                    step == NoteStep.DISCARD -> {
                        NoteAction("继续编辑", "note-continue") { onReveal(); step = NoteStep.EDIT }
                        NoteAction("放弃修改", "note-discard", destructive = true, onClick = onClose)
                    }
                    masked -> NoteAction("继续编辑", "note-continue", onClick = onReveal)
                    else -> {
                        val deleting = step == NoteStep.DELETE
                        if (deleting) {
                            Text("删除后无法恢复。出血记录和症状会保留。", style = MaterialTheme.typography.bodyMedium)
                        } else {
                            NoteInput(draft) {
                                draft = it
                                failed = false
                            }
                        }
                        if (failed) {
                            Text(
                                if (deleting) "删除失败，请重试。" else "保存失败，请重试。",
                                Modifier.testTag("note-error").semantics { liveRegion = LiveRegionMode.Assertive },
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (!deleting && initial.isNotEmpty()) {
                                NoteAction("删除", "note-delete", destructive = true) {
                                    failed = false
                                    step = NoteStep.DELETE
                                }
                            }
                            NoteAction("取消", if (deleting) "note-cancel-delete" else "note-cancel", onClick = ::dismiss)
                            when {
                                failed -> {
                                    NoteAction(
                                        "重试", "note-retry", destructive = deleting,
                                        modifier = Modifier.focusRequester(retryFocus), onClick = ::submit,
                                    )
                                    // 键盘导航模式下，清空焦点后系统可能重新选中第一个输入框。
                                    LaunchedEffect(Unit) { retryFocus.requestFocus() }
                                }
                                deleting -> NoteAction("确认删除", "note-confirm-delete", destructive = true, onClick = ::submit)
                                else -> NoteAction("保存", "note-save", enabled = draft.isNotBlank(), onClick = ::submit)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteAction(
    label: String,
    tag: String,
    enabled: Boolean = true,
    destructive: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick, enabled = enabled,
        modifier = modifier.testTag(tag).widthIn(min = 48.dp).heightIn(min = 48.dp),
    ) {
        if (destructive) Text(label, color = MaterialTheme.colorScheme.error) else Text(label)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NoteInput(value: String, onChange: (String) -> Unit) {
    // 只对备注编辑框请求输入法不做个性化学习，避免改变其他输入框的行为。
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        InterceptPlatformTextInput(interceptor = { request, nextHandler ->
            nextHandler.startInputMethod { info ->
                request.createInputConnection(info).also {
                    info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                }
            }
        }) {
            OutlinedTextField(
                value = value, onValueChange = onChange, minLines = 2, maxLines = 7,
                modifier = Modifier.fillMaxWidth().testTag("note-input").sensitiveContent(),
                label = { Text("备注内容") },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                shape = MaterialTheme.shapes.medium,
            )
        }
    }
}

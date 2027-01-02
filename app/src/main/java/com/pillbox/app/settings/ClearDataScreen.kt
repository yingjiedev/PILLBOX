package com.pillbox.app.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pillbox.core.data.storage.DataResetFailedException
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.component.PillboxButtonStyle
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxEntryIcon
import com.pillbox.core.designsystem.component.PillboxSectionTitle
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.store.DataClearScope
import com.pillbox.core.model.store.DataClearScope.ALL
import com.pillbox.core.model.store.DataClearScope.FOCUS
import com.pillbox.core.model.store.DataClearScope.MEDBOX
import com.pillbox.core.model.store.DataClearScope.PERIOD
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 只有 FAILED 表示删除未完成、可以重试。已删除后的复位失败不能重复删除。 */
internal enum class ClearResult { CLEARED, FAILED, RESET_FAILED }

private val modules = listOf(MEDBOX, PERIOD, FOCUS)
private val DataClearScope.label: String
    get() = when (this) {
        MEDBOX -> "药盒"
        PERIOD -> "经期与症状"
        FOCUS -> "专注"
        ALL -> "全部本机数据"
    }

private val DataClearScope.removed: String
    get() = when (this) {
        MEDBOX -> "删除药板、服药计划和记录，重置服药与备药提醒设置，取消相关提醒和稍后提醒。"
        PERIOD -> "删除出血日期、出血量、症状和私密备注，重置常用症状和结束日提示设置。"
        FOCUS -> "删除专注记录和每日目标，恢复预设标签。停止正在计时或已暂停的专注与休息，取消结束提醒并重置提醒设置。"
        ALL -> "删除药盒、经期与症状、私密备注和专注记录，停止计时，取消所有提醒。恢复预设专注标签，重置各模块设置、锁屏通知内容和今日卡片布局。"
    }

private val DataClearScope.retained: String
    get() {
        val other = when (this) {
            MEDBOX -> "经期与症状、专注不变。"
            PERIOD -> "药盒、专注和相关提醒不变。"
            FOCUS -> "药盒、经期与症状、服药和备药提醒不变。"
            ALL -> ""
        }
        val settings = if (this == ALL) "" else "保留今日卡片布局和锁屏通知内容设置。"
        return other + settings + "外部备份文件、应用锁和私密显示设置不变。"
    }

// 以本次确认对象区分新旧回调，避免重试或重新打开时响应上次的确认。
private class ClearRequest(val target: DataClearScope, val summary: String?, val retry: Boolean = false)

/**
 * [summary] 仅提供可用的数量摘要，缺失时不猜测数量。
 * [onClear] 负责执行指定范围的清除并等待写入完成，界面只在明确确认后调用。
 */
@Composable
internal fun ClearDataScreen(
    onBack: () -> Unit,
    onClear: suspend (DataClearScope) -> ClearResult,
    modifier: Modifier = Modifier,
    summary: (DataClearScope) -> String? = { null },
) {
    val scope = rememberCoroutineScope()
    var choice by remember { mutableStateOf(MEDBOX) }
    var pending by remember { mutableStateOf<ClearRequest?>(null) }
    var busy by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<Pair<DataClearScope, ClearResult>?>(null) }

    fun ask(target: DataClearScope) {
        if (pending == null && outcome == null && !busy) pending = ClearRequest(target, summary(target))
    }

    fun submit(request: ClearRequest) {
        if (busy || pending !== request) return
        busy = true
        scope.launch {
            try {
                val result = try {
                    withContext(NonCancellable) { onClear(request.target) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: DataResetFailedException) {
                    ClearResult.RESET_FAILED
                } catch (_: Exception) {
                    ClearResult.FAILED
                }
                if (result == ClearResult.FAILED) {
                    pending = ClearRequest(request.target, summary(request.target), retry = true)
                } else {
                    pending = null
                    outcome = request.target to result
                }
            } finally {
                busy = false
            }
        }
    }

    BackHandler { if (!busy && pending == null) onBack() }
    val title = "清除本机数据"
    Column(
        modifier.fillMaxSize().testTag("clear-screen").semantics { paneTitle = title }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onBack, enabled = !busy, modifier = Modifier.size(48.dp).testTag("clear-back"),
            ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ClearChoices(choice, !busy) { choice = it }
            ClearImpact(choice, summary(choice))
            PillboxCard {
                Row(
                    Modifier.fillMaxWidth().testTag("clear-all")
                        .clickable(enabled = !busy, role = Role.Button) { ask(ALL) }
                        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("清除全部本机数据", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.Outlined.ChevronRight, null, tint = PillboxColor.OnSurfaceMuted)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillboxButton(
                "取消", onBack, Modifier.weight(1f).testTag("clear-cancel"),
                enabled = !busy, style = PillboxButtonStyle.Secondary,
            )
            Button(
                onClick = { ask(choice) }, enabled = !busy,
                modifier = Modifier.weight(1.7f).heightIn(min = 48.dp).testTag("clear-next"),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                shape = MaterialTheme.shapes.small,
            ) { Text("继续确认", style = MaterialTheme.typography.labelLarge) }
        }
    }
    pending?.let { request ->
        ClearConfirmation(
            request, busy, onCancel = { if (!busy && pending === request) pending = null },
            onConfirm = { submit(request) },
        )
    }
    outcome?.let { (target, result) ->
        val done = if (target == ALL) "已清除全部本机数据" else "已清除${target.label}数据"
        ClearDialog(done, onBack) {
            if (result == ClearResult.RESET_FAILED) {
                Text(
                    "页面摘要未能更新，请重新打开应用。", Modifier.testTag("clear-reset-failed"),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            TextButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("clear-done"),
            ) { Text("完成") }
        }
    }
}

@Composable
private fun ClearChoices(choice: DataClearScope, enabled: Boolean, onChoice: (DataClearScope) -> Unit) {
    PillboxCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PillboxSectionTitle("要清除哪个模块？")
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stack = maxWidth < with(LocalDensity.current) { (72.sp.toDp() + 20.dp) * 3 + 16.dp }
                val option: @Composable (DataClearScope, Modifier) -> Unit = { item, layout ->
                    val active = choice == item
                    val symbol = when (item) {
                        MEDBOX -> EntrySymbol.Medbox
                        PERIOD -> EntrySymbol.Period
                        FOCUS -> EntrySymbol.Focus
                        ALL -> error("全部清除需要独立确认")
                    }
                    val cell = layout.clip(MaterialTheme.shapes.medium)
                        .background(if (active) PillboxColor.AccentContainer else PillboxColor.LightAction)
                        .testTag("clear-option-${item.name}")
                        .selectable(active, enabled = enabled, role = Role.RadioButton) { onChoice(item) }
                        .heightIn(min = 48.dp).padding(vertical = 10.dp)
                    val label: @Composable () -> Unit = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (active) Icon(Icons.Outlined.CheckCircle, null, Modifier.size(16.dp), tint = PillboxColor.Accent)
                            Text(
                                item.label, style = MaterialTheme.typography.labelLarge,
                                color = if (active) PillboxColor.Accent else PillboxColor.OnSurfaceVariant,
                            )
                        }
                    }
                    if (stack) {
                        Row(
                            cell.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PillboxEntryIcon(symbol)
                            label()
                        }
                    } else {
                        Column(
                            cell, horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PillboxEntryIcon(symbol)
                            label()
                        }
                    }
                }
                if (stack) {
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        modules.forEach { option(it, Modifier.fillMaxWidth()) }
                    }
                } else {
                    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        modules.forEach { option(it, Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClearImpact(choice: DataClearScope, summary: String?) {
    PillboxCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("将清除 · 无法恢复", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
                    if (!summary.isNullOrBlank()) ClearDetail(summary)
                    ClearDetail(choice.removed, Modifier.testTag("clear-impact").semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
            HorizontalDivider(color = PillboxColor.Divider)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.CheckCircle, null, tint = PillboxColor.Recorded)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("将保留", color = PillboxColor.Recorded, style = MaterialTheme.typography.titleMedium)
                    ClearDetail(choice.retained, Modifier.testTag("clear-retained"))
                }
            }
        }
    }
}

@Composable
private fun ClearDetail(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
}

@Composable
private fun ClearConfirmation(request: ClearRequest, busy: Boolean, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val target = request.target
    ClearDialog("清除${target.label}？", onCancel) {
        if (!request.summary.isNullOrBlank()) ClearDetail(request.summary)
        Text(target.removed, Modifier.testTag("clear-dialog-impact"), style = MaterialTheme.typography.bodyMedium)
        ClearDetail(target.retained, Modifier.testTag("clear-dialog-retained"))
        Text(
            if (request.retry && !busy) "清除失败，可取消或重试。清除后无法恢复。" else "清除后无法恢复",
            Modifier.testTag(if (request.retry && !busy) "clear-error" else "clear-risk")
                .semantics { liveRegion = LiveRegionMode.Assertive },
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                onClick = onCancel, enabled = !busy,
                modifier = Modifier.heightIn(min = 48.dp).testTag("clear-dismiss"),
            ) { Text("取消") }
            key(request) {
                TextButton(
                    onClick = onConfirm, enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("clear-confirm"),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(
                        when {
                            busy -> "正在清除…"
                            request.retry -> "重试清除"
                            else -> "确认清除"
                        },
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}

@Composable
private fun ClearDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = PillboxColor.Surface) {
            Column(
                Modifier.fillMaxWidth().testTag("clear-dialog").verticalScroll(rememberScrollState()).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(title, Modifier.testTag("clear-title").semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                content()
            }
        }
    }
}

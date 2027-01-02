package com.pillbox.feature.medbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.CalendarDateField
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.medbox.MedicationLog
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillSlot
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.medbox.resolveMedicationTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun BoardEditor(
    previous: PillBoard?,
    today: LocalDate,
    module: PillboxService,
    onClose: () -> Unit,
    onSaved: () -> Unit,
) {
    val firstAllowed = previous?.endDate?.plusDays(1)
    var dateText by rememberSaveable { mutableStateOf((firstAllowed ?: today).toString()) }
    var indexText by rememberSaveable { mutableStateOf("1") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val date = parseDate(dateText)
    val index = indexText.toIntOrNull()?.takeIf { it in 1..PillBoard.DEFAULT_PILL_COUNT }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (previous == null) "建立药板" else "确认下一板") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (previous == null) {
                    Text("选定开始记录的日期和当天对应的粒序。已开封的药板也可以从当前粒开始记录。")
                } else {
                    Text("请确认下一板第 1 粒的日期。")
                    Text("换板后仍可在历史药板中补记、更正或撤销服药记录。")
                }
                CalendarDateField(if (previous == null) "开始记录日期" else "下一板第 1 粒日期", dateText, firstAllowed ?: today) {
                    dateText = it
                    error = null
                }
                if (previous == null) {
                    OutlinedTextField(
                        value = indexText,
                        onValueChange = {
                            indexText = it
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("当天粒序（1–28）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                    if (date != null && index != null) {
                        Text("第 1 粒计划日期 ${date.minusDays((index - 1).toLong())}")
                        if (date.plusDays((PillBoard.DEFAULT_PILL_COUNT - index).toLong()) >= today) {
                            Text("每板结束后自动接续记录计划，可在药盒关闭。不会自动打卡。", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    Text(MEDICATION_GUIDANCE, style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    date == null -> "请输入有效日期，格式为 YYYY-MM-DD。"
                    previous != null -> module.startNextBoard(previous.id, date).errorText()
                    index == null -> "请输入 1 至 28 之间的粒序。"
                    else -> module.createBoard(
                        date, index, continuous = date.plusDays((PillBoard.DEFAULT_PILL_COUNT - index).toLong()) >= today,
                    ).errorText()
                }
                if (error == null) onSaved()
            }) { Text("保存药板") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

@Composable
internal fun RecordEditor(slot: PillSlot, clock: Clock, module: PillboxService, onClose: () -> Unit) {
    val expected = remember(slot.boardId, slot.date) { slot.dayRecord }
    val original = (expected as? MedicationLog)?.actualTime()
    val originalTimeText = original?.format(DateTimeFormatter.ofPattern("HH:mm:ss"))
    var dateText by rememberSaveable { mutableStateOf((original?.toLocalDate() ?: slot.date).toString()) }
    var timeText by rememberSaveable { mutableStateOf(originalTimeText.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    // 用户输入的本地时间按设备当前时区解释，跨夏令时的日期也能算对时点。
    val zone = rememberSaveable { clock.zone() }
    val scroll = rememberScrollState()
    LaunchedEffect(error) {
        if (error != null) scroll.scrollTo(scroll.maxValue)
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (original == null) "补记服药" else "更正服用时间") },
        text = {
            Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("归属计划 ${slot.date} · 第 ${slot.index} 粒")
                CalendarDateField("实际服用日期", dateText, original?.toLocalDate() ?: slot.date) {
                    dateText = it
                    error = null
                }
                OutlinedTextField(
                    value = timeText,
                    onValueChange = {
                        timeText = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("实际服用时间") },
                    supportingText = { Text("24 小时制 HH:mm 或 HH:mm:ss · ${zone.id}") },
                    singleLine = true,
                )
                if (original != null) {
                    Text("更正归属日期时，可先撤销这条记录，再打开正确的计划日期补记。")
                }
                Text(MEDICATION_GUIDANCE, style = MaterialTheme.typography.bodySmall)
                error?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                        color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            val focus = LocalFocusManager.current
            val keyboard = LocalSoftwareKeyboardController.current
            TextButton(onClick = {
                val date = parseDate(dateText)
                val time = runCatching { LocalTime.parse(timeText.trim()) }.getOrNull()
                error = when {
                    date == null || time == null -> "请输入有效的实际服用日期和时间。"
                    else -> {
                        val local = LocalDateTime.of(date, time)
                        val actual = resolveMedicationTime(local, zone, original)
                        if (actual == null) "该钟点在所选日期的本地时区中不存在，请核对时间。"
                        else module.recordTaken(slot.boardId, slot.date, actual, expected).recordErrorText()
                    }
                }
                // 失败时也收起键盘，避免遮住提示。保留输入，便于就地修正。
                focus.clearFocus(force = true)
                keyboard?.hide()
                if (error == null) onClose()
            }) { Text("保存记录") }
        },
        dismissButton = {
            val focus = LocalFocusManager.current
            val keyboard = LocalSoftwareKeyboardController.current
            TextButton(onClick = {
                focus.clearFocus(force = true)
                keyboard?.hide()
                onClose()
            }) { Text("取消") }
        },
    )
}

private fun parseDate(value: String): LocalDate? = runCatching { LocalDate.parse(value.trim()) }
    .getOrNull()?.takeIf { it.year in 1..9999 }

internal fun MedicationLog.actualTime(): OffsetDateTime = takenAt.atOffset(ZoneOffset.ofTotalSeconds(offsetMinutes * 60))

internal fun WriteResult<*>.recordErrorText(): String? =
    if (this is WriteResult.Error && reason == Reason.BOARD_CHANGE_UNAVAILABLE) {
        "药板或记录已变化，请重新打开计划日核对。"
    } else errorText()

internal fun WriteResult<*>.errorText(): String? = when (this) {
    is WriteResult.Ok -> null
    is WriteResult.Error -> when (reason) {
        Reason.INVALID_BOARD_START -> "请检查药板日期和粒序。"
        Reason.OVERLAPPING_BOARD -> "与已有药板日期重叠，请调整起始日期。"
        Reason.BOARD_CHANGE_UNAVAILABLE -> "当前无法换板，请返回药盒查看。"
        Reason.NO_BOARD_FOR_DATE -> "该日期没有服药计划。"
        Reason.CLOSED_BOARD -> "该日期不能直接打卡，请核对计划日期。"
        Reason.FUTURE_MEDICATION -> "请核对计划日期和实际服用时间，两者都应是现在或过去。"
        else -> "保存失败，请重试。"
    }
}

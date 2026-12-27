package com.pillbox.feature.focus

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

@Composable
internal fun HistoryDateDialog(
    today: LocalDate,
    dates: List<LocalDate>,
    onDismiss: () -> Unit,
    onSelect: (LocalDate) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun locate() {
        val text = input.trim()
        val date = try {
            // 数字键盘可直接输入八位数字，也接受从归属日期复制的 ISO 日期。
            if (text.length == 8) LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE)
            else LocalDate.parse(text)
        } catch (_: DateTimeParseException) {
            null
        }
        when {
            date == null -> error = "请输入有效日期，例如 20240229。"
            date > today -> error = "日期不能晚于今天。"
            date !in dates -> error = "这一天没有专注记录。"
            else -> onSelect(date)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("定位历史会话") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("日期") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = {
                        Text(
                            text = error ?: "按年月日输入 8 位数字，例如 20240229。",
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { locate() }),
                )
            }
        },
        confirmButton = { TextButton(onClick = ::locate) { Text("定位") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

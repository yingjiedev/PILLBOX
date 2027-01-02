package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillSlot
import java.time.Instant
import java.time.LocalDate

/** 日期始终取自实际计划。只有开关提交变更，收起面板不再次写入。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContinuousBoardSheet(
    board: PillBoard,
    enabled: Boolean,
    error: String?,
    onEnabledChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val end = board.endDate
    val available = board.lastPlannedDate == null &&
        end <= LocalDate.MAX.minusDays(PillBoard.DEFAULT_PILL_COUNT.toLong())
    val next = if (available) end.plusDays(1) else end
    val active = available && enabled
    val explanation = when {
        !available -> "本板无法自动接续。"
        active -> "每板自动接续记录计划，不自动打卡。"
        else -> "开启后每板自动接续，不自动打卡。"
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        ),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = PillboxColor.Surface,
        scrimColor = Color(0x55422B4A),
        dragHandle = null,
    ) {
        Column(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(
                listOf(Color(0xFFFFF0F5), Color.White), endY = with(LocalDensity.current) { 160.dp.toPx() },
            )).verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 16.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(34.dp, 4.dp)
                .background(Color(0xFFDAC8D0), CircleShape))
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                val compact = maxWidth < 296.dp || LocalDensity.current.fontScale > 1.15f || end.year != next.year
                Column(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 18.dp)) {
                    DateAndPocket(end, next, active, compact)
                    Row(
                        Modifier.fillMaxWidth().padding(top = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                if (LocalDensity.current.fontScale >= 1.5f) "自动接续" else "自动接续下一板",
                                Modifier.semantics { heading() },
                                fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp,
                                color = PillboxColor.OnSurface,
                            )
                            Text(explanation, color = PillboxColor.OnSurfaceMuted, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                        Switch(
                            checked = active,
                            onCheckedChange = onEnabledChange,
                            enabled = available,
                            modifier = Modifier.testTag("continuous-board-switch").heightIn(min = 48.dp)
                                .semantics { contentDescription = "自动接续下一板" },
                        )
                    }
                }
            }
            if (error != null) {
                Text(error, Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Assertive },
                    color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = onDismiss,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("知道了", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun StartCaption() {
    Text("下一板开始", color = PillboxColor.Accent, fontWeight = FontWeight.Medium,
        fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
internal fun PocketDate(date: LocalDate) {
    val numeral = SpanStyle(fontFamily = FontFamily.Serif, fontSize = 36.sp)
    Text(
        buildAnnotatedString {
            withStyle(numeral) { append(date.monthValue.toString()) }
            append("月")
            withStyle(numeral) { append(date.dayOfMonth.toString()) }
            append("日")
        },
        fontSize = 17.sp, lineHeight = 48.sp,
        color = PillboxColor.JournalDate,
    )
}

@Composable
private fun ClosedDates(end: LocalDate, next: LocalDate) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("自动接续已关闭", color = PillboxColor.OnSurface, style = MaterialTheme.typography.titleMedium)
        Text("当前板至 ${end.recordLabel(next)}", color = PillboxColor.OnSurfaceMuted,
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DateAndPocket(
    end: LocalDate,
    next: LocalDate,
    active: Boolean,
    compact: Boolean,
) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!active) {
            ClosedDates(end, next)
        } else {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StartCaption()
                if (compact) {
                    val label = if (end.year == next.year) next.recordLabel(end)
                        else "${next.year}年\n${next.recordLabel(next)}"
                    Text(label, color = PillboxColor.JournalDate, fontFamily = FontFamily.Serif,
                        fontSize = 25.sp, lineHeight = 34.sp)
                } else {
                    PocketDate(next)
                }
                val separator = if (compact && end.year != next.year) "\n" else " "
                Text("当前板至$separator${end.recordLabel(next)}", color = PillboxColor.OnSurfaceMuted,
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (!compact) MiniPocket(next, Modifier.fillMaxWidth(.46f))
        }
    }
}

@Composable
internal fun MiniPocket(start: LocalDate, modifier: Modifier, index: Int = 1) {
    BoxWithConstraints(modifier.clearAndSetSemantics { }) {
        // 纸套只映射计划位置，不读写实际记录，也不重复播报装饰药片。
        val slots = remember(start) {
            val board = PillBoard("illustration", start, createdAt = Instant.EPOCH)
            (1..board.pillCount).map { i ->
                PillSlot(i, checkNotNull(board.dateOf(i)), board.kindOf(i), null, board.id, false)
            }
        }
        val miniature = Density(LocalDensity.current.density * (maxWidth / 324.dp), 1f)
        CompositionLocalProvider(LocalDensity provides miniature) {
            MedboxSleeve(slots, slots[index - 1], Modifier.rotate(-7f))
        }
    }
}

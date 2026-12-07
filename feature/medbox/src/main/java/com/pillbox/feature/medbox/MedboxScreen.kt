package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
import com.pillbox.core.designsystem.component.PillboxStatusChip
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillKind

/**
 * 药盒页。
 *
 * 药盒模块拥有药板与服药记录的状态，页面在此读取并写入。
 * 28 粒药板、服药日期与历史记录的实现见 Issue #5。
 */
@Composable
fun MedboxScreen(
    board: PillBoard?,
    currentIndex: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillboxHeader(
            title = "药盒",
            subtitle = if (board == null) "还没有设置药板" else "优思悦 ${board.pillCount} 粒药板",
            trailing = {
                PillboxStatusChip(
                    text = if (board == null) "未设置" else "第 $currentIndex 粒",
                    containerColor = PillboxColor.AccentContainer,
                    contentColor = PillboxColor.OnAccentContainer,
                )
            },
        )

        if (board == null) {
            PillboxCard {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "建立药板",
                        style = MaterialTheme.typography.titleMedium,
                        color = PillboxColor.OnSurface,
                    )
                    Text(
                        text = "用起始日期建立当前药板后，这里会显示完整 28 粒及其日期与类型。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
            }
        } else {
            PillboxCard {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "当前药板",
                        style = MaterialTheme.typography.titleMedium,
                        color = PillboxColor.OnSurface,
                    )
                    Text(
                        text = "起止 ${board.startDate} 至 ${board.endDate}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                    PillGrid(board = board, currentIndex = currentIndex)
                    PillboxLegend()
                }
            }
        }
    }
}

/**
 * 28 粒药板。
 *
 * 活性片与安慰剂用形状区分：活性片为圆形，安慰剂为方形。
 * 颜色只作辅助识别，每格都带读屏说明。
 */
@Composable
private fun PillGrid(board: PillBoard, currentIndex: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (1..board.pillCount).chunked(7).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                row.forEach { slot ->
                    val kind = board.kindOf(slot)
                    val isCurrent = slot == currentIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                when {
                                    isCurrent -> PillboxColor.AccentContainer
                                    kind == PillKind.ACTIVE -> PillboxColor.Background
                                    else -> PillboxColor.FocusContainer
                                },
                            )
                            .semantics {
                                contentDescription =
                                    "第 $slot 粒，${kind.label}，${board.dateOf(slot)}"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (kind == PillKind.ACTIVE) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isCurrent) PillboxColor.Accent else PillboxColor.OnSurfaceVariant,
                                    ),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (isCurrent) PillboxColor.Focus else PillboxColor.Focus,
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 图例：用文字说明形状含义。 */
@Composable
private fun PillboxLegend() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LegendItem(shape = "圆形", label = "活性片", color = PillboxColor.OnSurfaceVariant)
        LegendItem(shape = "方形", label = "安慰剂", color = PillboxColor.Focus)
    }
}

@Composable
private fun LegendItem(shape: String, label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(if (shape == "圆形") CircleShape else RoundedCornerShape(3.dp))
                .background(color),
        )
        Text(
            text = "$shape $label",
            style = MaterialTheme.typography.labelMedium,
            color = PillboxColor.OnSurfaceVariant,
        )
    }
}

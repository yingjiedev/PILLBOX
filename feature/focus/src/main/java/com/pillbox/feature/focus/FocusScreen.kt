package com.pillbox.feature.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
import com.pillbox.core.designsystem.component.PillboxStatusChip
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus

/**
 * 专注页。
 *
 * 专注模块拥有计时运行态与会话记录的状态，页面在此读取并写入。
 * 计时、暂停恢复与今日累计的实现见 Issue #9。
 */
@Composable
fun FocusScreen(
    sessions: List<FocusSession>,
    totalSeconds: Int,
    /**
     * 模块的写入版本号。
     *
     * 页面在别处写入（例如今日页）后重新读取会话列表。
     */
    revision: Int = 0,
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
            title = "专注",
            subtitle = "今日累计 ${totalSeconds / 60} 分钟",
            trailing = {
                PillboxStatusChip(
                    text = if (sessions.isEmpty()) "暂无记录" else "${sessions.size} 段",
                    containerColor = PillboxColor.FocusContainer,
                    contentColor = PillboxColor.Focus,
                )
            },
        )

        PillboxCard {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "计时",
                    style = MaterialTheme.typography.titleMedium,
                    color = PillboxColor.OnSurface,
                )
                Text(
                    text = "预设与自定义时长、暂停继续和提前结束在此接入。" +
                        "锁屏与应用重启后需要从持久化状态恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
        }

        if (sessions.isNotEmpty()) {
            PillboxCard {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "今日会话",
                        style = MaterialTheme.typography.titleMedium,
                        color = PillboxColor.OnSurface,
                    )
                    sessions.forEach { session ->
                        SessionRow(session)
                    }
                }
            }
        }
    }
}

/** 一条会话记录。 */
@Composable
private fun SessionRow(session: FocusSession) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatClock(session.startedAt, session.offsetMinutes),
            style = MaterialTheme.typography.bodyMedium,
            color = PillboxColor.OnSurface,
        )
        Text(
            text = statusText(session),
            style = MaterialTheme.typography.labelMedium,
            color = when (session.status) {
                FocusStatus.COMPLETED -> PillboxColor.Focus
                FocusStatus.CANCELLED -> PillboxColor.OnSurfaceMuted
                FocusStatus.RUNNING -> PillboxColor.Accent
            },
        )
    }
}

private fun statusText(session: FocusSession): String = when (session.status) {
    FocusStatus.COMPLETED -> "完成 ${session.activeSeconds / 60} 分钟"
    FocusStatus.CANCELLED -> "已取消"
    FocusStatus.RUNNING -> "进行中"
}

/**
 * 按保存的本地偏移格式化时点。
 *
 * 时区变化后仍显示当时的钟点，而不是换算后的时间。
 */
private fun formatClock(instant: java.time.Instant, offsetMinutes: Int): String =
    java.time.OffsetDateTime.ofInstant(
        instant,
        java.time.ZoneOffset.ofTotalSeconds(offsetMinutes * 60),
    ).toLocalTime().toString()

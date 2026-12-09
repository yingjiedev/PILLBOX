package com.pillbox.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor

/**
 * 圆角卡片容器。
 *
 * 使用 [Card] 而非固定高度的 [Surface]，
 * 保证系统字号放大时内容可以自然换行而不是被截断。
 */
@Composable
fun PillboxCard(
    modifier: Modifier = Modifier,
    containerColor: Color = PillboxColor.Surface,
    elevation: Dp = 10.dp,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation),
    ) {
        content()
    }
}

/**
 * 卡片内的标题。
 *
 * 标记为 heading，读屏用户可以按标题跳转。
 */
@Composable
fun PillboxSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = PillboxColor.OnSurface,
        modifier = modifier.semantics { heading() },
    )
}

/**
 * 状态标签。
 *
 * 状态同时由文字和形状（圆角胶囊）表达，颜色只作辅助识别。
 *
 * @param text 状态文字，必须自解释。
 * @param containerColor 背景色。
 * @param contentColor 文字颜色。
 * @param shape 形状，默认为胶囊形；用于用形状区分不同状态。
 */
@Composable
fun PillboxStatusChip(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = PillboxColor.AccentContainer,
    contentColor: Color = PillboxColor.OnAccentContainer,
    shape: androidx.compose.ui.graphics.Shape = CircleShape,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * 分区标题 + 说明文字。
 */
@Composable
fun PillboxHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            PillboxSectionTitle(title)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

/**
 * 占位说明块。
 *
 * 用于尚未接入的功能入口，向用户说明该能力的位置，
 * 同时给读屏用户提供等价信息。
 */
@Composable
fun PillboxPlaceholder(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
                .semantics(mergeDescendants = true) { contentDescription = "$title。$description" },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = PillboxColor.OnSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
        }
    }
}

/** 清除节点自身的语义，由子节点提供读屏内容。 */
fun Modifier.clearSemantics(): Modifier = this.clearAndSetSemantics { }

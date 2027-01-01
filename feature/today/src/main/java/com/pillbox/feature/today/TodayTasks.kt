package com.pillbox.feature.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.component.PillboxButtonStyle
import com.pillbox.core.designsystem.component.PillboxEntryIcon
import com.pillbox.core.designsystem.theme.PillboxColor

@Composable
internal fun TaskCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(PillboxColor.Surface).padding(horizontal = 14.dp),
        content = content,
    )
}

@Composable
internal fun TaskTitle(icon: EntrySymbol, title: String, modifier: Modifier = Modifier) {
    Row(
        modifier.semantics { heading() }.heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillboxEntryIcon(icon)
        Text(title, style = MaterialTheme.typography.titleLarge, color = PillboxColor.OnSurface)
    }
}

@Composable
internal fun ActivityCard(
    modifier: Modifier,
    icon: EntrySymbol,
    title: String,
    onOpen: () -> Unit,
    summary: @Composable () -> Unit,
    action: @Composable () -> Unit,
) {
    TaskCard(modifier) {
        Column(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = "打开$title", onClick = onOpen)
                .padding(top = 4.dp, bottom = 10.dp),
        ) {
            TaskTitle(icon, title)
            ProvideTextStyle(
                MaterialTheme.typography.bodyMedium.copy(color = PillboxColor.OnSurfaceVariant),
                summary,
            )
        }
        // 双列时用剩余高度对齐操作，单列滚动时按摘要本身的高度排版。
        Spacer(Modifier.weight(1f))
        HorizontalDivider(color = PillboxColor.Divider.copy(alpha = .65f))
        action()
    }
}

@Composable
internal fun TaskLink(label: String, onClick: () -> Unit, icon: ImageVector, modifier: Modifier = Modifier) {
    PillboxButton(label, onClick, modifier, style = PillboxButtonStyle.Text, trailingIcon = icon)
}

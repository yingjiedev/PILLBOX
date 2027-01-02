package com.pillbox.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor

/** 同一类入口跨页沿用相同颜色。图标与标题同时出现，不用于表示记录状态。 */
enum class EntrySymbol(val image: ImageVector, val background: Color) {
    Medbox(Icons.Rounded.MedicalServices, PillboxColor.EntryBlue),
    Period(Icons.Rounded.WaterDrop, PillboxColor.EntryCoral),
    Focus(Icons.Rounded.Timer, PillboxColor.EntryViolet),
    Symptoms(Icons.Rounded.Favorite, PillboxColor.EntryRed),
    MedicationGuide(Icons.Rounded.Medication, PillboxColor.EntryBlue),
    Relaxation(Icons.Rounded.Spa, PillboxColor.EntryViolet),
    About(Icons.Rounded.Info, PillboxColor.EntryViolet),
    Cards(Icons.Rounded.Dashboard, PillboxColor.EntryBlue),
    Update(Icons.Rounded.SystemUpdate, PillboxColor.EntryBlue),
    Privacy(Icons.Rounded.Shield, PillboxColor.EntryTeal),
    Backup(Icons.Rounded.Folder, PillboxColor.EntryViolet),
}

@Composable
fun PillboxEntryIcon(symbol: EntrySymbol, enabled: Boolean = true) {
    Icon(
        imageVector = symbol.image,
        contentDescription = null,
        modifier = Modifier.size(30.dp)
            .background(if (enabled) symbol.background else PillboxColor.ControlOutline, CircleShape)
            .padding(6.dp),
        tint = Color.White,
    )
}

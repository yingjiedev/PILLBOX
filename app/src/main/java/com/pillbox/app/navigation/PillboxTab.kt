package com.pillbox.app.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.ui.graphics.vector.ImageVector
import com.pillbox.core.model.navigation.PillboxRoute

/**
 * 底部四个入口。
 *
 * 顺序与图标含义固定：今日、药盒、经期、专注。
 */
enum class PillboxTab(
    /** 中文标题，同时作为底部栏文字标签。 */
    val title: String,
    /** 读屏时使用的说明文案。 */
    val description: String,
    /** 选中时使用的实心图标。 */
    val selectedIcon: ImageVector,
    /** 未选中时使用的描边图标。 */
    val unselectedIcon: ImageVector,
) {
    TODAY(
        title = "今日",
        description = "今日页，查看当天服药、经期和专注摘要",
        selectedIcon = Icons.Filled.WbSunny,
        unselectedIcon = Icons.Outlined.WbSunny,
    ),
    MEDBOX(
        title = "药盒",
        description = "药盒页，查看当前药板与服药记录",
        selectedIcon = Icons.Filled.Medication,
        unselectedIcon = Icons.Outlined.Medication,
    ),
    PERIOD(
        title = "经期",
        description = "经期页，查看月历与状态快记",
        selectedIcon = Icons.Filled.CalendarMonth,
        unselectedIcon = Icons.Outlined.CalendarMonth,
    ),
    FOCUS(
        title = "专注",
        description = "专注页，查看计时与今日累计",
        selectedIcon = Icons.Filled.Timer,
        unselectedIcon = Icons.Outlined.Timer,
    ),
    ;

    /** 路由名，与 [PillboxRoute] 对齐。 */
    val route: String
        get() = when (this) {
            TODAY -> PillboxRoute.TODAY
            MEDBOX -> PillboxRoute.PILLBOX
            PERIOD -> PillboxRoute.PERIOD
            FOCUS -> PillboxRoute.FOCUS
        }

    /** 目的地是否属于本 Tab，包含 `pillbox/date/...` 这类带参数的路由。 */
    fun matches(destinationRoute: String?): Boolean =
        destinationRoute == route || destinationRoute?.startsWith("$route/") == true
}

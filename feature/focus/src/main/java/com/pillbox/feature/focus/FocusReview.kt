package com.pillbox.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.calendarPageInset
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusMonthSummary
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusTag
import com.pillbox.core.model.focus.FocusTagStore
import com.pillbox.core.model.focus.FocusWeek
import com.pillbox.core.model.focus.FocusWeekSummary
import com.pillbox.core.model.focus.RunningSession
import java.time.LocalDate
import java.time.YearMonth

/** 周、月分别记住浏览位置。只持有选日，不缓存记录或统计结果。 */
@Stable
class FocusReviewState internal constructor(private val today: LocalDate) {
    var monthly by mutableStateOf(false)
        internal set
    var weekStart by mutableStateOf(FocusWeek.startOf(today))
        private set
    var month by mutableStateOf(YearMonth.from(today))
        private set

    private var collapsed by mutableStateOf(false)
    private var weekDay by mutableStateOf<LocalDate?>(null)
    private var monthDay by mutableStateOf<LocalDate?>(null)

    fun selectedDate(dates: List<LocalDate>): LocalDate? = when {
        monthly -> monthDay ?: dates.firstOrNull { YearMonth.from(it) == month }
        collapsed -> null
        else -> weekDay ?: dates.firstOrNull { it >= weekStart && it < weekStart.plusWeeks(1) }
    }

    internal fun browseWeek(date: LocalDate) {
        weekStart = FocusWeek.startOf(minOf(date, today))
        weekDay = null
        collapsed = false
    }

    internal fun browseMonth(value: YearMonth) {
        if (value != month) {
            month = value.coerceAtMost(YearMonth.from(today))
            monthDay = null
        }
    }

    internal fun select(date: LocalDate?) {
        if (monthly) {
            monthDay = date
        } else {
            weekDay = date
            collapsed = date == null
        }
    }

    // 用户手动点开的空白日可保留。原来有记录的日期被删空或移走时，回退到同一范围的最近日。
    internal fun forgetRemoved(removed: Set<LocalDate>) {
        if (weekDay in removed) weekDay = null
        if (monthDay in removed) monthDay = null
    }
}

@Composable
fun rememberFocusReviewState(today: LocalDate): FocusReviewState =
    remember(today) { FocusReviewState(today) }

private enum class Reveal { FromShortcut, InPlace }
private enum class ManualOrigin(val tag: String) { Today("today"), Week("week"), Month("month") }

@Composable
internal fun FocusReview(
    state: FocusReviewState,
    today: LocalDate,
    week: FocusWeekSummary,
    month: FocusMonthSummary,
    dates: List<LocalDate>,
    selectedDate: LocalDate?,
    sessions: List<FocusSession>,
    running: RunningSession?,
    tags: List<FocusTag>,
    tagStore: FocusTagStore,
    tagFilter: String?,
    onTagFilter: (String?) -> Unit,
    onAddManual: (String, LocalDate, Int, String?) -> String?,
    onEdit: (FocusSession) -> Unit,
    onDelete: (FocusSession) -> Unit,
    todaySection: @Composable (onViewHistory: () -> Unit) -> Unit,
) {
    val heading = remember { BringIntoViewRequester() }
    val firstSession = remember { BringIntoViewRequester() }
    var reveal by remember { mutableStateOf<Reveal?>(null) }
    var showJump by rememberSaveable { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    var previousDates by remember { mutableStateOf(dates) }
    LaunchedEffect(dates) {
        state.forgetRemoved(previousDates.toSet() - dates.toSet())
        previousDates = dates
    }

    fun locate(date: LocalDate) {
        state.monthly = false
        state.browseWeek(date)
        state.select(date)
        reveal = Reveal.FromShortcut
    }

    // 等待切换后的日期行布局完成。计时每秒更新不会打断浏览，也不会自动拉回已滚走的明细。
    LaunchedEffect(reveal) {
        if (reveal != null) {
            withFrameNanos { }
            if (reveal == Reveal.FromShortcut) heading.bringIntoView()
            firstSession.bringIntoView()
            reveal = null
        }
    }
    // 计时刷新时保持当前草稿。离开回顾中正在补记的日期时收起，避免把草稿带到另一天。
    var adding by remember(today) { mutableStateOf<ManualOrigin?>(null) }
    LaunchedEffect(state.monthly, selectedDate) {
        if (adding != ManualOrigin.Today) adding = null
    }
    val entry: @Composable (ManualOrigin, LocalDate) -> Unit = { origin, day ->
        if (adding == origin) {
            ManualFocusForm(
                initialDate = day,
                today = today,
                onCancel = { adding = null },
                tags = tags,
                tagStore = tagStore,
                onSave = { id, date, minutes, tagId ->
                    val failure = onAddManual(id, date, minutes, tagId)
                    // 新记录不属于当前筛选时，回到全部，保证补记后可以直接核对。
                    if (failure == null && tagFilter != null && tagFilter != tagId.orEmpty()) onTagFilter(null)
                    failure
                },
                onSaved = { date ->
                    adding = null
                    if (origin == ManualOrigin.Month) {
                        state.browseMonth(YearMonth.from(date))
                        state.select(date)
                        if (date != day) reveal = Reveal.InPlace
                    } else if (date != day) {
                        locate(date)
                    } else if (origin == ManualOrigin.Week) {
                        state.select(date)
                    }
                },
            )
        } else {
            ManualFocusButton(origin.tag, day) { adding = origin }
        }
    }
    todaySection { locate(dates.firstOrNull() ?: today) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
        entry(ManualOrigin.Today, today)
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = calendarPageInset())) {
        HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 18.dp), color = PillboxColor.Divider)
        ReviewHeader(
            monthly = state.monthly,
            onMode = { state.monthly = it },
            onInfo = { showRules = true },
            modifier = Modifier.bringIntoViewRequester(heading),
        )
        FocusTagFilter(tags, tagFilter, onTagFilter)
        val details: @Composable () -> Unit = {
            ReviewSessions(
                sessions = sessions,
                tags = tags,
                running = running,
                monthly = state.monthly,
                firstSession = firstSession,
                onEdit = onEdit,
                onDelete = onDelete,
            )
            if (selectedDate != null && selectedDate <= today) {
                Box(Modifier.fillMaxWidth().padding(end = if (state.monthly) 0.dp else 16.dp)) {
                    entry(if (state.monthly) ManualOrigin.Month else ManualOrigin.Week, selectedDate)
                }
            }
        }
        if (state.monthly) {
            FocusMonth(
                summary = month,
                today = today,
                selectedDate = selectedDate,
                historyDates = dates,
                onSelectMonth = state::browseMonth,
                onSelectDate = {
                    state.select(it)
                    reveal = Reveal.InPlace
                },
                filtered = tagFilter != null,
                details = details,
            )
        } else {
            ReviewWeek(
                week = week,
                today = today,
                dates = dates,
                selected = selectedDate,
                onWeek = state::browseWeek,
                onSelect = {
                    state.select(if (it == selectedDate) null else it)
                    reveal = if (it == selectedDate) null else Reveal.InPlace
                },
                filtered = tagFilter != null,
                details = details,
            )
            if (dates.isEmpty()) {
                Text(
                    if (tagFilter == null) "还没有历史记录" else "这个标签下还没有记录",
                    Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp),
                    color = PillboxColor.OnSurfaceMuted, style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                TextButton(
                    onClick = { showJump = true },
                    modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.CalendarToday, null, Modifier.size(20.dp))
                    Text("定位日期", Modifier.padding(start = 8.dp), color = PillboxColor.Accent)
                }
            }
        }
    }

    if (showJump) {
        HistoryDateDialog(
            today = today,
            dates = dates,
            onDismiss = { showJump = false },
            onSelect = {
                showJump = false
                locate(it)
            },
        )
    }
    if (showRules) {
        AlertDialog(
            onDismissRequest = { showRules = false },
            title = { Text("统计说明") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("每周从周一开始。跨天、跨周或跨月的专注，时长都计入开始日。")
                    Text("手动补记计入你选择的日期，不生成计时起止时间。")
                    Text("只统计已完成的专注，同一天完成多段只算一个活跃日。")
                    Text("手动补记按选择的日期计入统计，不启动计时。")
                    Text("周视图的横条越长，当天专注越久。月历按当月最长单日时长分为四档，颜色越深，专注越久。小圆点表示当天有记录，累计时长为零。")
                }
            },
            confirmButton = { TextButton(onClick = { showRules = false }) { Text("知道了") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewHeader(monthly: Boolean, onMode: (Boolean) -> Unit, onInfo: () -> Unit, modifier: Modifier) {
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("专注回顾", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = onInfo, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Info, "统计说明", Modifier.size(18.dp), tint = PillboxColor.OnSurfaceMuted)
            }
        }
        Box(Modifier.width(116.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.matchParentSize().padding(vertical = 6.dp)
                    .background(Color.White.copy(alpha = .55f), CircleShape).border(1.dp, Color.White, CircleShape),
            )
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                listOf("周", "月").forEachIndexed { i, label ->
                    val active = monthly == (i == 1)
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .selectable(active, role = Role.Tab) { onMode(i == 1) }
                            .padding(horizontal = 2.dp, vertical = 8.dp)
                            .background(if (active) PillboxColor.Period else Color.Transparent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (active) Color.White else PillboxColor.OnSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}

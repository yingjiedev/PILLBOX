package com.pillbox.app.navigation

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.core.designsystem.component.PillboxFloatingBar
import com.pillbox.core.designsystem.component.PillboxPageBackground
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.PrivateNote
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.today.TodayOverview
import com.pillbox.core.model.today.yesterdayReview
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import com.pillbox.feature.today.TodayCard
import com.pillbox.feature.today.TodayScreen
import java.io.File
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #112 仅向真实今日页注入合成摘要。导航回调单独核对，不打开设备上的个人记录。 */
@RunWith(AndroidJUnit4::class)
class PrivateTodayTest {
    @get:Rule val compose = createComposeRule()

    private val privateMode = mutableStateOf(true)
    private val visible = mutableStateOf<List<TodayCard>>(TodayCard.entries)
    private val opened = mutableListOf<String>()
    private val day = SampleData.BASE_DATE

    @Test
    fun onlyDateSettingsAndSelectedNamesRemainWhenPrivate() {
        launch()
        assertPrivate("药盒", "经期", "专注")
        capture("today")
        entry(TodayCard.MEDBOX, "药盒").performClick()
        entry(TodayCard.PERIOD, "经期").performClick()
        entry(TodayCard.FOCUS, "专注").performClick()
        settings().performClick()
        assertEquals(listOf("药盒", "经期", "专注", "设置"), opened)
    }

    @Test
    fun honorsCardOrderAndNeverAddsHiddenRunningOrReminderDetails() {
        visible.value = listOf(TodayCard.FOCUS, TodayCard.MEDBOX, TodayCard.FOCUS)
        launch()
        assertPrivate("专注", "药盒")
        val focus = entry(TodayCard.FOCUS, "专注").getUnclippedBoundsInRoot()
        val medicine = entry(TodayCard.MEDBOX, "药盒").getUnclippedBoundsInRoot()
        assertTrue(focus.bottom <= medicine.top)
        compose.onNodeWithTag("today-private-PERIOD").assertDoesNotExist()
        capture("today-order")
        compose.runOnIdle { visible.value = listOf(TodayCard.PERIOD) }
        assertPrivate("经期")
        compose.onNodeWithTag("today-private-MEDBOX").assertDoesNotExist()
        compose.onNodeWithTag("today-private-FOCUS").assertDoesNotExist()
        compose.onNodeWithTag("today-home-running").assertDoesNotExist()
        compose.onNodeWithTag("today-home-reminder").assertDoesNotExist()
        compose.runOnIdle { visible.value = emptyList() }
        assertPrivate()
        settings().performClick()
        assertEquals(listOf("设置"), opened)
    }

    @Test
    fun enablingPrivacyRemovesOpenQuickActionsAndDisablingRestoresSummariesOnly() {
        privateMode.value = false
        launch()
        compose.onNodeWithText("已服用").assertExists()
        compose.onNodeWithText("出血第 2 天").assertExists()
        compose.onNodeWithText("今日 25 分钟").assertExists()
        compose.onNodeWithContentDescription("快速记录").performClick()
        compose.onNodeWithText("补记服药").assertIsDisplayed()
        compose.runOnIdle { privateMode.value = true }
        assertPrivate("药盒", "经期", "专注")
        compose.runOnIdle { privateMode.value = false }
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.onNodeWithContentDescription("快速记录").assertExists()
        compose.onNodeWithText("出血第 2 天").assertExists()
        compose.onNodeWithText("今日 25 分钟").assertExists()
        assertTrue(opened.isEmpty())
    }

    @Test
    fun narrowDoubleFontKeepsEverySelectedModuleAndSettingsReachable() {
        launch(narrow = true)
        assertPrivate("药盒", "经期", "专注")
        settings().performClick()
        capture("today-narrow")
        entry(TodayCard.MEDBOX, "药盒").performClick()
        entry(TodayCard.PERIOD, "经期").performClick()
        entry(TodayCard.FOCUS, "专注").performClick()
        assertEquals(listOf("设置", "药盒", "经期", "专注"), opened)
    }

    private fun entry(card: TodayCard, title: String) =
        compose.onNodeWithTag("today-private-${card.name}").performScrollTo()
            .assertIsDisplayed().assert(hasText(title)).assertHasClickAction()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

    private fun settings() =
        compose.onNodeWithContentDescription("设置").performScrollTo().assertIsDisplayed()
            .assertHasClickAction().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

    private fun assertPrivate(vararg names: String) {
        compose.onNodeWithTag("today-private").assertIsDisplayed()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.onNodeWithContentDescription("快速记录").assertDoesNotExist()
        compose.onNodeWithContentDescription("选择日期", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("2026年12月7日，周一").assertHasNoClickAction()
        compose.onNodeWithTag("day-summary").assertDoesNotExist()
        val descendants = hasAnyAncestor(hasTestTag("today-private"))
        compose.onAllNodes(descendants and hasClickAction()).assertCountEquals(names.size + 1)
        // 使用白名单检查两棵语义树，避免隐藏视觉内容后仍能从子节点、状态或操作标签读出详情。
        val allowed = setOf(
            "今日", "设置", "12月", "周一", "12月7日  周一", "2026年12月7日，周一",
        ) + names + names.map { "打开$it" }
        for (unmerged in listOf(false, true)) {
            val nodes = compose.onAllNodes(descendants, useUnmergedTree = unmerged).fetchSemanticsNodes()
            assertTrue(nodes.isNotEmpty())
            nodes.forEach { node ->
                val config = node.config
                val words = buildList<String> {
                    config.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
                    config.getOrNull(SemanticsProperties.ContentDescription)?.let { addAll(it) }
                    config.getOrNull(SemanticsProperties.StateDescription)?.let { add(it) }
                    config.getOrNull(SemanticsProperties.EditableText)?.let { add(it.text) }
                    config.getOrNull(SemanticsProperties.Error)?.let { add(it) }
                    config.getOrNull(SemanticsActions.OnClick)?.label?.let { add(it) }
                }
                assertTrue("私密模式出现了额外的可读内容", words.all { it in allowed })
            }
        }
    }

    private fun overview(): TodayOverview {
        val clock = SampleData.baseClock()
        val board = SampleData.boardA()
        val pills = PillboxService(
            clock,
            InMemoryPillboxStore(
                PillboxRecords(
                    boards = listOf(board), currentBoardId = board.id, logs = listOf(SampleData.baseDoseLog()),
                    reminderSettings = ReminderSettings(enabled = true, time = LocalTime.of(21, 0)),
                ),
            ),
        )
        val period = PeriodService(
            clock, InMemoryPeriodStore(
                PeriodRecords(
                    periods = listOf(SampleData.ongoingBleeding()), symptoms = listOf(SampleData.baseSymptom()),
                    notes = mapOf(day to PrivateNote("仅用于验证的合成备注")),
                ),
            ),
        )
        val focus = FocusService(
            clock, InMemoryFocusStore(listOf(SampleData.completedFocusSessionOn(day, clock))), FakeMonotonicTimer(),
        )
        focus.start(15 * 60)
        return TodayOverview.of(
            medication = pills.summaryOn(day), period = period.todaySummary(), focus = focus.todaySummary(),
            thumbnail = pills.thumbnail(day), focusWeek = focus.weekSummary(day),
            yesterdayReview = pills.yesterdayReview(day, null),
        )
    }

    private fun launch(narrow: Boolean = false) {
        val sample = overview()
        val unexpected = { error("私密模式不能调用任何记录操作") }
        compose.setContent {
            val content: @Composable () -> Unit = {
                PillboxTheme {
                    PillboxPageBackground(journal = true) {
                        Scaffold(
                            containerColor = Color.Transparent,
                            bottomBar = { PillboxFloatingBar { PillboxBottomBar(PillboxTab.TODAY, {}) } },
                        ) { inset ->
                            TodayScreen(
                                modifier = Modifier.padding(inset).consumeWindowInsets(inset),
                                hideToday = privateMode.value,
                                visibleCards = visible.value,
                                today = day,
                                overview = sample,
                                review = { error("不应读取按日详情") },
                                onCreateBoard = unexpected,
                                onMarkTaken = unexpected,
                                onUndo = unexpected,
                                onStartFocus = unexpected,
                                onOpenMedbox = { opened += "药盒" },
                                onOpenPeriod = { opened += "经期" },
                                onOpenFocus = { opened += "专注" },
                                onOpenSettings = { opened += "设置" },
                                reminderWarning = "合成提醒失败提示",
                                nextReminder = day,
                                onOpenReminder = unexpected,
                                onOpenPillDate = { unexpected() },
                                onViewYesterday = { unexpected() },
                                onIgnoreYesterday = { unexpected() },
                                onQuickPeriod = { _, _ -> unexpected() },
                                medicationError = "合成记录失败提示",
                            )
                        }
                    }
                }
            }
            if (narrow) {
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                        DeviceConfigurationOverride.FontScale(2f),
                ) { content() }
            } else content()
        }
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("capturePrivacy") != "true") return
        val source = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        source.waitForIdleSync()
        SystemClock.sleep(450)
        val bitmap = checkNotNull(source.uiAutomation.takeScreenshot())
        try {
            val dir = File(source.targetContext.filesDir, "privacy-qa").apply { mkdirs() }
            File(dir, "privacy-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }
}

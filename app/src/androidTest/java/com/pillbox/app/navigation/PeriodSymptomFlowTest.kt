package com.pillbox.app.navigation

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.CommonSymptomPreferences
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.PeriodStore
import com.pillbox.core.model.period.PrivateNote
import com.pillbox.core.model.period.SleepLevel
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.store.StorageState
import com.pillbox.core.testing.InMemoryFocusStore
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 经期快记的界面流程。
 *
 * 对应 Issue #7 的验收条件：每项可单独填写、编辑与清除；
 * 「未填写」与「无痛经」在界面上可区分；
 * 切换日期显示对应记录，历史日期可补记。
 */
@RunWith(AndroidJUnit4::class)
class PeriodSymptomFlowTest {

    @get:Rule
    val compose = createComposeRule()

    private val periodStore = InMemoryPeriodStore()
    private val pillboxStore = InMemoryPillboxStore()

    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()

    private val amountDay = LocalDate.of(2027, 1, 25)
    private val previousDay = amountDay.minusDays(1)
    private val amountSample = PeriodRecords(
        periods = listOf(BleedingPeriod("current", previousDay)),
        symptoms = listOf(SymptomDay(amountDay, pain = PainLevel.MILD, mood = MoodLevel.CALM)),
        amounts = mapOf(previousDay to BleedingAmount.LIGHT),
    )

    @Test
    fun amountEditsStayOnOneDayAndRefreshMonthReview() {
        openAmountDay(amountSample)
        compose.onNodeWithTag("amount-clear").assertDoesNotExist()
        val moderate = compose.onNodeWithTag("amount-MODERATE")
        moderate.assertIsNotSelected()
        captureAmount("entry")
        moderate.performClick().assertIsSelected()
        captureAmount("saved")
        // 再点选中项不会误清空。只有明确点清空才回到未填写。
        moderate.performClick().assertIsSelected()
        val review = compose.onNodeWithTag("amount-review-$amountDay")
        review.performScrollTo().assertTextEquals("1 月 25 日 · 出血量中等")
        compose.onNodeWithTag("amount-review-$previousDay").performScrollTo()
            .assertTextEquals("1 月 24 日 · 出血量少量")
        captureAmount("review")
        tapDay("2027 年 1 月 24 日，周日，已记录出血，出血量少量")
        compose.onNodeWithTag("amount-LIGHT").assertIsSelected()
        review.performScrollTo().performClick()
        moderate.assertIsSelected()
        compose.onNodeWithTag("amount-HEAVY").performScrollTo().performClick().assertIsSelected()
        moderate.assertIsNotSelected()
        review.assertTextEquals("1 月 25 日 · 出血量较多")
        compose.onNodeWithContentDescription("2027 年 1 月 25 日，周一，今天，已记录出血，出血量较多")
            .assertIsSelected()
        assertEquals(amountSample.amounts + (amountDay to BleedingAmount.HEAVY), periodStore.records.value.amounts)
        compose.onNodeWithTag("amount-clear").performScrollTo().performClick()
        review.assertDoesNotExist()
        compose.onNodeWithTag("amount-HEAVY").assertIsNotSelected()
        assertEquals(amountSample, periodStore.records.value)
    }

    @Test
    fun amountDeleteKeepsHistoryAndSymptoms() {
        val initial = amountSample.copy(amounts = amountSample.amounts + (amountDay to BleedingAmount.MODERATE))
        openAmountDay(initial)
        openAmountDelete()
        compose.onNodeWithText("2027 年 1 月 24 日 · 少量").assertExists()
        compose.onNodeWithText("2027 年 1 月 25 日 · 中等").assertExists()
        captureAmount("impact")
        compose.onNodeWithTag("amount-cancel").performScrollTo().performClick()
        assertEquals(initial, periodStore.records.value)
        tap("删除这段记录")
        compose.onNodeWithTag("amount-keep").performScrollTo().performClick()
        compose.onNodeWithTag("amount-confirm").assertDoesNotExist()
        assertEquals(initial.copy(periods = emptyList()), periodStore.records.value)
        compose.onNodeWithText("当天没有出血区间。").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("amount-MODERATE").assertIsSelected()
        compose.onNodeWithContentDescription("痛经，已记为轻度").assertExists()
        compose.onNodeWithText("实际出血 0 天").assertExists()
        compose.onNodeWithTag("amount-review-$previousDay").performScrollTo().performClick()
        compose.onNodeWithTag("amount-LIGHT").assertIsSelected()
    }

    @Test
    fun amountDeleteClearsOnlyAffectedDaysAndKeepsSymptoms() {
        // 24 日还有另一段出血，删除 24 日开始的区间只能影响 25 日。
        val retained = BleedingPeriod("other", previousDay, previousDay)
        val initial = amountSample.copy(
            periods = amountSample.periods + retained,
            amounts = amountSample.amounts + (amountDay to BleedingAmount.SPOTTING),
        )
        openAmountDay(initial)
        openAmountDelete()
        compose.onNodeWithText("2027 年 1 月 24 日 · 少量").assertDoesNotExist()
        compose.onNodeWithText("2027 年 1 月 25 日 · 点滴").assertExists()
        compose.onNodeWithTag("amount-remove").performScrollTo().performClick()
        compose.onNodeWithTag("amount-section").assertDoesNotExist()
        compose.onNodeWithTag("amount-review-$amountDay").assertDoesNotExist()
        compose.onNodeWithTag("amount-review-$previousDay").assertTextEquals("1 月 24 日 · 出血量少量")
        compose.onNodeWithText("实际出血 1 天").assertExists()
        compose.onNodeWithContentDescription("情绪，已记为平稳").assertExists()
        assertEquals(amountSample.copy(periods = listOf(retained)), periodStore.records.value)
    }

    @Test
    fun amountOptionsRemainAccessibleOnNarrowLargeText() {
        openAmountDay(amountSample, narrow = true)
        for (amount in BleedingAmount.entries) {
            val option = compose.onNodeWithTag("amount-${amount.name}")
                .performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .assert(hasContentDescription("出血量，${amount.label}"))
            option.assertIsNotSelected().performClick().assertIsSelected()
            if (amount == BleedingAmount.MODERATE) captureAmount("narrow")
        }
        compose.onNodeWithTag("amount-clear").performScrollTo()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            .assert(hasContentDescription("清空当天出血量")).performClick()
        compose.onNodeWithTag("amount-clear").assertDoesNotExist()
        assertEquals(amountSample, periodStore.records.value)
    }

    private fun openAmountDay(records: PeriodRecords, narrow: Boolean = false) {
        periodStore.save(records)
        launchAt("2027-01-25T02:00:00Z", narrow)
        openTab(PillboxTab.PERIOD)
        compose.onNodeWithText("出血第 2 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("amount-section").performScrollTo().assertIsDisplayed()
    }

    private fun openAmountDelete() {
        compose.onNodeWithContentDescription("编辑出血记录").performScrollTo().performClick()
        tap("删除这段记录")
        compose.onNodeWithTag("amount-confirm").assertIsDisplayed()
    }

    private val currentNote = "傍晚散步了一会儿，回来后早早休息。"
    private val previousNote = "下午在窗边读完了那本书。"
    private val noteSample = amountSample.copy(
        amounts = amountSample.amounts + (amountDay to BleedingAmount.MODERATE),
        notes = mapOf(previousDay to PrivateNote(previousNote), amountDay to PrivateNote(currentNote)),
    )

    @Test
    fun noteIsHiddenOnEntryAndWhenChangingDates() {
        openNoteDay()
        compose.onAllNodesWithTag("note-marker", useUnmergedTree = true).assertCountEquals(2)
        noteAction("visibility").assert(hasContentDescription("显示备注"))
        assertNoteHidden()
        captureNote("entry")
        noteAction("visibility").performClick()
        compose.onNodeWithTag("note-body").performScrollTo().assertIsDisplayed().assertTextEquals(currentNote)
        captureNote("visible")
        noteAction("visibility").assert(hasContentDescription("隐藏备注")).performClick()
        assertNoteHidden()

        // 展开时直接切换到另一个有备注的日期，两日的正文都应重新隐藏。
        noteAction("visibility").performClick()
        tapDay("2027 年 1 月 24 日，周日，已记录出血，出血量少量，有私密备注")
        assertNoteHidden()
        noteAction("visibility").performClick()
        compose.onNodeWithTag("note-body").assertTextEquals(previousNote)
        tapDay("2027 年 1 月 25 日，周一，今天，已记录出血，出血量中等，有私密备注")
        assertNoteHidden()
        assertEquals(noteSample, periodStore.records.value)
    }

    @Test
    fun noteWarnsBeforeDiscardAndNeverSavesDraft() {
        openNoteDay()
        noteAction("edit").assert(hasContentDescription("编辑私密备注")).performClick()
        val input = compose.onNodeWithTag("note-input")
        input.assert(hasText(currentNote))
        captureNote("edit")
        val draft = "改成明天再去散步。"
        input.performTextReplacement(draft)
        noteAction("cancel").performClick()
        val resume = noteAction("continue")
        captureNote("discard")
        resume.performClick()
        input.assert(hasText(draft))
        assertEquals(noteSample, periodStore.records.value)
        noteAction("cancel").performClick()
        noteAction("discard").performClick()
        input.assertDoesNotExist()
        assertNoteHidden(draft)
        assertEquals(noteSample, periodStore.records.value)
        noteAction("edit").performClick()
        input.assert(hasText(currentNote))
    }

    @Test
    fun noteDeletionKeepsOtherDatesBleedingAmountsAndSymptoms() {
        openNoteDay()
        noteAction("edit").performClick()
        noteAction("delete").performClick()
        noteAction("cancel-delete").performClick()
        compose.onNodeWithTag("note-input").assert(hasText(currentNote))
        assertEquals(noteSample, periodStore.records.value)
        noteAction("delete").performClick()
        val confirm = noteAction("confirm-delete")
        captureNote("delete")
        confirm.performClick()
        noteAction("add")
        compose.onNodeWithTag("note-visibility").assertDoesNotExist()
        compose.onAllNodesWithTag("note-marker", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithContentDescription("2027 年 1 月 25 日，周一，今天，已记录出血，出血量中等")
            .assertIsSelected()
        assertNoteHidden()
        assertEquals(noteSample.copy(notes = noteSample.notes - amountDay), periodStore.records.value)
    }

    @Test
    fun noteCanBeCreatedWithoutBleedingAndRetriedAfterFailure() {
        val rejectFirstWrite = object : PeriodStore by periodStore {
            private var rejected = false
            override fun save(records: PeriodRecords): Boolean {
                if (rejected) return periodStore.save(records)
                rejected = true
                return false
            }
        }
        launchAt("2027-01-25T02:00:00Z", store = rejectFirstWrite)
        openTab(PillboxTab.PERIOD)
        noteAction("add").performClick()
        val input = compose.onNodeWithTag("note-input")
        input.performTextReplacement("  ")
        compose.onNodeWithTag("note-save").assertIsNotEnabled()
        input.performTextReplacement(currentNote)
        captureNote("typing")
        noteAction("save").performTouchInput { click() }
        compose.onNodeWithTag("note-error").assertExists()
        input.assert(hasText(currentNote))
        assertEquals(PeriodRecords(), periodStore.records.value)
        input.assertIsNotFocused()
        // 不靠语义点击或测试滚动绕过键盘，等重试按钮整个进入可见区域。
        compose.waitUntil(timeoutMillis = 5_000) {
            val button = compose.onNodeWithTag("note-retry").fetchSemanticsNode()
            button.boundsInRoot.height >= button.size.height - 1f
        }
        val retry = noteAction("retry")
        captureNote("failure")
        retry.performTouchInput { click() }
        noteAction("visibility")
        assertNoteHidden()
        assertEquals(PeriodRecords(notes = mapOf(amountDay to PrivateNote(currentNote))), periodStore.records.value)
    }

    @Test
    fun noteRemainsAccessibleOnNarrowLargeText() {
        openNoteDay(narrow = true)
        noteAction("visibility").performClick()
        compose.onNodeWithTag("note-body").performScrollTo().assertTextEquals(currentNote)
        captureNote("narrow")
        noteAction("edit").performClick()
        val corrected = "散步后读了一会儿书。"
        compose.onNodeWithTag("note-input").performTextReplacement(corrected)
        noteAction("save").performClick()
        assertNoteHidden(corrected)
        noteAction("visibility").performClick()
        compose.onNodeWithTag("note-body").performScrollTo().assertTextEquals(corrected)
        assertEquals(
            noteSample.copy(notes = noteSample.notes + (amountDay to PrivateNote(corrected))),
            periodStore.records.value,
        )
    }

    private fun openNoteDay(narrow: Boolean = false) {
        periodStore.save(noteSample)
        launchAt("2027-01-25T02:00:00Z", narrow)
        openTab(PillboxTab.PERIOD)
    }

    private fun noteAction(name: String): SemanticsNodeInteraction {
        val node = compose.onNodeWithTag("note-$name")
        // 日期卡可能在视口底部只露出按钮上沿；确认弹窗则可能没有滚动父节点。
        if (name == "add" || name == "edit" || name == "visibility" || !node.isDisplayed()) node.performScrollTo()
        return node.assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    /** 收起后包括日历、摘要和未合并的读屏节点在内，均不应包含任一天的正文。 */
    private fun assertNoteHidden(vararg additional: String) {
        compose.onNodeWithTag("note-body").assertDoesNotExist()
        for (text in listOf(currentNote, previousNote) + additional) {
            compose.onAllNodes(
                hasText(text, substring = true) or hasContentDescription(text, substring = true),
                useUnmergedTree = true,
            ).assertCountEquals(0)
        }
    }

    private val commonPair = setOf(CommonSymptom.HEADACHE, CommonSymptom.BLOATING)
    private val commonSample = noteSample.copy(commonSymptoms = mapOf(amountDay to commonPair))

    @Test
    fun commonSymptomsStartCollapsedAndUndoOnlyLastChange() {
        openCommonPanel(noteSample)
        commonControl("toggle").assert(hasStateDescription("已折叠"))
        captureCommon("collapsed")
        expandCommon()
        val headache = commonOption(CommonSymptom.HEADACHE)
        headache.assertIsOff().performClick().assertIsOn()
        commonOption(CommonSymptom.BLOATING).assertIsOff().performClick().assertIsOn()
        assertEquals(commonSample, periodStore.records.value)
        captureCommon("selected")
        val close = compose.onNodeWithContentDescription("关闭状态快记")
        val position = close.fetchSemanticsNode().boundsInRoot
        headache.performClick().assertIsOff()
        compose.onNodeWithText("头痛已清除").assertIsDisplayed()
        assertEquals(setOf(CommonSymptom.BLOATING), periodStore.records.value.commonSymptoms[amountDay])
        compose.onNodeWithText("撤销").assertHeightIsAtLeast(48.dp).performClick()
        headache.assertIsOn()
        assertEquals(position, close.fetchSemanticsNode().boundsInRoot)
        assertEquals(commonSample, periodStore.records.value)
        closeSheet()
        tap("记症状")
        expandCommon()
        commonOption(CommonSymptom.HEADACHE).assertIsOn()
        commonOption(CommonSymptom.BLOATING).assertIsOn()
        compose.onNodeWithText("撤销").assertDoesNotExist()
    }

    @Test
    fun commonPreferencesReorderAndHideWithoutDeletingHistory() {
        openCommonPanel(commonSample)
        expandCommon()
        commonControl("manage").performClick()
        commonControl("up-BACKACHE").performClick()
        commonControl("visible-HEADACHE").assertIsOn().performClick().assertIsOff()
        commonControl("visible-FATIGUE").assertIsOff().performClick().assertIsOn()
        captureCommon("preferences")
        commonControl("done").performClick()
        val defaults = CommonSymptomPreferences()
        val updated = defaults.copy(
            order = listOf(CommonSymptom.BACKACHE, CommonSymptom.HEADACHE) + defaults.order.drop(2),
            visible = defaults.visible - CommonSymptom.HEADACHE + CommonSymptom.FATIGUE,
        )
        assertEquals(commonSample.copy(commonPreferences = updated), periodStore.records.value)
        compose.onNodeWithTag("common-HEADACHE").assertDoesNotExist()
        commonOption(CommonSymptom.FATIGUE).assertIsOff()
        commonOption(CommonSymptom.BLOATING).assertIsOn()
        compose.onNodeWithText("头痛已记录，已隐藏", substring = true).performScrollTo().assertIsDisplayed()
        captureCommon("hidden")
        closeSheet()
        // 从快记隐藏后，仍可以按这个症状找回历史日期。
        commonControl("filter-HEADACHE").performClick()
        commonControl("day-$amountDay").performClick()
        expandCommon()
        commonControl("manage").performClick()
        commonControl("visible-HEADACHE").assertIsOff().performClick()
        commonControl("done").performClick()
        val first = commonOption(CommonSymptom.BACKACHE).fetchSemanticsNode().positionInRoot
        val second = commonOption(CommonSymptom.HEADACHE).assertIsOn().fetchSemanticsNode().positionInRoot
        assertTrue(first.y < second.y || first.y == second.y && first.x < second.x)
        assertEquals(commonSample.commonSymptoms, periodStore.records.value.commonSymptoms)
    }

    @Test
    fun commonFailureRetriesWithoutTogglingAgain() {
        // 第一次在写入前拒绝，第二次接受快照后模拟后台保存失败。
        val failing = object : PeriodStore by periodStore {
            override val storageState = MutableStateFlow(StorageState.SAVED)
            var writes = 0
            var retries = 0
            override fun save(records: PeriodRecords): Boolean {
                if (++writes == 1) return false
                periodStore.save(records)
                storageState.value = StorageState.SAVE_FAILED
                return true
            }
            override fun retry() {
                retries++
                storageState.value = StorageState.SAVED
            }
        }
        openCommonPanel(noteSample, store = failing)
        expandCommon()
        val headache = commonOption(CommonSymptom.HEADACHE)
        headache.performClick().assertIsOff()
        compose.onNodeWithText("保存失败，请重试。").assertIsDisplayed()
        assertEquals(noteSample, periodStore.records.value)
        headache.performClick().assertIsOn()
        val retry = compose.onNodeWithText("重试保存").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        captureCommon("failure")
        retry.performClick().assertDoesNotExist()
        headache.assertIsOn()
        assertEquals(2, failing.writes)
        assertEquals(1, failing.retries)
        assertEquals(noteSample.copy(commonSymptoms = mapOf(amountDay to setOf(CommonSymptom.HEADACHE))),
            periodStore.records.value)
    }

    @Test
    fun commonReviewFiltersAndReopensOriginalDay() {
        val sample = noteSample.copy(
            commonSymptoms = mapOf(previousDay to commonPair, amountDay to setOf(CommonSymptom.BACKACHE)),
        )
        periodStore.save(sample)
        launchAt("2027-01-25T02:00:00Z")
        openTab(PillboxTab.PERIOD)
        // 24 日只有常用项，25 日同时写了四项快记与常用项，按日期去重。
        compose.onNodeWithText("有快记 2 天").performScrollTo().assertIsDisplayed()
        commonControl("filter-HEADACHE").assert(hasText("头痛 · 1 天")).performClick()
        compose.onNodeWithTag("common-day-$amountDay").assertDoesNotExist()
        val previous = commonControl("day-$previousDay").assertTextEquals("1 月 24 日 · 头痛、腹胀")
        captureCommon("review")
        previous.performClick()
        expandCommon()
        commonOption(CommonSymptom.HEADACHE).assertIsOn()
        commonOption(CommonSymptom.BACKACHE).assertIsOff()
        commonOption(CommonSymptom.NAUSEA).performClick().assertIsOn()
        closeSheet()
        compose.onNodeWithContentDescription("2027 年 1 月 24 日，周日，已记录出血", substring = true)
            .assertIsSelected()
        val expected = sample.commonSymptoms + (previousDay to (commonPair + CommonSymptom.NAUSEA))
        assertEquals(sample.copy(commonSymptoms = expected), periodStore.records.value)
    }

    @Test
    fun commonLargeTextKeepsActionsReachable() {
        openCommonPanel(commonSample, narrow = true)
        expandCommon()
        for (option in CommonSymptom.entries.take(4)) {
            val item = commonOption(option)
            if (option in commonPair) item.assertIsOn() else item.assertIsOff()
        }
        captureCommon("narrow")
        commonControl("manage").performClick()
        commonControl("visible-DIARRHEA").assertIsOff().performClick().assertIsOn()
        commonControl("up-DIARRHEA").performClick()
        commonControl("cancel").performClick()
        compose.onNodeWithTag("common-DIARRHEA").assertDoesNotExist()
        closeSheet()
        assertEquals(commonSample, periodStore.records.value)
    }

    private fun openCommonPanel(sample: PeriodRecords, narrow: Boolean = false, store: PeriodStore = periodStore) {
        periodStore.save(sample)
        launchAt("2027-01-25T02:00:00Z", narrow, store)
        openTab(PillboxTab.PERIOD)
        tap("记症状")
    }

    private fun expandCommon() {
        compose.onNodeWithTag("common-HEADACHE").assertDoesNotExist()
        commonControl("toggle").assert(hasStateDescription("已折叠")).performClick()
        commonControl("toggle").assert(hasStateDescription("已展开"))
    }

    private fun commonControl(name: String): SemanticsNodeInteraction {
        val node = compose.onNodeWithTag("common-$name")
        if ((name != "done" && name != "cancel") || !node.isDisplayed()) node.performScrollTo()
        return node.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    private fun commonOption(symptom: CommonSymptom) = commonControl(symptom.name)
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        .assert(hasContentDescription("常用症状，${symptom.label}"))

    private fun captureCommon(name: String) = capturePeriodFixture("captureCommon", "common", name)

    private fun captureAmount(name: String) = capturePeriodFixture("captureAmount", "amount", name)

    private fun captureNote(name: String) = capturePeriodFixture("captureNote", "note", name)

    /** 仅在显式指定对应参数时截取合成样本，图片保存在测试应用私有目录。 */
    private fun capturePeriodFixture(flag: String, prefix: String, name: String) {
        if (InstrumentationRegistry.getArguments().getString(flag) != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        // 等待窗口呈现，尤其是编辑面板上的二次确认对话框。
        SystemClock.sleep(600)
        val frame = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            val dir = File(instrumentation.targetContext.filesDir, "$prefix-qa").apply { mkdirs() }
            File(dir, "$prefix-$name.png").outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            frame.recycle()
        }
    }

    @Test
    fun originalClosePositionCannotChangeMildPainToSevere() {
        launchAt("2027-01-01T02:00:00Z")
        compose.onNodeWithContentDescription("快速记录").performClick()
        tap("记录症状")
        val close = compose.onNodeWithContentDescription("关闭状态快记")
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        val mild = compose.onNodeWithContentDescription("痛经，轻度痛经").performScrollTo()
        val before = close.fetchSemanticsNode().boundsInRoot
        val option = mild.fetchSemanticsNode().boundsInRoot
        captureHealthScreenshot("symptom-before")
        mild.performClick().assertIsSelected()
        compose.onNodeWithContentDescription("痛经舒缓知识")
            .assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        compose.onNodeWithText("轻度痛经已保存").assertIsDisplayed()
        captureHealthScreenshot("symptom-mild")
        val after = close.fetchSemanticsNode().boundsInRoot
        assertEquals(before, after)
        assertEquals(option, mild.fetchSemanticsNode().boundsInRoot)
        close.performTouchInput { doubleClick(before.center - after.topLeft) }
        close.assertDoesNotExist()
        compose.onNodeWithContentDescription("快速记录").assertIsDisplayed()
        assertEquals(PainLevel.MILD, periodStore.records.value.symptoms.single().pain)
    }

    @Test
    fun undoRestoresOnlyTheLatestFieldAndRefreshesSummaryAndHistory() {
        launchAt("2027-01-01T02:00:00Z")
        openTab(PillboxTab.PERIOD)
        tap("记症状")
        val undo = compose.onNodeWithText("撤销")
        tap("轻度")
        undo.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        undo.assertDoesNotExist()
        assertEquals(emptyList<SymptomDay>(), periodStore.records.value.symptoms)
        compose.onNodeWithContentDescription("痛经舒缓知识").assertDoesNotExist()
        tap("轻度")
        tap("烦躁")
        tap("重度")
        undo.performClick()
        assertValue("痛经", "轻度痛经")
        tap("轻度")
        compose.onNodeWithText("痛经已清除").assertIsDisplayed()
        undo.performClick()
        undo.assertDoesNotExist()
        assertEquals(
            SymptomDay(LocalDate.of(2027, 1, 1), pain = PainLevel.MILD, mood = MoodLevel.IRRITABLE),
            periodStore.records.value.symptoms.single(),
        )
        closeSheet()
        compose.onNodeWithContentDescription("痛经，已记为轻度").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("有快记 1 天").performScrollTo().assertIsDisplayed()
        tap("记症状")
        undo.assertDoesNotExist()
        assertValue("痛经", "轻度痛经")
        assertValue("情绪", "烦躁")
    }

    @Test
    fun fillsAndClearsOneSymptomWithoutTouchingTheOthers() {
        launchAt("2026-12-07T02:00:00Z")
        openTab(PillboxTab.PERIOD)

        // 四项初始都是未填写。
        compose.onNodeWithText("今日状态").performScrollTo().assertIsDisplayed()
        for (field in listOf("痛经", "情绪", "精力", "睡眠")) {
            compose.onNodeWithContentDescription("$field，未填写").performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("痛经，无痛经").assertDoesNotExist()
        compose.onAllNodesWithText("-", useUnmergedTree = true).assertCountEquals(4)
        captureHealthScreenshot("symptoms-empty")
        tap("记症状")
        assertValue("痛经", "未填写")
        assertValue("情绪", "未填写")

        // 主动选择「无痛经」。
        val choice = compose.onNodeWithContentDescription("痛经，无痛经").performScrollTo()
            .assertIsNotSelected()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        val initialTop = choice.fetchSemanticsNode().positionInRoot.y
        choice.performClick()
        // 首次填写使月度回顾增加历史记录，快记面板中的选项仍应留在原位置。
        choice.assertIsSelected().assertIsDisplayed()
        assertEquals(initialTop, choice.fetchSemanticsNode().positionInRoot.y, 1f)
        assertValue("痛经", "无痛经")
        // 其余三项不受影响。
        assertValue("情绪", "未填写")
        assertValue("精力", "未填写")
        assertValue("睡眠", "未填写")
        closeSheet()
        compose.onNodeWithContentDescription("痛经，已记为无痛经").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("睡眠，未填写").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("-", useUnmergedTree = true).assertCountEquals(3)
        captureHealthScreenshot("symptoms-partial")

        // 再补填情绪，其余项不受影响。
        tap("记症状")
        choice.assertIsSelected()
        tap("烦躁")
        assertValue("情绪", "烦躁")
        assertValue("痛经", "无痛经")

        // 再点「无痛经」回到未填写，情绪保留。
        choice.performScrollTo().performClick()
        choice.assertIsNotSelected()
        assertValue("痛经", "未填写")
        assertValue("情绪", "烦躁")
        closeSheet()
        compose.onNodeWithContentDescription("痛经，未填写").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("情绪，已记为烦躁").performScrollTo().assertIsDisplayed()

        val symptom = periodStore.records.value.symptoms.single()
        assertNull(symptom.pain)
        assertEquals(MoodLevel.IRRITABLE, symptom.mood)
    }

    @Test
    fun identicalLabelsInTwoRowsCanBeSelectedIndependentlyAndBackKeepsTheSavedChoice() {
        launchAt("2026-12-07T02:00:00Z")
        openTab(PillboxTab.PERIOD)
        tap("记症状")
        val energy = compose.onNodeWithContentDescription("精力，一般")
        val sleep = compose.onNodeWithContentDescription("睡眠，一般")
        energy.performScrollTo().performClick()
        sleep.assertIsNotSelected().performScrollTo().performClick()
        energy.assertIsSelected().performScrollTo().performClick()
        sleep.assertIsSelected()
        assertEquals(
            SymptomDay(LocalDate.parse("2026-12-07"), sleep = SleepLevel.NORMAL),
            periodStore.records.value.symptoms.single(),
        )
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription("关闭状态快记")).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithContentDescription("关闭状态快记").assertDoesNotExist()
        compose.onNodeWithContentDescription("睡眠，已记为一般").performScrollTo().assertIsDisplayed()
        tap("记症状")
        energy.assertIsNotSelected()
        sleep.assertIsSelected()
    }

    @Test
    fun switchingDateShowsThatDaysOwnRecord() {
        val december8 = SymptomDay(
            LocalDate.parse("2026-12-08"),
            pain = PainLevel.MILD,
            mood = MoodLevel.CALM,
            energy = EnergyLevel.LOW,
            sleep = SleepLevel.NORMAL,
        )
        periodStore.save(PeriodRecords(symptoms = listOf(december8)))
        launchAt("2026-12-08T02:00:00Z")
        openTab(PillboxTab.PERIOD)

        tapDay("2026 年 12 月 7 日，周一")
        compose.onNodeWithText("当天状态").performScrollTo().assertIsDisplayed()
        tap("记症状")
        tap("无痛经")
        assertValue("痛经", "无痛经")
        closeSheet()

        // 切到前一天：那一项应回到未填写，不串用 12-07 的记录。
        tapDay("2026 年 12 月 6 日，周日")
        tap("记症状")
        assertValue("痛经", "未填写")
        closeSheet()

        // 从回顾打开最新快记，再从历史切回前一天。
        compose.onNodeWithText("有快记 2 天").performScrollTo().assertIsDisplayed()
        tap("查看 12 月 8 日的快记")
        assertValue("痛经", "轻度痛经")
        assertValue("情绪", "平稳")
        assertValue("精力", "偏低")
        assertValue("睡眠", "一般")
        closeSheet()
        compose.onNodeWithContentDescription("2026 年 12 月 8 日，周二，今天").assertIsSelected()
        for (value in listOf("痛经，已记为轻度", "情绪，已记为平稳", "精力，已记为偏低", "睡眠，已记为一般")) {
            compose.onNodeWithContentDescription(value).performScrollTo().assertIsDisplayed()
        }
        tap("12 月 7 日")
        assertValue("痛经", "无痛经")
        assertValue("情绪", "未填写")
        assertValue("精力", "未填写")
        assertValue("睡眠", "未填写")
        closeSheet()
        compose.onNodeWithText("12 月 7 日 · 当前").assertIsSelected()
    }

    @Test
    fun backfillsAPastDateAndKeepsItInHistory() {
        launchAt("2026-12-07T02:00:00Z")
        openTab(PillboxTab.PERIOD)

        // 补记 11-30：先切到上个月。
        compose.onNodeWithContentDescription("上个月").performScrollTo().performClick()
        tapDay("2026 年 11 月 30 日，周一")
        tap("记症状")
        tap("中度")

        // 记录写入库中，且能在历史里回看。
        val backfilled = periodStore.records.value.symptoms.single()
        assertEquals(LocalDate.parse("2026-11-30"), backfilled.date)
        assertEquals(PainLevel.MODERATE, backfilled.pain)
        closeSheet()
        compose.onNodeWithText("快记历史").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("下个月").performScrollTo().performClick()
        compose.onNodeWithText("有快记 0 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("快记历史").assertDoesNotExist()
        compose.onNodeWithContentDescription("上个月").performScrollTo().performClick()
        compose.onNodeWithText("有快记 1 天").performScrollTo().assertIsDisplayed()
        tap("查看 11 月 30 日的快记")
        assertValue("痛经", "中度痛经")
        closeSheet()
        compose.onNodeWithText("11 月 30 日 · 当前").assertIsSelected()
    }

    @Test
    fun contextualPainKnowledgeIsOptionalAndBackPreservesAllRecords() {
        val date = LocalDate.parse("2026-12-07")
        periodStore.save(PeriodRecords(symptoms = listOf(SymptomDay(date, mood = MoodLevel.CALM))))
        launchAt("2026-12-07T02:00:00Z")
        openTab(PillboxTab.PERIOD)
        tap("记症状")
        val entry = compose.onNodeWithContentDescription("痛经舒缓知识")
        entry.assertDoesNotExist()
        tap("无痛经")
        entry.assertDoesNotExist()
        for (level in listOf("轻度", "中度", "重度")) {
            tap(level)
            entry.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            val before = periodStore.records.value
            entry.performClick()
            compose.onNodeWithText("健康建议，仅供参考").assertIsDisplayed()
            compose.onNodeWithText("暂无可展示的建议").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("试试温暖热敷").assertDoesNotExist()
            compose.pressSystemBack()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("健康建议，仅供参考")).fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithText("健康建议，仅供参考").assertDoesNotExist()
            compose.onNodeWithContentDescription("关闭状态快记").assertIsDisplayed()
            assertEquals(before, periodStore.records.value)
            assertValue("情绪", "平稳")
        }
        tap("重度")
        entry.assertDoesNotExist()
        assertEquals(SymptomDay(date, mood = MoodLevel.CALM), periodStore.records.value.symptoms.single())
        closeSheet()
        compose.onNodeWithText("经期健康").performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("period-knowledge")
    }

    @Test
    fun referencePainPanelAndEmptyStateUseSameSyntheticDate() {
        val date = LocalDate.parse("2026-12-30")
        periodStore.save(PeriodRecords(symptoms = listOf(
            SymptomDay(date, pain = PainLevel.MILD, mood = MoodLevel.CALM, energy = EnergyLevel.MEDIUM),
        )))
        launchAt("2026-12-30T02:00:00Z")
        openTab(PillboxTab.PERIOD)
        tap("记症状")
        compose.onNodeWithContentDescription("痛经舒缓知识").assertIsDisplayed()
        compose.waitForIdle()
        captureHealthScreenshot("pain-a2")
        compose.onNodeWithContentDescription("痛经舒缓知识").performClick()
        compose.onNodeWithText("暂无可展示的建议").performScrollTo().assertIsDisplayed()
        compose.waitForIdle()
        captureHealthScreenshot("pain-empty")
        compose.pressSystemBack()
        tap("无痛经")
        compose.onNodeWithContentDescription("痛经舒缓知识").assertDoesNotExist()
        compose.waitForIdle()
        captureHealthScreenshot("pain-none")
        assertEquals(PainLevel.NONE, periodStore.records.value.symptoms.single().pain)
    }

    @Test
    fun h1ReviewedPainAndPeriodKnowledgePreserveRecords() {
        val date = LocalDate.parse("2026-12-31")
        periodStore.save(PeriodRecords(symptoms = listOf(SymptomDay(date, pain = PainLevel.MILD))))
        launchAt("2026-12-31T02:00:00Z")
        openTab(PillboxTab.PERIOD)
        tap("记症状")
        val before = periodStore.records.value
        compose.onNodeWithContentDescription("痛经舒缓知识").performClick()
        compose.onNodeWithText("健康建议，仅供参考").assertIsDisplayed()
        compose.onNodeWithText("何时需要就医").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("如果盆腔或腹部突然剧痛", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("何时需要就医").performScrollTo()
        captureHealthScreenshot("h1-pain-overview")
        compose.onNodeWithText("查看注意事项与来源").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("及时寻求帮助").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("证据来源与审校").performScrollTo().performClick()
        compose.onNodeWithText("P09 ·", substring = true).performScrollTo().assertIsDisplayed()
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("试试温暖热敷")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("试试温暖热敷").performScrollTo().performClick()
        compose.onNodeWithText("可以做什么").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("试试温暖热敷").performScrollTo()
        captureHealthScreenshot("h1-article")
        compose.onNodeWithContentDescription("清醒舒适坐靠，包有毛巾的热水袋轻放在肚脐下方的小腹，不直接接触皮肤")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("图示：清醒时舒适坐靠", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("注意与适用限制").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("温暖即可，不用沸水", substring = true).performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h1-article-safety")
        compose.onNodeWithText("证据来源与审校").performScrollTo().performClick()
        compose.onNodeWithText("P01 ·", substring = true).performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h1-article-sources")
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("返回健康知识")).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("返回原页面").assertIsDisplayed()
        compose.onNodeWithText("记下今天的感受").performScrollTo().performClick()
        compose.onNodeWithText("快记示例（非本人记录）").performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h1-record-example")
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("返回健康知识")).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("返回原页面").assertIsDisplayed()
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("健康建议，仅供参考")).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("健康建议，仅供参考").assertDoesNotExist()
        compose.onNodeWithContentDescription("关闭状态快记").assertIsDisplayed()
        assertEquals(before, periodStore.records.value)
        closeSheet()
        compose.onNodeWithText("经期健康").performScrollTo().performClick()
        compose.onNodeWithText("健康建议，仅供参考").assertIsDisplayed()
        captureHealthScreenshot("h1-period-overview")
        for (title in listOf("给活动安排一个小目标", "照顾自己的作息", "回顾实际出血记录")) {
            compose.onNodeWithText(title).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("了解预防性检查").assertDoesNotExist()
        compose.onNodeWithText("回顾实际出血记录").performScrollTo().performClick()
        compose.onNodeWithText("记录示例（虚构日期）").performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h1-bleed-example")
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("返回健康知识")).fetchSemanticsNodes().isEmpty()
        }
        compose.pressSystemBack()
        assertEquals(before, periodStore.records.value)
    }

    private fun closeSheet() {
        compose.onNodeWithContentDescription("关闭状态快记")
            .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
    }

    /** 断言某一项当前显示的取值。 */
    private fun assertValue(field: String, value: String) {
        compose.onNodeWithContentDescription("${field}当前取值：$value")
            .performScrollTo()
            .assertIsDisplayed()
    }

    private fun launchAt(instant: String, narrow: Boolean = false, store: PeriodStore = periodStore) {
        val clock = FixedClock(Instant.parse(instant), ZoneId.of("Asia/Shanghai"))
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (narrow) Density(density.density, 2f) else density) {
                Box(if (narrow) Modifier.width(320.dp) else Modifier) {
                    PillboxTheme {
                        PillboxApp(
                            storage = app.storage,
                            pillbox = PillboxService(clock, pillboxStore),
                            period = PeriodService(clock, store),
                            focus = FocusService(clock, InMemoryFocusStore()),
                            medicationClock = clock,
                        )
                    }
                }
            }
        }
    }

    private fun openTab(tab: PillboxTab) {
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun tapDay(description: String) {
        // 先回到月历，再在窄屏的横向网格内找到目标日期。
        compose.onNodeWithContentDescription("上个月").performScrollTo()
        compose.onNodeWithContentDescription(description).performScrollTo().performClick()
    }
}

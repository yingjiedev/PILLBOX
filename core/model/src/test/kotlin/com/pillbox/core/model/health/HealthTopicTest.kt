package com.pillbox.core.model.health

import com.pillbox.core.model.period.PainLevel
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthTopicTest {
    private val now = LocalDate.of(2026, 12, 31)
    private val bundled = BundledHealthContent.catalog

    @Test fun painVisibilityUsesRecordedValueAndSelectedDateOnly() {
        val yesterday = now.minusDays(1)
        assertFalse(showPainEducation(null, now, now))
        assertFalse(showPainEducation(PainLevel.NONE, now, now))
        for (pain in listOf(PainLevel.MILD, PainLevel.MODERATE, PainLevel.SEVERE)) {
            assertTrue(showPainEducation(pain, now, now))
            assertTrue(showPainEducation(pain, yesterday, now))
            assertFalse(showPainEducation(pain, now.plusDays(1), now))
        }
    }

    @Test fun topicsAreExplicitCompleteAndDisjointForBundledCatalog() {
        val ids = HealthTopic.entries.flatMap { it.cardIds }
        assertEquals(ids.size, ids.distinct().size)
        assertEquals(bundled.cards.map { it.id }.toSet(), ids.toSet())
        assertEquals(listOf("PAIN_HELP", "PAIN_WARM", "PAIN_GENTLE_MOVE", "PAIN_RECORD"),
            HealthTopic.PAIN.browse(bundled, now).cards.map { it.id })
        assertEquals(setOf("BLEED_REVIEW", "HABIT_ACTIVITY", "HABIT_SLEEP"),
            HealthTopic.PERIOD.browse(bundled, now).cards.map { it.id }.toSet())
        val medication = HealthTopic.MEDICATION.browse(bundled, now)
        assertEquals(setOf("PILL_VERIFY", "PILL_CONCERN", "PILL_YAZ_LABEL"), medication.cards.map { it.id }.toSet())
        assertEquals(medication.cards.flatMap { it.sourceIds }.toSet(), medication.sources.map { it.id }.toSet())
        val relax = HealthTopic.RELAX.browse(bundled, now)
        assertEquals(setOf("MOOD_NOTE", "MOOD_BREATHE", "MOOD_GROUND", "MOOD_REST", "MOOD_HELP"),
            relax.cards.map { it.id }.toSet())
        assertEquals(relax.cards.flatMap { it.sourceIds }.toSet(), relax.sources.map { it.id }.toSet())
        assertTrue(HealthTopic.RELAX.browse(bundled, now.minusDays(1)).cards.isEmpty())
        assertTrue(HealthTopic.RELAX.browse(bundled, now.plusYears(1)).cards.isEmpty())
        assertTrue(HealthTopic.MEDICATION.browse(bundled, now.plusYears(1)).cards.isEmpty())
        assertTrue(HealthTopic.MEDICATION.browse(bundled, now.minusDays(1)).cards.isEmpty())
    }

    @Test fun reviewedCardAndEvidenceDisappearFromTopicOnExpiryOrWithdrawal() {
        val synthetic = bundled.cards.first { it.id == "PAIN_WARM" }.copy(
            title = "合成测试标题",
            actionText = "合成测试正文",
            precautions = "合成测试限制",
            status = HealthCardStatus.READY_GENERAL,
            review = HealthContentReview(now, now, now.plusDays(1)),
        )
        val candidate = bundled.copy(cards = listOf(synthetic))
        val read = HealthTopic.PAIN.browse(candidate, now)
        assertEquals(listOf(synthetic.id), read.cards.map { it.id })
        assertEquals(synthetic.sourceIds.toSet(), read.sources.map { it.id }.toSet())
        assertTrue(HealthTopic.PERIOD.browse(candidate, now).cards.isEmpty())
        assertTrue(HealthTopic.PAIN.browse(candidate, now.plusDays(1)).cards.isEmpty())
        assertTrue(HealthTopic.PAIN.browse(candidate, now.plusDays(1)).sources.isEmpty())
        assertTrue(HealthTopic.PAIN.browse(candidate.copy(cards = listOf(
            synthetic.copy(status = HealthCardStatus.WITHDRAWN))), now).cards.isEmpty())
    }

    @Test fun yazLabelLiteracyIsConditionalAndNotProductTreatment() {
        val visible = HealthTopic.MEDICATION.browse(bundled, now)
        val card = visible.cards.single { it.id == "PILL_YAZ_LABEL" }
        assertEquals(setOf(HealthApplicability.GENERAL), card.applicability)
        assertTrue(card.actionText.startsWith("如果你使用的是拜耳原研优思悦"))
        assertTrue(card.precautions.contains("尚未核验"))
        assertTrue(card.precautions.contains("不能识别实际药品"))
        assertEquals(setOf("M13", "M14"), card.sourceIds.toSet())
        assertTrue(visible.sources.single { it.id == "M14" }.urls.contains("https://www.bayer.com.cn/zh-cn/contact-us"))
        assertFalse(visible.cards.any { it.id == "PILL_PLAN" || it.id == "PILL_KNOWLEDGE" })
    }

    @Test fun relaxationEvidenceAndFixedSafetyRemainConservative() {
        val read = HealthTopic.RELAX.browse(bundled, now)
        val breathe = read.cards.single { it.id == "MOOD_BREATHE" }
        assertTrue(breathe.precautions.contains("立即停止"))
        assertTrue(breathe.precautions.contains("不要求闭眼、屏息"))
        assertTrue(read.cards.single { it.id == "MOOD_HELP" }.actionText.contains("立即联系当地急救"))
        assertEquals(setOf("E06", "E08", "E10"), breathe.sourceIds.toSet())
        assertTrue(HealthEducationNotice.RELAX.contains("随时停止"))
        assertTrue(HealthEducationNotice.RELAX_HELP.contains("立即联系当地急救服务"))
        assertTrue(HealthTopic.RELAX.browse(null, now).cards.isEmpty())
        assertTrue(HealthTopic.RELAX.browse(null, now).sources.isEmpty())
    }

    @Test fun topicNeverTreatsLocaleOrExistingMedicationBoardAsConfirmation() {
        val synthetic = bundled.cards.first { it.id == "PILL_PLAN" }.copy(
            status = HealthCardStatus.READY_GENERAL,
            review = HealthContentReview(now, now, now.plusDays(1)),
        )
        val result = HealthTopic.MEDICATION.browse(bundled.copy(cards = listOf(synthetic)), now)
        assertTrue(result.cards.isEmpty())
        assertTrue(result.sources.isEmpty())
        assertTrue(result.medicationNotice.contains("遵医嘱"))
    }
}

package com.pillbox.core.model.health

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthContentGateTest {
    private val checked = LocalDate.of(2026, 12, 30)
    private val today = checked.plusDays(1)
    private val bundled = BundledHealthContent.catalog

    @Test fun h3CatalogIsTraceableAndOnlyReviewedGeneralCardsAreVisible() {
        assertEquals(18, bundled.cards.size)
        assertEquals(46, bundled.sources.size)
        val expected = setOf("PAIN_HELP", "PAIN_WARM", "PAIN_GENTLE_MOVE", "PAIN_RECORD",
            "HABIT_ACTIVITY", "HABIT_SLEEP", "BLEED_REVIEW", "PILL_VERIFY", "PILL_CONCERN", "PILL_YAZ_LABEL",
            "MOOD_NOTE", "MOOD_BREATHE", "MOOD_GROUND", "MOOD_REST", "MOOD_HELP")
        assertEquals(expected, bundled.cards.filter { it.status == HealthCardStatus.READY_GENERAL }.map { it.id }.toSet())
        assertEquals(3, bundled.cards.count { it.status == HealthCardStatus.DRAFT })
        assertTrue(bundled.cards.filter { it.id in expected }.all {
            it.applicability == setOf(HealthApplicability.GENERAL) &&
                it.review.editorApprovedAt == today && it.review.reviewDue == today.plusYears(1)
        })
        assertTrue(HealthContentGate.validate(bundled, today).isEmpty())
        val result = HealthContentGate.browse(bundled, today)
        assertEquals(expected, result.cards.map { it.id }.toSet())
        assertEquals(result.cards.flatMap { it.sourceIds }.toSet(), result.sources.map { it.id }.toSet())
        assertTrue(result.errors.isEmpty())
        assertTrue(HealthContentGate.browse(bundled, today.minusDays(1)).cards.isEmpty())
        assertTrue(HealthContentGate.browse(bundled, today.plusYears(1)).cards.isEmpty())
        assertTrue(result.notice.contains("遵医嘱"))
        val confirmed = HealthContentGate.browse(bundled, today, HealthContentContext(true, true, "CN"))
        assertEquals(expected, confirmed.cards.map { it.id }.toSet())
        assertEquals(setOf("PILL_PLAN", "PILL_KNOWLEDGE"),
            bundled.cards.filter { it.category == HealthCategory.MEDICATION && it.status == HealthCardStatus.DRAFT }.map { it.id }.toSet())
    }

    private val synthetic = HealthCard(
        id = "TEST_CARD", category = HealthCategory.HABITS, title = "测试",
        actionText = "测试内容", precautions = "测试限制", sourceIds = listOf("H11"),
        status = HealthCardStatus.READY_GENERAL,
        review = HealthContentReview(checked, checked, checked.plusMonths(1)),
    )
    private fun withCards(vararg cards: HealthCard) = bundled.copy(cards = cards.toList())

    @Test fun editorialApprovalAndExpiryAreRequired() {
        assertEquals(listOf(synthetic), HealthContentGate.browse(withCards(synthetic), today).cards)
        val expired = HealthContentGate.browse(withCards(synthetic), checked.plusMonths(1))
        assertTrue(expired.cards.isEmpty())
        val noApproval = synthetic.copy(review = HealthContentReview(checked))
        assertTrue(HealthCatalogError.INVALID_REVIEW in HealthContentGate.browse(withCards(noApproval), today).errors)
        val withdrawn = synthetic.copy(status = HealthCardStatus.WITHDRAWN)
        assertTrue(HealthContentGate.browse(withCards(withdrawn), today).cards.isEmpty())
    }

    @Test fun missingCatalogAndUnsupportedSchemaKeepFixedHelp() {
        val missing = HealthContentGate.browse(null, today)
        val unknown = HealthContentGate.browse(withCards(synthetic).copy(schemaVersion = 99), today)
        for (result in listOf(missing, unknown)) {
            assertTrue(result.cards.isEmpty())
            assertTrue(result.errors.isNotEmpty())
            assertEquals(HealthEducationNotice.HELP, result.help)
            assertEquals(HealthEducationNotice.TEXT, result.notice)
        }
    }

    @Test fun brokenSourcesAndDuplicateCardFailClosed() {
        val unknownSource = synthetic.copy(sourceIds = listOf("P99"))
        assertTrue(HealthCatalogError.MISSING_SOURCE in HealthContentGate.browse(withCards(unknownSource), today).errors)
        assertTrue(HealthCatalogError.DUPLICATE_CARD in HealthContentGate.browse(withCards(synthetic, synthetic), today).errors)
        val bad = withCards(synthetic).copy(sources = bundled.sources.map {
            if (it.id == "H11") it.copy(urls = listOf("http://example.invalid")) else it
        })
        assertTrue(HealthCatalogError.INVALID_SOURCE in HealthContentGate.browse(bad, today).errors)
    }

    @Test fun explicitContextIsConservativeNoLocaleInference() {
        val limited = synthetic.copy(applicability = setOf(
            HealthApplicability.CONFIRMED_ADULT, HealthApplicability.CONFIRMED_REGION,
            HealthApplicability.CONFIRMED_PRODUCT,
        ), allowedRegions = setOf("CN"))
        val catalog = withCards(limited)
        assertTrue(HealthContentGate.browse(catalog, today).cards.isEmpty())
        assertTrue(HealthContentGate.browse(catalog, today, HealthContentContext(true, true, "US")).cards.isEmpty())
        assertTrue(HealthContentGate.browse(catalog, today, HealthContentContext(true, true)).cards.isEmpty())
        val result = HealthContentGate.browse(catalog, today, HealthContentContext(true, true, "CN"))
        assertEquals(listOf(limited), result.cards)
        assertEquals(listOf("H11"), result.sources.map { it.id })
    }

    @Test fun futureDatesAndBadVersionAreRejected() {
        val future = synthetic.copy(review = HealthContentReview(today.plusDays(1), today.plusDays(1), today.plusMonths(1)))
        assertTrue(HealthCatalogError.INVALID_REVIEW in HealthContentGate.validate(withCards(future), today))
        assertTrue(HealthCatalogError.INVALID_VERSION in HealthContentGate.validate(bundled.copy(catalogVersion = ""), today))
        assertFalse(HealthContentGate.validate(bundled.copy(locale = "en-US"), today).isEmpty())
    }
}

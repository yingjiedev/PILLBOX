package com.pillbox.core.model.health

import java.net.URI
import java.time.LocalDate

/** Educational content only; this layer never interprets symptoms or medication records. */
enum class HealthCardStatus { DRAFT, READY_GENERAL, WITHDRAWN }
enum class HealthCategory { PERIOD, MEDICATION, MOOD, HABITS }
enum class HealthApplicability { GENERAL, CONFIRMED_PRODUCT, CONFIRMED_ADULT, CONFIRMED_REGION }

data class HealthEvidence(
    val id: String,
    val citation: String,
    val urls: List<String>,
    val limitation: String,
)

data class HealthContentReview(
    val sourceCheckedAt: LocalDate,
    val editorApprovedAt: LocalDate? = null,
    val reviewDue: LocalDate? = null,
)

/** Only bundled, maintainer-edited copy belongs here, never patient input or remote AI output. */
data class HealthCard(
    val id: String,
    val category: HealthCategory,
    val title: String,
    val actionText: String,
    val precautions: String,
    val sourceIds: List<String>,
    val applicability: Set<HealthApplicability> = setOf(HealthApplicability.GENERAL),
    val allowedRegions: Set<String> = emptySet(),
    val status: HealthCardStatus = HealthCardStatus.DRAFT,
    val review: HealthContentReview,
)

data class HealthContentCatalog(
    val schemaVersion: Int,
    val catalogVersion: String,
    val locale: String,
    val sources: List<HealthEvidence>,
    val cards: List<HealthCard>,
)

object HealthEducationNotice {
    const val TITLE = "健康建议，仅供参考"
    const val TEXT = "专业医疗及用药问题请遵医嘱。本应用不提供诊断或治疗，必要时咨询医生或药师。"
    const val MEDICATION = "用药请遵医嘱及随药说明书，不要依据本应用自行调整药量。"
    const val RELAX = "练习完全自愿，可以随时停止。不替代专业心理或医疗帮助。"
    const val RELAX_HELP = "若担心自己即将伤害自己或无法保证自身安全，请立即联系当地急救服务或就近急诊。情绪困扰持续或影响生活时，请寻求专业帮助。"
    const val HELP_TITLE = "需要帮助？"
    const val HELP = "如有医疗或用药疑问，请咨询医生或药师。如遇紧急情况，请立即联系当地急救服务或就近急诊。"
}

/** Explicit confirmations only. Locale is not a substitute for region. */
data class HealthContentContext(
    val confirmedProduct: Boolean = false,
    val confirmedAdult: Boolean = false,
    val confirmedRegion: String? = null,
)

enum class HealthCatalogError {
    MISSING_CATALOG, UNSUPPORTED_SCHEMA, INVALID_VERSION, INVALID_LOCALE,
    DUPLICATE_SOURCE, INVALID_SOURCE, DUPLICATE_CARD, INVALID_CARD,
    MISSING_SOURCE, INVALID_REVIEW,
}

data class HealthCatalogResult(
    val cards: List<HealthCard>,
    val sources: List<HealthEvidence>,
    val errors: Set<HealthCatalogError>,
) {
    // Fixed education/help copy is independent of all catalog availability and state.
    val noticeTitle: String get() = HealthEducationNotice.TITLE
    val notice: String get() = HealthEducationNotice.TEXT
    val medicationNotice: String get() = HealthEducationNotice.MEDICATION
    val helpTitle: String get() = HealthEducationNotice.HELP_TITLE
    val help: String get() = HealthEducationNotice.HELP
}

object HealthContentGate {
    const val SCHEMA_VERSION = 1
    private val versionPattern = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")
    private val sourcePattern = Regex("[PMEH][0-9]{2}")
    private val cardPattern = Regex("[A-Z][A-Z0-9_]+")

    fun validate(catalog: HealthContentCatalog, today: LocalDate): Set<HealthCatalogError> = buildSet {
        if (catalog.schemaVersion != SCHEMA_VERSION) add(HealthCatalogError.UNSUPPORTED_SCHEMA)
        if (!versionPattern.matches(catalog.catalogVersion)) add(HealthCatalogError.INVALID_VERSION)
        if (catalog.locale != "zh-CN") add(HealthCatalogError.INVALID_LOCALE)
        if (catalog.sources.map { it.id }.toSet().size != catalog.sources.size) add(HealthCatalogError.DUPLICATE_SOURCE)
        if (catalog.cards.map { it.id }.toSet().size != catalog.cards.size) add(HealthCatalogError.DUPLICATE_CARD)
        for (source in catalog.sources) {
            if (!sourcePattern.matches(source.id) || source.citation.isBlank() ||
                source.limitation.isBlank() || source.urls.isEmpty() ||
                source.urls.any { !validHttps(it) }) add(HealthCatalogError.INVALID_SOURCE)
        }
        val knownSources = catalog.sources.map { it.id }.toSet()
        for (card in catalog.cards) {
            if (!cardPattern.matches(card.id) || card.title.isBlank() || card.actionText.isBlank() ||
                card.precautions.isBlank() || card.applicability.isEmpty() ||
                (HealthApplicability.CONFIRMED_REGION in card.applicability) != card.allowedRegions.isNotEmpty() ||
                card.sourceIds.isEmpty() || card.sourceIds.distinct().size != card.sourceIds.size) {
                add(HealthCatalogError.INVALID_CARD)
            }
            if (!knownSources.containsAll(card.sourceIds)) add(HealthCatalogError.MISSING_SOURCE)
            val review = card.review
            val approved = review.editorApprovedAt
            val due = review.reviewDue
            if (review.sourceCheckedAt > today || approved != null && (approved > today || approved < review.sourceCheckedAt) ||
                due != null && (approved == null || due <= approved) ||
                card.status == HealthCardStatus.READY_GENERAL && (approved == null || due == null)) {
                add(HealthCatalogError.INVALID_REVIEW)
            }
        }
    }

    /** Manual browsing of reviewed general education only; no automatic recommendation or triage. */
    fun browse(
        catalog: HealthContentCatalog?,
        today: LocalDate,
        context: HealthContentContext = HealthContentContext(),
    ): HealthCatalogResult {
        if (catalog == null) return HealthCatalogResult(emptyList(), emptyList(), setOf(HealthCatalogError.MISSING_CATALOG))
        val errors = validate(catalog, today)
        if (errors.isNotEmpty()) return HealthCatalogResult(emptyList(), emptyList(), errors)
        val visible = catalog.cards.filter {
            it.status == HealthCardStatus.READY_GENERAL &&
                it.review.reviewDue?.let { due -> today < due } == true &&
                it.applicability.all { requirement ->
                    when (requirement) {
                        HealthApplicability.GENERAL -> true
                        HealthApplicability.CONFIRMED_PRODUCT -> context.confirmedProduct
                        HealthApplicability.CONFIRMED_ADULT -> context.confirmedAdult
                        HealthApplicability.CONFIRMED_REGION -> context.confirmedRegion?.let { region -> region in it.allowedRegions } == true
                    }
                }
        }
        val used = visible.flatMap { it.sourceIds }.toSet()
        return HealthCatalogResult(visible, catalog.sources.filter { it.id in used }, emptySet())
    }

    private fun validHttps(value: String): Boolean = try {
        val uri = URI(value)
        uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null
    } catch (_: Exception) {
        false
    }
}

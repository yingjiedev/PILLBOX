package com.pillbox.core.model.health

import com.pillbox.core.model.period.PainLevel
import java.time.LocalDate

/** Contextual entry, not an assessment or personalized recommendation. New cards must be explicitly mapped. */
enum class HealthTopic(val cardIds: Set<String>) {
    PAIN(setOf("PAIN_WARM", "PAIN_GENTLE_MOVE", "PAIN_RECORD", "PAIN_HELP")),
    PERIOD(setOf("BLEED_REVIEW", "HABIT_ACTIVITY", "HABIT_SLEEP", "PREVENTIVE_INFO")),
    MEDICATION(setOf("PILL_PLAN", "PILL_VERIFY", "PILL_CONCERN", "PILL_YAZ_LABEL", "PILL_KNOWLEDGE")),
    RELAX(setOf("MOOD_NOTE", "MOOD_BREATHE", "MOOD_GROUND", "MOOD_REST", "MOOD_HELP")),
}

/** NONE and missing are distinct record states; neither opens a contextual pain entry. */
fun showPainEducation(pain: PainLevel?, date: LocalDate, today: LocalDate): Boolean =
    date <= today && pain != null && pain != PainLevel.NONE

/** Read-only projection: no personal records or treatment context are provided to the content gate. */
fun HealthTopic.browse(catalog: HealthContentCatalog?, today: LocalDate): HealthCatalogResult {
    val gate = HealthContentGate.browse(catalog, today)
    val visible = gate.cards.filter { it.id in cardIds }
    val sourceIds = visible.flatMap { it.sourceIds }.toSet()
    return gate.copy(cards = visible, sources = gate.sources.filter { it.id in sourceIds })
}

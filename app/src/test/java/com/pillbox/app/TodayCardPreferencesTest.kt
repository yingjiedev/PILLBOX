package com.pillbox.app

import com.pillbox.feature.today.TodayCard
import org.junit.Assert.assertEquals
import org.junit.Test

class TodayCardPreferencesTest {
    @Test
    fun onlyExplicitEmptyValueHidesEverything() {
        assertEquals(TodayCard.entries, decodeCards(null))
        assertEquals(emptyList<TodayCard>(), decodeCards(""))
        assertEquals(listOf(TodayCard.FOCUS, TodayCard.MEDBOX), decodeCards("FOCUS,MEDBOX"))
    }

    @Test
    fun invalidOrDuplicateCardsRestoreTheOriginalLayout() {
        listOf("PERIOD,PERIOD", "DELETED", ",FOCUS", "FOCUS,").forEach {
            assertEquals(TodayCard.entries, decodeCards(it))
        }
    }
}

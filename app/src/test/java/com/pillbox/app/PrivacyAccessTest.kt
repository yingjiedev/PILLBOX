package com.pillbox.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyAccessTest {
    private val defaults = AppPrivacyOptions()
    private val locked = AppPrivacyOptions(locked = true, hideToday = true)
    private val initial = PrivacyAccess(options = locked)
    private val unlocked = initial.start(CredentialReason.OPEN).result(true)

    @Test
    fun coldStartAndUnreadablePreferencesCannotMountOrDeliverAnEntry() {
        val loading = PrivacyAccess(saving = true)
        assertFalse(loading.canEnter)
        assertTrue(loading.protectRecents)
        val failed = loading.saved(null, failed = true)
        assertFalse(failed.canEnter)
        assertTrue(failed.protectRecents)
        assertNotNull(failed.error)
        assertFalse(failed.result(true).canEnter)
        assertTrue(failed.saved(defaults, failed = false).canEnter)
        assertFalse(failed.saved(locked, failed = false).canEnter)
    }

    @Test
    fun coldOrBackgroundEntryWaitsForOneSystemResultAndNeverRestoresAGrant() {
        assertFalse(initial.canEnter)
        assertTrue(initial.protectRecents)
        assertEquals(initial, initial.start(CredentialReason.DISABLE))
        assertEquals(initial, initial.result(true))
        val pending = initial.start(CredentialReason.OPEN)
        assertFalse(pending.canEnter)
        assertTrue(pending.busy)
        assertEquals(pending, pending.start(CredentialReason.OPEN))
        assertEquals(pending, pending.start(CredentialReason.DISABLE))
        assertEquals(pending, pending.stopped(changingConfiguration = false))
        assertFalse(pending.result(false).canEnter)
        assertTrue(unlocked.canEnter)
        assertTrue(unlocked.protectRecents)
        assertTrue(unlocked.stopped(changingConfiguration = true).canEnter)
        assertFalse(unlocked.stopped(changingConfiguration = false).canEnter)
        assertFalse(PrivacyAccess(options = unlocked.options).result(true).canEnter)
    }

    @Test
    fun confirmingEnableProtectsImmediatelyAndLateDiskResultCannotUnlockAfterLeaving() {
        val current = PrivacyAccess(options = defaults)
        assertFalse(current.protectRecents)
        val enable = current.start(CredentialReason.ENABLE)
        assertFalse(enable.canEnter)
        assertTrue(enable.protectRecents)
        assertEquals(enable, enable.stopped(changingConfiguration = true))
        assertEquals(enable, enable.stopped(changingConfiguration = false))
        val cancelled = enable.result(false)
        assertTrue(cancelled.canEnter)
        assertFalse(cancelled.protectRecents)
        assertEquals(defaults, cancelled.options)
        assertNotNull(cancelled.error)
        val saving = enable.result(true)
        assertTrue(saving.saving)
        assertTrue(saving.requiresUnlock)
        assertTrue(saving.canEnter)
        val background = saving.stopped(changingConfiguration = false)
        assertFalse(background.canEnter)
        val committed = background.saved(locked, failed = false)
        assertFalse(committed.canEnter)
        assertTrue(committed.protectRecents)
        assertTrue(saving.saved(locked, failed = false).canEnter)
        assertFalse(saving.saved(null, failed = true).canEnter)
    }

    @Test
    fun cancelledDisableLeavesProtectionIntactAndCannotUseAStaleSuccess() {
        val disable = unlocked.start(CredentialReason.DISABLE).stopped(changingConfiguration = false)
        assertEquals(CredentialReason.DISABLE, disable.request)
        val failed = disable.result(false)
        assertFalse(failed.canEnter)
        assertEquals(locked, failed.options)
        assertTrue(failed.protectRecents)
        assertEquals(failed, failed.result(true))
        assertNull(failed.request)
        val confirmed = disable.result(true)
        assertTrue(confirmed.saving)
        val writeFailure = confirmed.saved(locked, failed = true)
        assertEquals(locked, writeFailure.options)
        assertNotNull(writeFailure.error)
        assertTrue(writeFailure.protectRecents)
        val saved = confirmed.saved(locked.copy(locked = false), failed = false)
        assertTrue(saved.canEnter)
        assertTrue(requireNotNull(saved.options).hideToday)
        assertFalse(saved.protectRecents)
    }

    @Test
    fun anotherTaskSharesThePreferenceButNeverReceivesAnUnlockGrant() {
        val other = PrivacyAccess(options = defaults).externalChange(locked)
        assertTrue(other.protectRecents)
        assertFalse(other.canEnter)
        assertTrue(unlocked.externalChange(locked.copy(hideToday = false)).canEnter)
        assertFalse(other.externalChange(locked.copy(hideToday = false)).canEnter)
    }

    @Test
    fun switchingLockNeverOverwritesIndependentRecentsOrTodayChoice() {
        for (recents in listOf(false, true)) for (today in listOf(false, true)) {
            val preferences = AppPrivacyOptions(hideRecents = recents, hideToday = today)
            val state = PrivacyAccess(options = preferences)
            assertTrue(state.canEnter)
            assertEquals(recents, state.protectRecents)
            val enabled = state.start(CredentialReason.ENABLE).result(true)
                .saved(preferences.copy(locked = true), failed = false)
            assertTrue(enabled.protectRecents)
            assertEquals(recents, requireNotNull(enabled.options).hideRecents)
            assertEquals(today, requireNotNull(enabled.options).hideToday)
            val disabled = enabled.start(CredentialReason.DISABLE).result(true)
                .saved(preferences, failed = false)
            assertEquals(state, disabled)
        }
    }
}

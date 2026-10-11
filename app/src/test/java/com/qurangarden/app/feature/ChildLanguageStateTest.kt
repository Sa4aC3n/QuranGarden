package com.qurangarden.app.feature

import com.qurangarden.app.data.ChildConfiguration
import com.qurangarden.app.data.ChildRecord
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ChildSettings
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

/** Role/owner presentation boundaries, without claiming a physical PIN or Compose test. */
class ChildLanguageStateTest {
    private val alice = ChildRecord("12345678-abcd-4abc-8def-123456789abc", "أمل", AgeBand.AGES_7_TO_9, 0)
    private val bob = ChildRecord("22345678-abcd-4abc-8def-123456789abc", "نور", AgeBand.AGES_4_TO_6, 0)
    private fun configuration(child: ChildRecord, language: AppLanguage?) = ChildConfiguration(child,
        ChildSettings(ChildId.parse(child.id), language, "leaf", Instant.EPOCH), null)
    private fun childState() = AppState(loading = false, pinReady = true, language = "ar",
        profiles = listOf(alice, bob), selectedChildId = alice.id,
        childConfiguration = configuration(alice, AppLanguage.ENGLISH))

    @Test fun childOverrideReturnsAfterEachParentSurfaceCloses() {
        val child = childState()
        assertEquals("en", child.displayLanguage)
        for (parent in listOf(child.copy(parentOpen = true), child.copy(gateAction = GateAction.OPEN_PARENT),
            child.copy(gateAction = GateAction.VERIFY_SESSION), child.copy(settingsOpen = true))) {
            assertEquals("ar", parent.displayLanguage)
            val back = parent.copy(parentOpen = false, gateAction = null, settingsOpen = false)
            assertEquals("en", back.displayLanguage)
            assertEquals(child.readingPreferences, back.readingPreferences)
            assertEquals(child.childConfiguration, back.childConfiguration)
        }
    }

    @Test fun absentLegacyChoicesFollowBothParentLanguages() {
        val legacy = childState().copy(childConfiguration = ChildConfiguration(alice, null, null))
        assertEquals("ar", legacy.displayLanguage)
        assertEquals("en", legacy.copy(language = "en").displayLanguage)
        val inherited = legacy.copy(childConfiguration = configuration(alice, null))
        assertEquals("en", inherited.copy(language = "en").displayLanguage)
    }

    @Test fun childSwitchCannotReusePreviousOwnersPreferences() {
        val switched = childState().copy(selectedChildId = bob.id)
        assertNull(switched.selectedConfiguration)
        assertEquals("ar", switched.displayLanguage)
        val refreshed = switched.copy(childConfiguration = configuration(bob, AppLanguage.ARABIC), language = "en")
        assertEquals("ar", refreshed.displayLanguage)
        assertEquals("en", refreshed.copy(parentOpen = true).displayLanguage)
    }

    @Test fun deletingSelectedProfileRemovesStaleLanguageAndConfiguration() {
        val deleted = childState().copy(profiles = listOf(bob))
        assertNull(deleted.child)
        assertNull(deleted.selectedConfiguration)
        assertEquals("ar", deleted.displayLanguage)
        assertEquals("en", deleted.copy(language = "en").displayLanguage)
    }

    @Test fun parentPreferenceChangeNeverRewritesChildOverride() {
        val changed = childState().copy(language = "en")
        assertEquals(AppLanguage.ENGLISH, changed.childConfiguration!!.settings!!.uiLanguage)
        val arabicChild = changed.copy(childConfiguration = configuration(alice, AppLanguage.ARABIC))
        assertEquals("ar", arabicChild.displayLanguage)
        assertEquals("en", arabicChild.copy(parentOpen = true).displayLanguage)
        assertEquals(AppLanguage.ARABIC, arabicChild.childConfiguration!!.settings!!.uiLanguage)
    }

    @Test fun parentDraftRejectsConfigurationForAnotherChild() {
        try {
            ChildProfileEditRequest(alice.id, 7, "draft", configuration(bob, AppLanguage.ENGLISH))
            fail("A draft cannot expose another child's configuration.")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun onboardingRetainsParentLanguageEvenIfAChildConfigurationIsPresent() {
        val onboarding = childState().copy(pinReady = false)
        assertEquals("ar", onboarding.displayLanguage)
        assertEquals("en", onboarding.copy(pinReady = true).displayLanguage)
    }
}

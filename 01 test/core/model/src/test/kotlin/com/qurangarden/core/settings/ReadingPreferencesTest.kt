package com.qurangarden.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingPreferencesTest {
    @Test
    fun firstInstallHasIndependentReadableSizeWithoutEnablingOptionalModes() {
        val preferences = ReadingPreferences.fromStored(null)
        assertEquals(30, preferences.quranFontSizeSp)
        assertFalse(preferences.highContrast)
        assertFalse(preferences.reducedMotion)
        assertFalse(preferences.focusMode)
    }

    @Test
    fun everySelectableSizeSurvivesPersistenceIncludingBothEndpoints() {
        for (size in 22..44 step 2) {
            assertEquals(size, ReadingPreferences.fromStored(size).quranFontSizeSp)
        }
    }

    @Test
    fun corruptedAndUnsupportedStoredSizesDoNotCrashOrCreateUnreadableText() {
        for (size in listOf(Int.MIN_VALUE, -1, 0, 20, 23, 45, 128, Int.MAX_VALUE)) {
            assertEquals(30, ReadingPreferences.fromStored(size).quranFontSizeSp)
        }
    }

    @Test
    fun invalidNewWritesAreRejectedRatherThanSilentlyChangingTheRequestedSize() {
        for (size in listOf(0, 21, 23, 45, Int.MAX_VALUE)) {
            assertThrows(IllegalArgumentException::class.java) { ReadingPreferences(quranFontSizeSp = size) }
        }
    }

    @Test
    fun invalidSizeDoesNotDiscardPersistedAccessibilityPreferences() {
        val preferences = ReadingPreferences.fromStored(999, true, true, true)
        assertEquals(30, preferences.quranFontSizeSp)
        assertTrue(preferences.highContrast)
        assertTrue(preferences.reducedMotion)
        assertTrue(preferences.focusMode)
    }

}

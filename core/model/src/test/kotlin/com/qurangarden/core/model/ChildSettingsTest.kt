package com.qurangarden.core.model

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class ChildSettingsTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val at = Instant.parse("2026-10-11T09:00:00Z")

    @Test fun missingLanguageInheritsEitherParentChoiceWithoutPersistingIt() {
        val settings = ChildSettings(child, updatedAt = at)
        assertEquals(AppLanguage.ARABIC, settings.effectiveLanguage(AppLanguage.ARABIC))
        assertEquals(AppLanguage.ENGLISH, settings.effectiveLanguage(AppLanguage.ENGLISH))
        assertNull(settings.uiLanguage)
        assertNull(settings.avatarRef)
    }

    @Test fun aChildOverrideDoesNotChangeTheParentLanguageOrChildIdentity() {
        val parentLanguage = AppLanguage.ARABIC
        val settings = ChildSettings(child, AppLanguage.ENGLISH, "leaf", at)
        assertEquals(AppLanguage.ENGLISH, settings.effectiveLanguage(parentLanguage))
        assertEquals(AppLanguage.ARABIC, parentLanguage)
        assertEquals(child, settings.copy(uiLanguage = null).childId)
        assertEquals(AppLanguage.ARABIC, settings.copy(uiLanguage = null).effectiveLanguage(parentLanguage))
    }

    @Test fun onlyTheFourPrivateLocalAvatarReferencesAreAccepted() {
        assertEquals(setOf("seedling", "leaf", "flower", "tree"), ChildSettings.SUPPORTED_AVATAR_REFS)
        ChildSettings.SUPPORTED_AVATAR_REFS.forEach { ref ->
            assertEquals(ref, ChildSettings(child, avatarRef = ref, updatedAt = at).avatarRef)
        }
        listOf("", " ", "Leaf", "sprout", "unknown", "content://child/photo", "https://example.org/photo",
            "leaf\n").forEach { ref ->
            assertThrows(IllegalArgumentException::class.java) {
                ChildSettings(child, avatarRef = ref, updatedAt = at)
            }
        }
    }

    @Test fun theSharedPresetAllowListCannotBeChangedByAnAdapter() {
        assertThrows(UnsupportedOperationException::class.java) {
            (ChildSettings.SUPPORTED_AVATAR_REFS as MutableSet<String>).add("external")
        }
    }

    @Test fun settingsCannotCarryANegativeStorageTimestamp() {
        assertEquals(Instant.EPOCH, ChildSettings(child, updatedAt = Instant.EPOCH).updatedAt)
        assertThrows(IllegalArgumentException::class.java) {
            ChildSettings(child, updatedAt = Instant.EPOCH.minusNanos(1))
        }
    }
}

package com.qurangarden.core.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ChildProfileTest {
    private val createdAt = Instant.parse("2026-10-06T00:00:00Z")
    private val profile = ChildProfile(
        id = ChildId.parse("12345678-abcd-4abc-8def-123456789abc"),
        parentScopeId = "local-parent-test-scope",
        displayName = "Test alias",
        ageBand = AgeBand.AGES_7_TO_9,
        uiLanguage = AppLanguage.ARABIC,
        avatarType = AvatarType.PRESET,
        avatarRef = null,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    @Test
    fun changingAnAliasDoesNotChangeTheChildIdentity() {
        assertEquals(profile.id, profile.copy(displayName = "Another test alias").id)
    }

    @Test
    fun blankScopeNamesAndAvatarReferencesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { profile.copy(parentScopeId = " ") }
        assertThrows(IllegalArgumentException::class.java) { profile.copy(displayName = "\n") }
        assertThrows(IllegalArgumentException::class.java) { profile.copy(avatarRef = "") }
    }

    @Test
    fun profileUpdatesCannotPrecedeCreation() {
        assertThrows(IllegalArgumentException::class.java) {
            profile.copy(updatedAt = createdAt.minusSeconds(1))
        }
    }
}

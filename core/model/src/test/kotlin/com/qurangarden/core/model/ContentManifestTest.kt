package com.qurangarden.core.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ContentManifestTest {
    // Synthetic metadata only: these tests contain no religious payload or approved source.
    private val manifest = ContentManifest(
        schemaVersion = 1,
        contentVersion = "synthetic-test-version",
        source = "Synthetic unit-test metadata; no payload",
        checksumSha256 = "0".repeat(64),
        surahCount = 114,
        importedAt = Instant.parse("2026-10-06T00:00:00Z"),
    )

    @Test
    fun metadataIsUnverifiedUnlessReviewStatusIsExplicit() {
        assertEquals(VerificationStatus.DRAFT, manifest.verificationStatus)
    }

    @Test
    fun malformedChecksumsAreRejected() {
        listOf("", "0".repeat(63), "0".repeat(65), "g".repeat(64)).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                manifest.copy(checksumSha256 = invalid)
            }
        }
    }

    @Test
    fun absentSourceOrVersionIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { manifest.copy(source = " ") }
        assertThrows(IllegalArgumentException::class.java) { manifest.copy(contentVersion = "") }
        assertThrows(IllegalArgumentException::class.java) { manifest.copy(schemaVersion = 0) }
    }

    @Test
    fun completeDatasetManifestCannotDeclareAPartialOrExcessSurahCount() {
        listOf(0, 113, 115).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                manifest.copy(surahCount = invalid)
            }
        }
    }
}

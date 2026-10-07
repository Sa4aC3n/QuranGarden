package com.qurangarden.core.downloads

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioDownloadRulesTest {
    private fun record() = AudioDownloadRecord(UUID.randomUUID().toString(), 1, "a".repeat(64), 123, 123,
        "b".repeat(64), "https://cdn.mp3quran.net/test/001.mp3", 50_000, 1_000)

    @Test fun completeRequiresFullBytesHashAndVerificationReceipt() {
        val queued = record()
        assertThrows(IllegalArgumentException::class.java) { queued.copy(status = AudioDownloadStatus.COMPLETE) }
        assertThrows(IllegalArgumentException::class.java) {
            queued.copy(status = AudioDownloadStatus.COMPLETE, downloadedBytes = 99, totalBytes = 100,
                sha256 = "c".repeat(64), verifiedFileModifiedMillis = 1234)
        }
        val complete = queued.copy(status = AudioDownloadStatus.COMPLETE, downloadedBytes = 100,
            totalBytes = 100, sha256 = "c".repeat(64), verifiedFileModifiedMillis = 1234)
        assertEquals(AudioDownloadStatus.COMPLETE, complete.status)
    }

    @Test fun rangeMustBeExactAndBounded() {
        assertTrue(AudioDownloadRules.validContentRange("bytes 40-99/100", 40, 100))
        listOf("bytes 0-99/100", "bytes 40-98/100", "bytes 40-99/101", "bytes 40-99/*",
            "bytes 40-99/100 extra", "bytes 40-99/999999999999999999999999").forEach {
            assertFalse(it, AudioDownloadRules.validContentRange(it, 40, 100))
        }
    }

    @Test fun weakEntityTagCannotResumeWithoutModificationDate() {
        assertEquals(null, record().copy(etag = "W/\"abc\"").resumeValidator)
        assertEquals("\"abc\"", record().copy(etag = "\"abc\"").resumeValidator)
        assertEquals("Wed, 07 Oct 2026 12:00:00 GMT", record().copy(etag = "W/\"abc\"",
            lastModified = "Wed, 07 Oct 2026 12:00:00 GMT").resumeValidator)
    }

    @Test fun downloadSourceCannotCarryChildIdentifiersOrCredentialsInQuery() {
        assertTrue(AudioDownloadRules.isPublisherUrl("https://cdn.mp3quran.net/audio/001.mp3"))
        listOf("http://cdn.mp3quran.net/audio/001.mp3", "https://mp3quran.net.attacker.invalid/a.mp3",
            "https://user:secret@cdn.mp3quran.net/a.mp3", "https://cdn.mp3quran.net/a.mp3?child=123",
            "https://cdn.mp3quran.net:444/a.mp3", "file:///private/a.mp3").forEach {
            assertFalse(it, AudioDownloadRules.isPublisherUrl(it))
        }
    }

    @Test fun noRecordCanClaimUnapprovedOrOverSizeRecording() {
        assertThrows(IllegalArgumentException::class.java) { record().copy(approvedAtMillis = 0) }
        assertThrows(IllegalArgumentException::class.java) {
            record().copy(totalBytes = AudioDownloadRules.MAX_RECORDING_BYTES + 1)
        }
        assertThrows(IllegalArgumentException::class.java) { record().copy(downloadedBytes = 100, totalBytes = 99) }
        assertThrows(IllegalArgumentException::class.java) { record().copy(sourceIdentity = "unverified") }
    }

    @Test fun storageEstimateIsExplicitBoundedEstimate() {
        assertEquals(1_760_000L, AudioDownloadRules.estimateBytes(50_000))
        assertTrue(AudioDownloadRules.estimateBytes(1) >= 65_536)
        assertThrows(IllegalArgumentException::class.java) { AudioDownloadRules.estimateBytes(86_400_001) }
    }

    @Test fun changedObjectOrUnknownValidatorMustRestartInsteadOfAppend() {
        assertEquals(40L, AudioDownloadRules.resumeOffset(40, 100, 100, "\"same\"", "\"same\""))
        assertEquals(0L, AudioDownloadRules.resumeOffset(40, 100, 100, "\"old\"", "\"new\""))
        assertEquals(0L, AudioDownloadRules.resumeOffset(40, 100, 99, "\"same\"", "\"same\""))
        assertEquals(0L, AudioDownloadRules.resumeOffset(101, 100, 100, "\"same\"", "\"same\""))
        assertEquals(0L, AudioDownloadRules.resumeOffset(40, 100, 100, null, null))
    }

    @Test fun pausedDeletedReplacedAndStoppedWorkCannotCommitCompletion() {
        val approved = record()
        assertTrue(AudioDownloadRules.mayMutate(approved, approved.copy(status = AudioDownloadStatus.VERIFYING), false))
        listOf(AudioDownloadStatus.PAUSED, AudioDownloadStatus.DELETING, AudioDownloadStatus.FAILED).forEach {
            assertFalse(AudioDownloadRules.mayMutate(approved, approved.copy(status = it), false))
        }
        assertFalse(AudioDownloadRules.mayMutate(approved, approved.copy(transferGeneration = 1), false))
        assertFalse(AudioDownloadRules.mayMutate(approved, approved.copy(id = UUID.randomUUID().toString()), false))
        assertFalse(AudioDownloadRules.mayMutate(approved, approved.copy(sourceIdentity = "c".repeat(64)), false))
        assertFalse(AudioDownloadRules.mayMutate(approved, approved, true))
    }
}

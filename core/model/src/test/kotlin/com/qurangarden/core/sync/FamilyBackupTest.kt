package com.qurangarden.core.sync

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.UUID
import com.qurangarden.core.model.AyahKey

class FamilyBackupTest {
    private val family = "00000000-0000-4000-8000-000000000001"
    private val device = "00000000-0000-4000-8000-000000000002"
    private val child = "00000000-0000-4000-8000-000000000003"
    private fun stamp(time: Long = 100, counter: Long = 1) = SyncStamp(counter, device, time)
    private fun snapshot(id: String = child) = FamilySnapshot(familyId = family, deviceId = device,
        sequence = 10, createdAtMillis = 100,
        children = listOf(BackupChild(id, "نور", "AGES_7_TO_9", 10, 3, stamp())),
        progress = emptyList(), attempts = emptyList(), sessions = emptyList(), unlocks = emptyList())
    private fun progress(time: Long, counter: Long = 1) = BackupProgress(child, 1, 1, "MEMORIZED",
        time, time, null, 1, 0, 0.0, time + 86_400_000, time, 1, stamp(time, counter))
    private fun attempt(eventId: String = "$child:event", time: Long = 100) =
        BackupAttempt(eventId, child, 1, 1, true, true, true, time, stamp(time))
    private inline fun refuses(block: () -> Unit) {
        try { block(); fail("Expected invalid backup to be rejected.") } catch (_: IllegalArgumentException) { }
    }

    @Test fun binaryRoundTripPreservesUUIDsAndEveryEvidenceField() {
        val thirdRecall = 86_400_100L
        val completionId = "$child:10:1:1:complete"
        val original = snapshot().copy(progress = listOf(progress(thirdRecall).copy(status = "STABLE",
            successfulRecallCount = 3, firstLearnedAtMillis = 100, lastReviewedAtMillis = thirdRecall,
            nextReviewAtMillis = thirdRecall + 3 * 86_400_000L)),
            attempts = listOf(attempt("first", 100), attempt("second", 100), attempt(completionId, thirdRecall)),
            sessions = listOf(BackupSession(child, 1, 1, 1, "COMPLETE", 2, true, true, true,
                10, thirdRecall, false, stamp())),
            unlocks = listOf(BackupUnlock(child, "verified-ayahs-1", completionId, stamp(thirdRecall))))
        assertEquals(original, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(original)))
    }

    @Test fun gardenUnlockNeedsOwnedEvidenceAndEnoughHistoricallyCreditedAyahs() {
        val reward = BackupUnlock(child, "verified-ayahs-1", "third", stamp())
        refuses { snapshot().copy(unlocks = listOf(reward)).validate() }
        // Three successful taps before the next due date still represent only two credits.
        val early = listOf(attempt("first", 100), attempt("second", 100), attempt("third", 101))
        refuses { snapshot().copy(attempts = early, unlocks = listOf(reward)).validate() }
        val historical = early.dropLast(1) + attempt("third", 86_400_100L)
        snapshot().copy(attempts = historical, unlocks = listOf(reward)).validate()
        refuses { snapshot().copy(attempts = historical,
            unlocks = listOf(reward.copy(ruleId = "verified-ayahs-3"))).validate() }
        snapshot().copy(attempts = historical + attempt("unconfirmed", 86_400_101L).copy(parentConfirmed = false),
            unlocks = listOf(reward.copy(eventId = "unconfirmed"))).validate()
        val sibling = "00000000-0000-4000-8000-000000000004"
        val siblingEvent = attempt("sibling-event", 100).copy(childId = sibling)
        refuses { snapshot().copy(children = snapshot().children + snapshot(sibling).children,
            attempts = historical + siblingEvent,
            unlocks = listOf(reward.copy(eventId = siblingEvent.eventId))).validate() }
    }

    @Test fun laterReviewFailurePreservesPreviouslyEarnedGardenUnlock() {
        val earnedAt = 86_400_100L
        val failedAt = earnedAt + 1
        val history = listOf(attempt("first", 100), attempt("second", 100), attempt("third", earnedAt),
            attempt("failure", failedAt).copy(recalledWithoutText = false, connectedRecall = false, parentConfirmed = false))
        val reviewed = progress(failedAt).copy(status = "NEEDS_REVIEW", successfulRecallCount = 3,
            firstLearnedAtMillis = 100, lastRecallAtMillis = earnedAt, lastReviewedAtMillis = failedAt,
            recentFailureCount = 1, difficultyScore = 1.0, nextReviewAtMillis = failedAt)
        val value = snapshot().copy(progress = listOf(reviewed), attempts = history,
            unlocks = listOf(BackupUnlock(child, "verified-ayahs-1", "failure", stamp(failedAt))))
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
    }

    @Test fun journeysHabitsAndPassiveListeningCursorRoundTripWithoutSourceContent() {
        val journey = BackupJourney(child, "2026-10-07", "MORNING", "Africa/Cairo", 10, false, 1, 1, 100, stamp())
        val item = BackupJourneyItem(child, "2026-10-07", "MORNING", 0, "RECALL", listOf(AyahKey(1, 1)),
            "COMPLETED", null, null, 100, listOf("$child:event"), stamp())
        val original = snapshot().copy(attempts = listOf(attempt()), journeys = listOf(journey), journeyItems = listOf(item),
            habits = listOf(BackupHabit(child, UUID.randomUUID().toString(), "AFTER_BREAKFAST", "بعد الفطور",
                "After breakfast", 480, true, "MORNING", stamp())),
            companions = listOf(BackupCompanion(child, "BEDTIME", listOf(AyahKey(1, 1)), 2, 0, 1, stamp())))
        assertEquals(original, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(original)))
        refuses { original.copy(journeyItems = listOf(item.copy(targetAyahs = listOf(AyahKey(1, 2))))).validate() }
        refuses { original.copy(journeyItems = listOf(item.copy(completedAtMillis = 99))).validate() }
        refuses { original.copy(journeys = listOf(journey.copy(generationAlgorithmVersion = 99))).validate() }
    }

    @Test fun backupIsAuthenticatedAndDecryptsWithSeparatePassphrase() {
        val password = "family phrase 2026".toCharArray()
        val encrypted = EncryptedFamilyBackup.encrypt(snapshot(), password)
        assertFalse(String(encrypted, Charsets.ISO_8859_1).contains(child))
        assertEquals(snapshot(), EncryptedFamilyBackup.decrypt(encrypted, password))
        password.fill('\u0000')
    }

    @Test fun freshSaltAndIvPreventRepeatedCiphertext() {
        val password = "separate phrase 2026".toCharArray()
        assertFalse(EncryptedFamilyBackup.encrypt(snapshot(), password)
            .contentEquals(EncryptedFamilyBackup.encrypt(snapshot(), password)))
    }

    @Test fun wrongPasswordAndCiphertextTamperingFailAuthentication() {
        val encrypted = EncryptedFamilyBackup.encrypt(snapshot(), "correct phrase 2026".toCharArray())
        var failures = 0
        try { EncryptedFamilyBackup.decrypt(encrypted, "wrong phrase 2026".toCharArray()) }
        catch (_: javax.crypto.AEADBadTagException) { failures++ }
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
        try { EncryptedFamilyBackup.decrypt(encrypted, "correct phrase 2026".toCharArray()) }
        catch (_: javax.crypto.AEADBadTagException) { failures++ }
        assertEquals(2, failures)
    }

    @Test fun parentPinIsNotAnAcceptedBackupPassphrase() {
        refuses { EncryptedFamilyBackup.encrypt(snapshot(), "123456".toCharArray()) }
        refuses { EncryptedFamilyBackup.encrypt(snapshot(), "            ".toCharArray()) }
    }

    @Test fun unboundedKdfParametersAreRejectedBeforeDerivation() {
        val encrypted = EncryptedFamilyBackup.encrypt(snapshot(), "family phrase 2026".toCharArray())
        encrypted[8] = 127
        refuses { EncryptedFamilyBackup.decrypt(encrypted, "family phrase 2026".toCharArray()) }
    }

    @Test fun unsupportedSchemaTrailingBytesAndHugeStringLengthFailClosed() {
        val bytes = FamilySnapshotCodec.encode(snapshot())
        refuses { FamilySnapshotCodec.decode(bytes + byteArrayOf(1)) }
        val unsupported = bytes.copyOf().also { it[7] = (FamilySnapshot.CURRENT_SCHEMA_VERSION + 1).toByte() }
        refuses { FamilySnapshotCodec.decode(unsupported) }
        val hugeString = bytes.copyOf().also { it[8] = 127; it[9] = -1; it[10] = -1; it[11] = -1 }
        refuses { FamilySnapshotCodec.decode(hugeString) }
    }

    @Test fun boundedStreamRejectsBeforeReturningAnOversizedFile() {
        refuses { FamilySnapshotCodec.readBounded(ByteArrayInputStream(ByteArray(1025)), 1024) }
        assertEquals(1024, FamilySnapshotCodec.readBounded(ByteArrayInputStream(ByteArray(1024)), 1024).size)
    }

    @Test fun oversizeExportFailsWhileWritingInsteadOfGrowingAnUnboundedBuffer() {
        val records = List(FamilySnapshot.MAX_RECORDS) { index ->
            attempt(index.toString().padEnd(128, 'x'))
        }
        refuses { FamilySnapshotCodec.encode(snapshot().copy(attempts = records)) }
    }

    @Test fun ownershipAndDuplicateUUIDsAreValidatedBeforeImport() {
        refuses { snapshot().copy(progress = listOf(progress(100).copy(childId = UUID.randomUUID().toString()))).validate() }
        refuses { snapshot().copy(children = snapshot().children + snapshot().children).validate() }
        refuses { snapshot().copy(attempts = listOf(attempt(), attempt())).validate() }
    }

    @Test fun unsupportedCreditAndUnrelatedRecallTimestampsAreRejected() {
        refuses { snapshot().copy(progress = listOf(progress(100))).validate() }
        refuses { snapshot().copy(progress = listOf(progress(100).copy(successfulRecallCount = 6, status = "MASTERED")),
            attempts = listOf(attempt())).validate() }
        refuses { snapshot().copy(progress = listOf(progress(100).copy(firstLearnedAtMillis = 50)),
            attempts = listOf(attempt())).validate() }
    }

    @Test fun invalidCompletionAndAssistedRecallCannotEnterStorage() {
        val base = BackupSession(child, 1, 1, 1, "RECALL", 0, false, false, false, 10, null, false, stamp())
        refuses { snapshot().copy(sessions = listOf(base.copy(step = "CONNECT"))).validate() }
        refuses { snapshot().copy(sessions = listOf(base.copy(step = "VERIFY", recallSuccess = true))).validate() }
        refuses { snapshot().copy(sessions = listOf(base.copy(step = "COMPLETE", recallSuccess = true,
            linked = true, parentConfirmed = true, completedAtMillis = 100, textRevealed = true))).validate() }
    }

    @Test fun completedSessionRequiresItsExactOwnedVerifiedProducerEvent() {
        val complete = BackupSession(child, 1, 1, 1, "COMPLETE", 0, true, true, true, 10, 100, false, stamp())
        val evidence = attempt("$child:10:1:1:complete", 100)
        val value = snapshot().copy(attempts = listOf(evidence), sessions = listOf(complete))
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
        refuses { value.copy(attempts = emptyList()).validate() }
        refuses { value.copy(attempts = listOf(evidence.copy(eventId = "unrelated-event"))).validate() }
        refuses { value.copy(attempts = listOf(evidence.copy(occurredAtMillis = 101))).validate() }
        refuses { value.copy(attempts = listOf(evidence.copy(ayah = 2))).validate() }
        refuses { value.copy(attempts = listOf(evidence.copy(parentConfirmed = false))).validate() }
        refuses { value.copy(attempts = listOf(evidence.copy(recalledWithoutText = false))).validate() }
        refuses { value.copy(attempts = listOf(evidence.copy(connectedRecall = false))).validate() }
        refuses { value.copy(sessions = listOf(complete.copy(rangeEnd = 2))).validate() }
        val sibling = "00000000-0000-4000-8000-000000000004"
        refuses { value.copy(children = value.children + snapshot(sibling).children,
            attempts = listOf(evidence.copy(childId = sibling))).validate() }
    }

    @Test fun replayingBackupIsIdempotentAndDoesNotDoubleCountRecalls() {
        val original = snapshot().copy(progress = listOf(progress(100)), attempts = listOf(attempt()))
        val merged = FamilySnapshotMerger.merge(original, original)
        assertEquals(original, merged)
        assertEquals(1, merged.progress.single().successfulRecallCount)
        assertEquals(1, merged.attempts.size)
    }

    @Test fun olderProgressCannotOverwriteNewerProgressEvenWithHigherRevision() {
        val local = snapshot().copy(progress = listOf(progress(200, 1)), attempts = listOf(attempt("newer", 200)))
        val old = snapshot().copy(progress = listOf(progress(100, 9)), attempts = listOf(attempt("older", 100)))
        assertEquals(200L, FamilySnapshotMerger.merge(local, old).progress.single().updatedAtMillis)
        assertEquals(200L, FamilySnapshotMerger.merge(old, local).progress.single().updatedAtMillis)
    }

    @Test fun immutableEvidenceCollisionAbortsTheWholeMerge() {
        val local = snapshot().copy(attempts = listOf(attempt()))
        val collision = snapshot().copy(attempts = listOf(attempt(time = 101)))
        refuses { FamilySnapshotMerger.merge(local, collision) }
    }

    @Test fun mergingDistinctEventsRetainsEvidenceWithoutSummingSnapshotCredit() {
        val local = snapshot().copy(progress = listOf(progress(100)), attempts = listOf(attempt("a")))
        val incoming = snapshot().copy(progress = listOf(progress(200)), attempts = listOf(attempt("b", 200)))
        val result = FamilySnapshotMerger.merge(local, incoming)
        assertEquals(2, result.attempts.size)
        assertEquals(1, result.progress.single().successfulRecallCount)
    }

    @Test fun deletedChildCannotResurrectFromAnOldOrNewerDeviceSnapshot() {
        val tombstone = SyncTombstone(SyncRecordKind.CHILD, child, child, stamp(200, 5))
        val local = snapshot().copy(children = emptyList(), tombstones = listOf(tombstone))
        val incoming = snapshot().copy(progress = listOf(progress(300, 9)), attempts = listOf(attempt(time = 300)))
        val result = FamilySnapshotMerger.merge(local, incoming)
        assertTrue(result.children.isEmpty()); assertTrue(result.progress.isEmpty()); assertTrue(result.attempts.isEmpty())
        assertTrue(result.tombstones.contains(tombstone))
        assertEquals(2, result.tombstones.size)
        assertEquals(SyncTombstone(SyncRecordKind.ATTEMPT, child, "$child:event", stamp(300, 5)),
            result.tombstones.single { it.kind == SyncRecordKind.ATTEMPT })
    }

    @Test fun sessionDeletionWinsAnOlderCheckpointButNotANewerExplicitSession() {
        val deletion = SyncTombstone(SyncRecordKind.SESSION, child, child, stamp(200, 5))
        val local = snapshot().copy(tombstones = listOf(deletion))
        val oldSession = BackupSession(child, 1, 1, 1, "LISTEN", 0, false, false, false, 10, null, false, stamp(100))
        assertTrue(FamilySnapshotMerger.merge(local, snapshot().copy(sessions = listOf(oldSession))).sessions.isEmpty())
        assertEquals(1, FamilySnapshotMerger.merge(local,
            snapshot().copy(sessions = listOf(oldSession.copy(startedAtMillis = 300, stamp = stamp(300, 9))))).sessions.size)
    }

    @Test fun foreignFamilyRequiresSeparateExplicitImportAndRejectsUUIDCollision() {
        val unrelated = snapshot(UUID.randomUUID().toString()).copy(familyId = UUID.randomUUID().toString())
        refuses { FamilySnapshotMerger.merge(snapshot(), unrelated) }
        refuses { FamilySnapshotMerger.importForeign(snapshot(), unrelated, false) }
        assertEquals(2, FamilySnapshotMerger.importForeign(snapshot(), unrelated, true).children.size)
        refuses { FamilySnapshotMerger.importForeign(snapshot(), unrelated.copy(children = snapshot().children), true) }
    }
}

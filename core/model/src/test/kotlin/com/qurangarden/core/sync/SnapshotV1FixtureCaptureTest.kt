package com.qurangarden.core.sync

import com.qurangarden.core.model.AyahKey
import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

/** One-time capture by the unchanged v1 encoder. All identifiers and data are synthetic. */
class SnapshotV1FixtureCaptureTest {
    @Test fun captureOriginalPlaintextAndAuthenticatedEnvelope() {
        val family = "00000000-0000-4000-8000-000000000001"
        val device = "00000000-0000-4000-8000-000000000002"
        val child = "00000000-0000-4000-8000-000000000003"
        val deletedChild = "00000000-0000-4000-8000-000000000004"
        val habit = "00000000-0000-4000-8000-000000000005"
        val deletedHabit = "00000000-0000-4000-8000-000000000006"
        val recalledAt = 86_400_100L
        val stamp = SyncStamp(2, device, recalledAt)
        val deletion = SyncStamp(1, device, 50)
        val completionId = "$child:10:1:1:complete"
        fun attempt(id: String, at: Long) = BackupAttempt(id, child, 1, 1,
            true, true, true, at, SyncStamp(2, device, at))
        val tombstones = listOf(
            SyncTombstone(SyncRecordKind.CHILD, deletedChild, deletedChild, deletion),
            SyncTombstone(SyncRecordKind.PROGRESS, child, "$child:1:2", deletion),
            SyncTombstone(SyncRecordKind.ATTEMPT, child, "deleted-event", deletion),
            SyncTombstone(SyncRecordKind.SESSION, child, child, deletion),
            SyncTombstone(SyncRecordKind.UNLOCK, child, "$child:verified-ayahs-3", deletion),
            SyncTombstone(SyncRecordKind.JOURNEY, child, "$child:1970-01-01:EVENING", deletion),
            SyncTombstone(SyncRecordKind.JOURNEY_ITEM, child, "$child:1970-01-01:EVENING:0", deletion),
            SyncTombstone(SyncRecordKind.HABIT, child, "$child:$deletedHabit", deletion),
            SyncTombstone(SyncRecordKind.COMPANION, child, child, deletion),
        )
        val original = FamilySnapshot(schemaVersion = 1, familyId = family, deviceId = device,
            sequence = 10, createdAtMillis = recalledAt,
            children = listOf(BackupChild(child, "طفل تجريبي", "AGES_7_TO_9", 10, 3, stamp)),
            progress = listOf(BackupProgress(child, 1, 1, "STABLE", 100, recalledAt, recalledAt,
                3, 0, 0.0, recalledAt + 3 * 86_400_000L, recalledAt, 1, stamp)),
            attempts = listOf(attempt("first", 100), attempt("second", 100), attempt(completionId, recalledAt)),
            sessions = listOf(BackupSession(child, 1, 1, 1, "COMPLETE", 2, true, true, true,
                10, recalledAt, false, stamp)),
            unlocks = listOf(BackupUnlock(child, "verified-ayahs-1", completionId, stamp)),
            tombstones = tombstones,
            journeys = listOf(BackupJourney(child, "1970-01-02", "MORNING", "UTC", 100,
                false, 1, 1, null, stamp)),
            journeyItems = listOf(BackupJourneyItem(child, "1970-01-02", "MORNING", 0, "LISTEN",
                listOf(AyahKey(1, 1)), "PENDING", null, null, null, emptyList(), stamp)),
            habits = listOf(BackupHabit(child, habit, "AFTER_BREAKFAST", "موعد تجريبي", "Test time",
                480, true, "MORNING", stamp)),
            companions = listOf(BackupCompanion(child, "BEDTIME", listOf(AyahKey(1, 1), AyahKey(1, 2)),
                3, 1, 2, stamp)),
        ).validate()
        val plaintext = FamilySnapshotCodec.encode(original)
        val phrase = "synthetic v1 fixture phrase".toCharArray()
        val encrypted = try { EncryptedFamilyBackup.encrypt(original, phrase) }
            finally { phrase.fill('\u0000') }
        assertEquals(original, FamilySnapshotCodec.decode(plaintext))
        assertEquals(original, EncryptedFamilyBackup.decrypt(encrypted,
            "synthetic v1 fixture phrase".toCharArray()))
        fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        println("QG_V1_FIXTURE_PLAINTEXT_B64=" + Base64.getEncoder().encodeToString(plaintext))
        println("QG_V1_FIXTURE_PLAINTEXT_SHA256=" + hash(plaintext))
        println("QG_V1_FIXTURE_ENCRYPTED_B64=" + Base64.getEncoder().encodeToString(encrypted))
        println("QG_V1_FIXTURE_ENCRYPTED_SHA256=" + hash(encrypted))
    }
}

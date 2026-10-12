package com.qurangarden.core.sync

import com.qurangarden.core.model.AyahKey
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64
import java.nio.ByteBuffer

/** Immutable vectors captured by the genuine old encoder in CI 38122244452 before V2 edits. */
class SnapshotV1FixtureCaptureTest {
    @Test fun fixedOriginalPlaintextDecodesAndReencodesByteForByte() {
        val bytes = fixture("family-snapshot-v1.base64")
        assertEquals("41d11afe8dee065352f86306bdec8f6a21ee16a6da330ef6f2da4b4cb9740fbf", hash(bytes))
        assertEquals(originalSnapshot(), FamilySnapshotCodec.decode(bytes))
        assertArrayEquals(bytes, FamilySnapshotCodec.encode(originalSnapshot()))
    }

    @Test fun fixedOriginalAuthenticatedEnvelopeStillDecryptsToEveryLegacyRecord() {
        val bytes = fixture("family-backup-v1.base64")
        assertEquals("b7324240010e2da5a30e309c2bec44bf9b902f84dc1d6b05911e9aca4cc4bc75", hash(bytes))
        val phrase = "synthetic v1 fixture phrase".toCharArray()
        try { assertEquals(originalSnapshot(), EncryptedFamilyBackup.decrypt(bytes, phrase)) }
        finally { phrase.fill('\u0000') }
    }

    @Test fun newDeletionOrdinalsCannotEnterALegacyPayloadAfterTheEnumGrows() {
        val bytes = fixture("family-snapshot-v1.base64")
        val deletedChild = "00000000-0000-4000-8000-000000000004".toByteArray(Charsets.UTF_8)
        val prefix = ByteBuffer.allocate(12 + deletedChild.size).putInt(9).putInt(0)
            .putInt(deletedChild.size).put(deletedChild).array()
        val offsets = (0..bytes.size - prefix.size).filter { offset ->
            prefix.indices.all { bytes[offset + it] == prefix[it] }
        }
        assertEquals(1, offsets.size)
        listOf(9, 10).forEach { newOrdinal ->
            val mutated = bytes.copyOf()
            ByteBuffer.wrap(mutated).putInt(offsets.single() + 4, newOrdinal)
            try { FamilySnapshotCodec.decode(mutated); fail("V1 cannot contain a V2 deletion kind.") }
            catch (_: IllegalArgumentException) { }
        }
    }

    private fun fixture(name: String): ByteArray = javaClass.getResourceAsStream("/sync/$name")!!.use {
        Base64.getMimeDecoder().decode(it.readBytes())
    }

    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun originalSnapshot(): FamilySnapshot {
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
        return original
    }
}

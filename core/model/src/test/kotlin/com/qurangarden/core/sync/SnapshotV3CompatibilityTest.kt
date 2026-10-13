package com.qurangarden.core.sync

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.quran.SurahInfo
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64

class SnapshotV3CompatibilityTest {
    private val family = "00000000-0000-4000-8000-000000000001"
    private val device = "00000000-0000-4000-8000-000000000002"
    private val child = "00000000-0000-4000-8000-000000000003"
    private val sibling = "00000000-0000-4000-8000-000000000004"
    private fun stamp(time: Long = 100, counter: Long = 2) = SyncStamp(counter, device, time)
    private val catalog = QuranCatalog(listOf(SurahInfo(1, "fixture", "fixture", 7)),
        (1..7).map { QuranVerse(AyahKey(1, it), "synthetic fixture") })
    private fun passage(event: String = "passage-1") = BackupPassageAttempt(event, child, "CONTINUOUS",
        1, 1, 3, 3, true, true, false, true, true, 100, stamp())
    private fun snapshot() = FamilySnapshot(schemaVersion = 3, familyId = family, deviceId = device, sequence = 10,
        createdAtMillis = 100, children = listOf(BackupChild(child, "fixture child", "AGES_7_TO_9", 10, 3, stamp())),
        progress = emptyList(), attempts = emptyList(), sessions = emptyList(), unlocks = emptyList(),
        passageAttempts = listOf(passage()))
    private fun legacy(version: Int) = snapshot().copy(schemaVersion = version, passageAttempts = emptyList())
    private inline fun refuses(block: () -> Any?) {
        try { block(); fail("Invalid passage transport must fail closed.") }
        catch (_: IllegalArgumentException) { }
        catch (_: java.io.EOFException) { }
    }

    @Test fun fixedV2WireVectorRemainsByteIdenticalWithSettingsAndPlan() {
        val bytes = Base64.getMimeDecoder().decode(checkNotNull(javaClass.getResourceAsStream("/sync/family-snapshot-v2.base64"))
            .bufferedReader().use { it.readText() })
        assertEquals("69d73592a3127cc1a5d9807263024eab19d536aac5eaddafca197ad5e58d03fb",
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val expected = legacy(2).copy(childSettings = listOf(BackupChildSettings(child, "en", "seedling", stamp())),
            memorizationPlans = listOf(BackupMemorizationPlan(child, 1, 1, 7, 31, 127, 12, 1, stamp())))
        assertEquals(expected, FamilySnapshotCodec.decode(bytes))
        assertArrayEquals(bytes, FamilySnapshotCodec.encode(expected))
    }

    @Test fun v3RoundTripAndAuthenticatedEnvelopePreserveEveryPassageFieldWithoutAyahCredit() {
        val value = snapshot()
        assertEquals(3, value.schemaVersion)
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
        val phrase = "synthetic passage family phrase".toCharArray()
        try { assertEquals(value, EncryptedFamilyBackup.decrypt(EncryptedFamilyBackup.encrypt(value, phrase), phrase)) }
        finally { phrase.fill('\u0000') }
        assertTrue(value.progress.isEmpty()); assertTrue(value.attempts.isEmpty()); assertTrue(value.unlocks.isEmpty())
    }

    @Test fun passageDeletionAppendsOrdinalAndOlderSchemasRefuseNewRecordsAndDeletionKinds() {
        assertEquals(11, SyncRecordKind.PASSAGE_ATTEMPT.ordinal)
        val typedDeletion = snapshot().copy(passageAttempts = emptyList(), tombstones = listOf(
            SyncTombstone(SyncRecordKind.PASSAGE_ATTEMPT, child, "passage-1", stamp())))
        val typedBytes = FamilySnapshotCodec.encode(typedDeletion)
        listOf(1, 2).forEach { version ->
            refuses { snapshot().copy(schemaVersion = version).validate() }
            refuses { legacy(version).copy(tombstones = listOf(SyncTombstone(SyncRecordKind.PASSAGE_ATTEMPT,
                child, "passage-1", stamp()))).validate() }
            refuses { FamilySnapshotCodec.decode(typedBytes.copyOf().also { ByteBuffer.wrap(it).putInt(4, version) }) }
        }
    }

    @Test fun importingV1OrV2CannotEraseExistingPassageAndRepeatedMergeAddsNoCredit() {
        val local = snapshot()
        listOf(1, 2).forEach { version ->
            assertEquals(local, FamilySnapshotMerger.merge(local, legacy(version)))
            assertEquals(local.passageAttempts, FamilySnapshotMerger.merge(legacy(version), local).passageAttempts)
        }
        assertEquals(local, FamilySnapshotMerger.merge(local, local))
        assertTrue(FamilySnapshotMerger.merge(local, local).progress.isEmpty())
    }

    @Test fun failedAssistedRevealedAndUnconfirmedPracticeRoundTripAsHistory() {
        val records = listOf(passage("failed").copy(succeeded = false, parentConfirmed = false),
            passage("assisted").copy(assisted = true), passage("revealed").copy(hiddenText = false),
            passage("unconfirmed").copy(parentConfirmed = false), passage("interrupted").copy(continuous = false))
        val value = snapshot().copy(passageAttempts = records)
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
        assertTrue(records.none { it.domainEvidence().verifiedSuccess })
    }

    @Test fun immutablePassageCollisionOrReuseBySingleAyahAbortsEntireMerge() {
        val local = snapshot()
        refuses { FamilySnapshotMerger.merge(local, local.copy(passageAttempts = listOf(passage().copy(assisted = true)))) }
        val oldEvent = BackupAttempt("passage-1", child, 1, 1, true, true, true, 100, stamp())
        refuses { local.copy(attempts = listOf(oldEvent)).validate() }
        refuses { FamilySnapshotMerger.merge(local, legacy(2).copy(attempts = listOf(oldEvent))) }
        refuses { FamilySnapshotMerger.merge(legacy(1).copy(attempts = listOf(oldEvent)), local) }
    }

    @Test fun newRevisionCannotChangeImmutablePassagePayloadButCanRetainSameEvidence() {
        val local = snapshot()
        val newerStamp = stamp(200, 5)
        val repeated = local.copy(passageAttempts = listOf(passage().copy(stamp = newerStamp)))
        assertEquals(repeated.passageAttempts, FamilySnapshotMerger.merge(local, repeated).passageAttempts)
        refuses { FamilySnapshotMerger.merge(local,
            repeated.copy(passageAttempts = listOf(passage().copy(occurredAtMillis = 101, stamp = newerStamp)))) }
    }

    @Test fun canonicalOwnershipTimeSequenceAndDuplicateChecksPrecedeRestore() {
        refuses { snapshot().copy(passageAttempts = listOf(passage().copy(childId = sibling))).validate() }
        refuses { snapshot().copy(passageAttempts = listOf(passage(), passage())).validate() }
        refuses { snapshot().copy(passageAttempts = listOf(passage().copy(occurredAtMillis = 9))).validate() }
        refuses { snapshot().copy(passageAttempts = listOf(passage().copy(stamp = stamp(99)))).validate() }
        refuses { snapshot().copy(passageAttempts = listOf(passage().copy(stamp = stamp(100, 11)))).validate() }
        refuses { snapshot().copy(passageAttempts = listOf(passage().copy(endAyah = 8, anchorAyah = 8)))
            .validateCanonicalAyahs(catalog) }
        refuses { snapshot().copy(passageAttempts = listOf(passage().copy(endAyah = Int.MAX_VALUE,
            anchorAyah = Int.MAX_VALUE))).validateCanonicalAyahs(catalog) }
        snapshot().validateCanonicalAyahs(catalog)
    }

    @Test fun permanentChildDeletionRemovesPassageEvenFromADeviceWithNewerStamps() {
        val local = snapshot()
        val deleted = local.copy(children = emptyList(), passageAttempts = emptyList(),
            tombstones = listOf(SyncTombstone(SyncRecordKind.CHILD, child, child, stamp(200, 5))))
        val future = local.copy(children = local.children.map { it.copy(stamp = stamp(300, 9)) },
            passageAttempts = listOf(passage().copy(stamp = stamp(300, 9))))
        val merged = FamilySnapshotMerger.merge(deleted, future)
        assertTrue(merged.children.isEmpty()); assertTrue(merged.passageAttempts.isEmpty())
        assertTrue(merged.tombstones.containsAll(deleted.tombstones))
        assertTrue(merged.tombstones.any { it.kind == SyncRecordKind.PASSAGE_ATTEMPT && it.recordKey == "passage-1" && it.childId == child })
        val siblingValue = legacy(2).copy(children = listOf(BackupChild(sibling, "sibling", "AGES_4_TO_6", 10, 2, stamp())),
            attempts = listOf(BackupAttempt("passage-1", sibling, 1, 1, true, true, true, 100, stamp())))
        refuses { FamilySnapshotMerger.merge(merged, siblingValue) }
    }

    @Test fun explicitPassageTombstonePreventsOldEvidenceReimport() {
        val local = snapshot()
        val deleted = local.copy(passageAttempts = emptyList(), tombstones = listOf(
            SyncTombstone(SyncRecordKind.PASSAGE_ATTEMPT, child, "passage-1", stamp(200, 5))))
        assertTrue(FamilySnapshotMerger.merge(deleted, local).passageAttempts.isEmpty())
        assertEquals(deleted.tombstones, FamilySnapshotMerger.merge(local, deleted).tombstones)
        val newerChangedPayload = local.copy(passageAttempts = listOf(passage().copy(startAyah = 2,
            occurredAtMillis = 300, stamp = stamp(300, 9))))
        assertTrue(FamilySnapshotMerger.merge(deleted, newerChangedPayload).passageAttempts.isEmpty())
        assertTrue(FamilySnapshotMerger.merge(newerChangedPayload, deleted).passageAttempts.isEmpty())
        refuses { newerChangedPayload.copy(tombstones = deleted.tombstones).validate() }
    }

    @Test fun deletedEventIdentityCannotChangeEvidenceKindOrOwningChild() {
        val local = snapshot()
        val deletedLegacy = legacy(2).copy(tombstones = listOf(
            SyncTombstone(SyncRecordKind.ATTEMPT, child, "passage-1", stamp())))
        refuses { FamilySnapshotMerger.merge(local, deletedLegacy) }
        refuses { FamilySnapshotMerger.merge(deletedLegacy, local) }
        val deletedPassage = local.copy(passageAttempts = emptyList(), tombstones = listOf(
            SyncTombstone(SyncRecordKind.PASSAGE_ATTEMPT, child, "passage-1", stamp())))
        val reused = legacy(2).copy(attempts = listOf(BackupAttempt("passage-1", child, 1, 1,
            true, true, true, 100, stamp())))
        refuses { FamilySnapshotMerger.merge(deletedPassage, reused) }
        refuses { FamilySnapshotMerger.merge(deletedPassage, local.copy(children = local.children +
            listOf(BackupChild(sibling, "sibling", "AGES_4_TO_6", 10, 2, stamp())),
            passageAttempts = listOf(passage().copy(childId = sibling)))) }
    }

    @Test fun typedConnectedJourneyRequiresFreshContinuousOwnedHiddenUnassistedProof() {
        val value = completedJourney(snapshot(), "CONNECTED_RECITATION", listOf(AyahKey(1, 1), AyahKey(1, 2)))
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
        value.validateCanonicalAyahs(catalog)
        listOf(passage().copy(hiddenText = false), passage().copy(continuous = false),
            passage().copy(assisted = true), passage().copy(parentConfirmed = false),
            passage().copy(succeeded = false), passage().copy(occurredAtMillis = 49),
            passage().copy(occurredAtMillis = 101, stamp = stamp(101)),
            passage().copy(startAyah = 3, endAyah = 4, anchorAyah = 4)).forEach { evidence ->
            refuses { value.copy(passageAttempts = listOf(evidence)).validateCanonicalAyahs(catalog) }
        }
    }

    @Test fun typedLinkJourneyPreservesDirectionAndCannotMixWithLegacyPerAyahProof() {
        val linked = passage().copy(kind = "PREVIOUS_TO_CURRENT", startAyah = 1, endAyah = 2, anchorAyah = 2)
        val value = completedJourney(snapshot().copy(passageAttempts = listOf(linked)), "LINK", listOf(AyahKey(1, 2)))
        value.validateCanonicalAyahs(catalog)
        refuses { value.copy(passageAttempts = listOf(linked.copy(kind = "CURRENT_TO_NEXT", anchorAyah = 1)))
            .validateCanonicalAyahs(catalog) }
        val legacyAttempt = BackupAttempt("old-single", child, 1, 2, true, true, true, 100, stamp())
        refuses { value.copy(attempts = listOf(legacyAttempt), journeyItems = value.journeyItems.map {
            it.copy(evidenceEventIds = listOf("passage-1", "old-single")) }).validate() }
        refuses { completedJourney(snapshot(), "RECALL", listOf(AyahKey(1, 1))).validate() }
    }

    @Test fun alreadyCompletedLegacyLinkHistoryRemainsPortableWithoutReclassification() {
        val legacyAttempt = BackupAttempt("legacy-link", child, 1, 2, true, true, true, 100, stamp())
        val value = completedJourney(legacy(2).copy(attempts = listOf(legacyAttempt)), "LINK", listOf(AyahKey(1, 2)), "legacy-link")
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
        val upgraded = FamilySnapshotMerger.merge(snapshot(), value)
        assertEquals(listOf("legacy-link"), upgraded.journeyItems.single().evidenceEventIds)
        assertEquals(listOf(passage()), upgraded.passageAttempts)
    }

    @Test fun v3TruncationHugeAppendedCountUnknownKindAndTrailingDataFailClosed() {
        val value = snapshot().copy(passageAttempts = emptyList())
        val bytes = FamilySnapshotCodec.encode(value)
        refuses { FamilySnapshotCodec.decode(bytes.copyOf(bytes.size - 1)) }
        refuses { FamilySnapshotCodec.decode(bytes + byteArrayOf(0)) }
        refuses { FamilySnapshotCodec.decode(bytes.copyOf().also { ByteBuffer.wrap(it).putInt(it.size - 4, Int.MAX_VALUE) }) }
        refuses { snapshot().copy(passageAttempts = listOf(passage().copy(kind = "CONNECTED"))).validate() }
    }

    private fun completedJourney(value: FamilySnapshot, kind: String, ayahs: List<AyahKey>, event: String = "passage-1") =
        value.copy(journeys = listOf(BackupJourney(child, "1970-01-01", "MORNING", "UTC", 50, false, 1, 1, 100, stamp())),
            journeyItems = listOf(BackupJourneyItem(child, "1970-01-01", "MORNING", 0, kind, ayahs,
                "COMPLETED", null, null, 100, listOf(event), stamp())))
}

package com.qurangarden.core.sync

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.quran.SurahInfo
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class SnapshotV2CompatibilityTest {
    private val family = "00000000-0000-4000-8000-000000000001"
    private val device = "00000000-0000-4000-8000-000000000002"
    private val child = "00000000-0000-4000-8000-000000000003"
    private val sibling = "00000000-0000-4000-8000-000000000004"
    private fun stamp(time: Long = 100, counter: Long = 2) = SyncStamp(counter, device, time)
    private fun settings(id: String = child) = BackupChildSettings(id, "en", "seedling", stamp())
    private fun plan(id: String = child) = BackupMemorizationPlan(id, 1, 1, 7, 31, 127, 12, 1, stamp())
    private fun snapshot(id: String = child) = FamilySnapshot(schemaVersion = 2,
        familyId = family, deviceId = device, sequence = 10, createdAtMillis = 100,
        children = listOf(BackupChild(id, "طفل تجريبي", "AGES_7_TO_9", 10, 3, stamp())),
        progress = emptyList(), attempts = emptyList(), sessions = emptyList(), unlocks = emptyList(),
        childSettings = listOf(settings(id)), memorizationPlans = listOf(plan(id)))
    private fun legacy(value: FamilySnapshot = snapshot()) = value.copy(schemaVersion = 1,
        childSettings = emptyList(), memorizationPlans = emptyList())
    private inline fun refuses(block: () -> Any?) {
        try { block(); fail("Invalid versioned family payload must be refused.") }
        catch (_: IllegalArgumentException) { }
        catch (_: java.io.EOFException) { }
    }

    @Test fun bothV2CodecsPreserveAllNewFieldsWithoutAddingProgress() {
        val original = snapshot()
        assertEquals(original, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(original)))
        val phrase = "synthetic v2 compatibility phrase".toCharArray()
        try {
            val encrypted = EncryptedFamilyBackup.encrypt(original, phrase)
            assertEquals(original, EncryptedFamilyBackup.decrypt(encrypted, phrase))
        } finally { phrase.fill('\u0000') }
        assertTrue(original.progress.isEmpty()); assertTrue(original.attempts.isEmpty())
        assertTrue(original.unlocks.isEmpty())
    }

    @Test fun nullablePreferencesAndReviewOnlyPlanRetainTheirMeaningAcrossTheWire() {
        val original = snapshot().copy(
            childSettings = listOf(settings().copy(uiLanguageTag = null, avatarRef = null)),
            memorizationPlans = listOf(plan().copy(memorizationDaysMask = 0, weeklyTargetAyahs = null)))
        assertEquals(original, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(original)))
        assertEquals(1, original.childSettings.size)
        assertTrue(original.tombstones.isEmpty())
    }

    @Test fun originalDeletionOrdinalsStayFixedAndNewKindsOnlyAppend() {
        val legacyNames = listOf("CHILD", "PROGRESS", "ATTEMPT", "SESSION", "UNLOCK", "JOURNEY",
            "JOURNEY_ITEM", "HABIT", "COMPANION")
        assertEquals(legacyNames, SyncRecordKind.entries.take(9).map { it.name })
        assertEquals(9, SyncRecordKind.CHILD_SETTINGS.ordinal)
        assertEquals(10, SyncRecordKind.MEMORIZATION_PLAN.ordinal)
    }

    @Test fun olderAndNewerV1MetadataCannotEraseV2PreferencesOrPlans() {
        val local = snapshot()
        val old = legacy()
        val newest = old.copy(children = old.children.map {
            it.copy(name = "اسم أحدث", dailyAyahs = 5, stamp = stamp(200, 9))
        })
        listOf(old, newest).forEach { incoming ->
            val merged = FamilySnapshotMerger.merge(local, incoming)
            val reversed = FamilySnapshotMerger.merge(incoming, local)
            assertEquals(2, merged.schemaVersion); assertEquals(2, reversed.schemaVersion)
            assertEquals(local.childSettings, merged.childSettings)
            assertEquals(local.memorizationPlans, merged.memorizationPlans)
            assertEquals(merged.childSettings, reversed.childSettings)
            assertEquals(merged.memorizationPlans, reversed.memorizationPlans)
        }
        assertEquals("اسم أحدث", FamilySnapshotMerger.merge(local, newest).children.single().name)
    }

    @Test fun V1ChildWithoutNewFieldsUsesFallbackWhileItsConfiguredSiblingSurvives() {
        val local = snapshot()
        val incoming = legacy(snapshot(sibling))
        val merged = FamilySnapshotMerger.merge(local, incoming)
        assertEquals(setOf(child, sibling), merged.children.map { it.id }.toSet())
        assertEquals(local.childSettings, merged.childSettings)
        assertEquals(local.memorizationPlans, merged.memorizationPlans)
    }

    @Test fun twoV1SnapshotsRemainV1AndDoNotInventDefaultRecords() {
        val original = legacy()
        assertEquals(original, FamilySnapshotMerger.merge(original, original))
        assertEquals(1, FamilySnapshotMerger.merge(original, legacy(snapshot(sibling))).schemaVersion)
        assertTrue(original.childSettings.isEmpty()); assertTrue(original.memorizationPlans.isEmpty())
    }

    @Test fun missingV2ListsAreNotExplicitDeletionAndRepeatedMergeIsIdempotent() {
        val local = snapshot()
        val empty = local.copy(childSettings = emptyList(), memorizationPlans = emptyList())
        assertEquals(local, FamilySnapshotMerger.merge(local, empty))
        assertEquals(local, FamilySnapshotMerger.merge(empty, local))
        assertEquals(local, FamilySnapshotMerger.merge(local, local))
    }

    @Test fun independentRecordsUseTimestampOrderingAndDeterministicTies() {
        val a = snapshot()
        val b = a.copy(childSettings = listOf(settings().copy(uiLanguageTag = "ar", stamp = stamp(200, 3))),
            memorizationPlans = listOf(plan().copy(weeklyTargetAyahs = 13, stamp = stamp(90, 9))))
        val forward = FamilySnapshotMerger.merge(a, b)
        val reversed = FamilySnapshotMerger.merge(b, a)
        assertEquals(b.childSettings, forward.childSettings)
        assertEquals(a.memorizationPlans, forward.memorizationPlans)
        assertEquals(forward, reversed)
        val tied = a.copy(childSettings = listOf(settings().copy(avatarRef = "tree", stamp = stamp(100, 3))))
        assertEquals(tied.childSettings, FamilySnapshotMerger.merge(a, tied).childSettings)
        assertEquals(tied.childSettings, FamilySnapshotMerger.merge(tied, a).childSettings)
    }

    @Test fun sameRevisionWithDifferentSettingsOrPlanAbortsInsteadOfChoosingArbitrarily() {
        val original = snapshot()
        refuses { FamilySnapshotMerger.merge(original,
            original.copy(childSettings = listOf(settings().copy(avatarRef = "leaf")))) }
        refuses { FamilySnapshotMerger.merge(original,
            original.copy(memorizationPlans = listOf(plan().copy(weeklyTargetAyahs = 13)))) }
    }

    @Test fun explicitRecordTombstonesWinOldWritesButPermitNewerExplicitReplacement() {
        val original = snapshot()
        val deletion = listOf(
            SyncTombstone(SyncRecordKind.CHILD_SETTINGS, child, child, stamp(200, 5)),
            SyncTombstone(SyncRecordKind.MEMORIZATION_PLAN, child, child, stamp(200, 5)))
        val cleared = original.copy(childSettings = emptyList(), memorizationPlans = emptyList(), tombstones = deletion)
        val merged = FamilySnapshotMerger.merge(cleared, original)
        assertTrue(merged.childSettings.isEmpty()); assertTrue(merged.memorizationPlans.isEmpty())
        val replacement = original.copy(childSettings = listOf(settings().copy(avatarRef = "flower", stamp = stamp(300, 9))),
            memorizationPlans = listOf(plan().copy(startAyah = 2, stamp = stamp(300, 9))))
        val restored = FamilySnapshotMerger.merge(cleared, replacement)
        assertEquals(replacement.childSettings, restored.childSettings)
        assertEquals(replacement.memorizationPlans, restored.memorizationPlans)
        assertEquals(deletion, restored.tombstones)
    }

    @Test fun permanentChildTombstoneFiltersEvenNewerSettingsAndPlan() {
        val original = snapshot()
        val cleared = original.copy(children = emptyList(), childSettings = emptyList(), memorizationPlans = emptyList(),
            tombstones = listOf(SyncTombstone(SyncRecordKind.CHILD, child, child, stamp(200, 5))))
        val newer = original.copy(children = original.children.map { it.copy(stamp = stamp(300, 9)) },
            childSettings = listOf(settings().copy(stamp = stamp(300, 9))),
            memorizationPlans = listOf(plan().copy(stamp = stamp(300, 9))))
        val merged = FamilySnapshotMerger.merge(cleared, newer)
        assertTrue(merged.children.isEmpty()); assertTrue(merged.childSettings.isEmpty())
        assertTrue(merged.memorizationPlans.isEmpty())
    }

    @Test fun versionOneRejectsNewRecordsAndNewDeletionKindsInsteadOfDroppingThem() {
        refuses { snapshot().copy(schemaVersion = 1).validate() }
        listOf(SyncRecordKind.CHILD_SETTINGS, SyncRecordKind.MEMORIZATION_PLAN).forEach { kind ->
            refuses { legacy().copy(tombstones = listOf(SyncTombstone(kind, child, child, stamp()))).validate() }
        }
        refuses { snapshot().copy(schemaVersion = FamilySnapshot.CURRENT_SCHEMA_VERSION + 1).validate() }
    }

    @Test fun newRecordsRequireCanonicalOwnedUniqueChildKeysAndScopedDeletionKeys() {
        val original = snapshot()
        refuses { original.copy(childSettings = listOf(settings().copy(stamp = stamp(9)))).validate() }
        refuses { original.copy(memorizationPlans = listOf(plan().copy(stamp = stamp(9)))).validate() }
        refuses { original.copy(childSettings = listOf(settings(sibling))).validate() }
        refuses { original.copy(memorizationPlans = listOf(plan(sibling))).validate() }
        refuses { original.copy(childSettings = listOf(settings(), settings())).validate() }
        refuses { original.copy(memorizationPlans = listOf(plan(), plan())).validate() }
        refuses { original.copy(tombstones = listOf(SyncTombstone(SyncRecordKind.CHILD_SETTINGS,
            child, "$child:other", stamp()))).validate() }
        refuses { original.copy(tombstones = listOf(SyncTombstone(SyncRecordKind.MEMORIZATION_PLAN,
            child, "$child:other", stamp()))).validate() }
    }

    @Test fun rawBackupStringsCannotIntroduceUnknownLanguageOrExternalAvatar() {
        listOf("AR", "fr", "", "ar\n").forEach { invalid ->
            refuses { snapshot().copy(childSettings = listOf(settings().copy(uiLanguageTag = invalid))).validate() }
        }
        listOf("", "unknown", "file:///photo", "https://example.invalid/photo").forEach { invalid ->
            refuses { snapshot().copy(childSettings = listOf(settings().copy(avatarRef = invalid))).validate() }
        }
        listOf("seedling", "leaf", "flower", "tree").forEach { allowed ->
            snapshot().copy(childSettings = listOf(settings().copy(avatarRef = allowed))).validate()
        }
    }

    @Test fun rawBackupPlanRequiresSupportedBoundsMasksTargetsAndRules() {
        val invalid = listOf(plan().copy(surah = 115), plan().copy(startAyah = 0),
            plan().copy(startAyah = 8, endAyah = 7), plan().copy(memorizationDaysMask = -1),
            plan().copy(reviewDaysMask = 128), plan().copy(weeklyTargetAyahs = 0),
            plan().copy(weeklyTargetAyahs = 71), plan().copy(planAlgorithmVersion = 2))
        invalid.forEach { record -> refuses { snapshot().copy(memorizationPlans = listOf(record)).validate() } }
    }

    @Test fun canonicalValidationRejectsActualSurahOverflowBeforeAnyRangeAllocation() {
        // Synthetic bounded parser fixture only; app restore tests use the original packaged Quran.
        val catalog = QuranCatalog(listOf(SurahInfo(1, "fixture", "fixture", 7)),
            (1..7).map { QuranVerse(AyahKey(1, it), "test fixture") })
        snapshot().validateCanonicalAyahs(catalog)
        refuses { snapshot().copy(memorizationPlans = listOf(plan().copy(endAyah = 8)))
            .validateCanonicalAyahs(catalog) }
        refuses { snapshot().copy(memorizationPlans = listOf(plan().copy(endAyah = Int.MAX_VALUE)))
            .validateCanonicalAyahs(catalog) }
    }

    @Test fun newRevisionsParticipateInSequenceAndBoundedRecordChecks() {
        refuses { snapshot().copy(childSettings = listOf(settings().copy(stamp = stamp(100, 11)))).validate() }
        refuses { snapshot().copy(memorizationPlans = listOf(plan().copy(stamp = stamp(100, 11)))).validate() }
        refuses { snapshot().copy(childSettings = List(FamilySnapshot.MAX_CHILDREN + 1) { settings() }).validate() }
        refuses { snapshot().copy(memorizationPlans = List(FamilySnapshot.MAX_CHILDREN + 1) { plan() }).validate() }
        assertTrue(snapshot().allStamps().contains(settings().stamp))
        assertEquals(3, snapshot().allStamps().size)
    }

    @Test fun appendedRecordCountsAndIncompleteOrUnknownV2PayloadsFailClosed() {
        val empty = snapshot().copy(childSettings = emptyList(), memorizationPlans = emptyList())
        val bytes = FamilySnapshotCodec.encode(empty)
        // The two V2-only empty list counts are the last eight bytes, absent from V1.
        listOf(bytes.size - 8, bytes.size - 4).forEach { offset ->
            val mutated = bytes.copyOf()
            ByteBuffer.wrap(mutated).putInt(offset, Int.MAX_VALUE)
            refuses { FamilySnapshotCodec.decode(mutated) }
        }
        refuses { FamilySnapshotCodec.decode(bytes.copyOf(bytes.size - 1)) }
        refuses { FamilySnapshotCodec.decode(bytes + byteArrayOf(1)) }
        refuses { FamilySnapshotCodec.decode(bytes.copyOf().also { it[7] = 4 }) }
    }
}

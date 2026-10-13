package com.qurangarden.core.sync

import com.qurangarden.core.learning.*
import com.qurangarden.core.model.*
import com.qurangarden.core.quran.*
import java.nio.ByteBuffer
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class SnapshotV3ExerciseTest {
    private val family = "00000000-0000-4000-8000-000000000001"
    private val device = "00000000-0000-4000-8000-000000000002"
    private val child = "00000000-0000-4000-8000-000000000003"
    private val sibling = "00000000-0000-4000-8000-000000000004"
    private val at = Instant.ofEpochMilli(100)
    private val catalog = QuranCatalog(listOf(SurahInfo(1, "Secular fixture", "Secular fixture", 7)),
        (1..7).map { QuranVerse(AyahKey(1, it), "River station label $it") })
    private fun stamp(time: Long = 100, counter: Long = 2) = SyncStamp(counter, device, time)
    private fun result(kind: LearningExerciseKind = LearningExerciseKind.NEXT_AYAH,
        correct: Boolean = true, assisted: Boolean = false): LearningExerciseResult {
        val target = LearningExerciseTarget(ChildId.parse(child), UUID.nameUUIDFromBytes(kind.name.toByteArray()),
            kind, AyahKey(1, 1), if (kind == LearningExerciseKind.ARRANGE_AYAHS) 3 else 1)
        var state = (LearningExercises.prepare(target, catalog, AgeBand.AGES_7_TO_9) as LearningExercisePreparation.Ready).session
        fun act(action: LearningExerciseAction) { state = state.dispatch(target.childId, target.exerciseId, action) }
        if (assisted) { act(LearningExerciseAction.ShowHelp); act(LearningExerciseAction.HideHelp) }
        when (kind) {
            LearningExerciseKind.PROGRESSIVE_HIDE -> {
                while (state.hiddenWordCount < state.challenge.words.size) act(LearningExerciseAction.HideMoreWords)
                act(LearningExerciseAction.SelfAssess(correct, at))
            }
            LearningExerciseKind.ARRANGE_AYAHS -> {
                (if (correct) state.challenge.correctOrder else state.challenge.correctOrder.reversed())
                    .forEach { act(LearningExerciseAction.AppendAyah(it)) }
                act(LearningExerciseAction.Submit(at))
            }
            else -> {
                if (kind == LearningExerciseKind.AUDIO_MATCH) act(LearningExerciseAction.RequestAudio)
                val choice = state.challenge.choices.first { (it.id == state.challenge.correctChoiceId) == correct }
                act(LearningExerciseAction.SelectChoice(choice.id)); act(LearningExerciseAction.Submit(at))
            }
        }
        return checkNotNull(state.result)
    }
    private fun snapshot(records: List<BackupExerciseAttempt> = listOf(result().backup(stamp()))) =
        FamilySnapshot(schemaVersion = 3, familyId = family, deviceId = device, sequence = 10, createdAtMillis = 100,
            children = listOf(BackupChild(child, "Fixture child", "AGES_7_TO_9", 10, 3, stamp())),
            progress = emptyList(), attempts = emptyList(), sessions = emptyList(), unlocks = emptyList(),
            exerciseAttempts = records)
    private fun legacy(version: Int) = snapshot(emptyList()).copy(schemaVersion = version)
    private fun refuses(block: () -> Any?) = assertThrows(IllegalArgumentException::class.java) { block() }

    @Test fun allFivePracticeKindsRoundTripWithHonestHelpSelfAssessmentAudioAndWrongAnswers() {
        LearningExerciseKind.entries.forEach { kind ->
            val original = result(kind, correct = false, assisted = true)
            val record = original.backup(stamp()).validateAgainst(catalog)
            assertEquals(original, record.domainResult())
            assertEquals(original.hashCode(), record.domainResult().hashCode())
            val value = snapshot(listOf(record)).validateCanonicalAyahs(catalog)
            assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
            assertEquals(kind == LearningExerciseKind.PROGRESSIVE_HIDE, record.selfReported)
            assertEquals(kind == LearningExerciseKind.AUDIO_MATCH, record.audioRequested)
            assertTrue(record.assisted); assertTrue(value.progress.isEmpty()); assertTrue(value.unlocks.isEmpty())
        }
    }

    @Test fun practiceEvidenceIsAuthenticatedWithoutBecomingRecitationOrIndividualAyahMastery() {
        val value = snapshot()
        val phrase = "Fixture portable practice phrase".toCharArray()
        try { assertEquals(value, EncryptedFamilyBackup.decrypt(EncryptedFamilyBackup.encrypt(value, phrase), phrase)) }
        finally { phrase.fill('\u0000') }
        assertTrue(value.attempts.isEmpty()); assertTrue(value.progress.isEmpty()); assertTrue(value.passageAttempts.isEmpty())
    }

    @Test fun v1AndV2ImportsPreservePracticeAndRepeatedMergeIsIdempotent() {
        val local = snapshot()
        listOf(1, 2).forEach { version ->
            assertEquals(local, FamilySnapshotMerger.merge(local, legacy(version)))
            assertEquals(local.exerciseAttempts, FamilySnapshotMerger.merge(legacy(version), local).exerciseAttempts)
        }
        assertEquals(local, FamilySnapshotMerger.merge(local, local))
        assertEquals(12, SyncRecordKind.EXERCISE_ATTEMPT.ordinal)
        listOf(1, 2).forEach { version ->
            refuses { local.copy(schemaVersion = version).validate() }
            refuses { legacy(version).copy(tombstones = listOf(SyncTombstone(SyncRecordKind.EXERCISE_ATTEMPT,
                child, local.exerciseAttempts.single().exerciseId, stamp()))).validate() }
        }
    }

    @Test fun canonicalAnswerReferencesAndScoresCannotBeChangedAndNewStampsDoNotChangeImmutableEvidence() {
        val local = snapshot()
        val record = local.exerciseAttempts.single()
        refuses { local.copy(exerciseAttempts = listOf(record.copy(selectedChoiceId = "ayah-1-7")))
            .validateCanonicalAyahs(catalog) }
        refuses { local.copy(exerciseAttempts = listOf(record.copy(correctItems = 0)))
            .validateCanonicalAyahs(catalog) }
        refuses { local.copy(exerciseAttempts = listOf(record.copy(endAyah = Int.MAX_VALUE))).validate() }
        refuses { local.copy(exerciseAttempts = listOf(record.copy(sessionId = UUID.randomUUID().toString()))).validate() }
        refuses { FamilySnapshotMerger.merge(local, local.copy(exerciseAttempts = listOf(record.copy(assisted = true)))) }
        val newer = local.copy(exerciseAttempts = listOf(record.copy(stamp = stamp(200, 5))))
        assertEquals(newer.exerciseAttempts, FamilySnapshotMerger.merge(local, newer).exerciseAttempts)
    }

    @Test fun owningChildSequenceCreationTimeDuplicateAndScoreBoundsFailBeforeRestore() {
        val record = snapshot().exerciseAttempts.single()
        refuses { snapshot(listOf(record.copy(childId = sibling))).validate() }
        refuses { snapshot(listOf(record.copy(occurredAtMillis = 9))).validate() }
        refuses { snapshot(listOf(record.copy(stamp = stamp(99)))).validate() }
        refuses { snapshot(listOf(record.copy(stamp = stamp(counter = 11)))).validate() }
        refuses { snapshot(listOf(record, record)).validate() }
        refuses { snapshot(listOf(record.copy(correctItems = -1))).validate() }
        refuses { snapshot(listOf(record.copy(totalItems = 6))).validate() }
        refuses { snapshot(listOf(record.copy(selfReported = true))).validate() }
        refuses { snapshot(listOf(record.copy(audioRequested = true))).validate() }
    }

    @Test fun crossKindIdentityRemainsReservedInLiveAndDeletedHistory() {
        val local = snapshot()
        val id = local.exerciseAttempts.single().exerciseId
        val old = legacy(2).copy(attempts = listOf(BackupAttempt(id, child, 1, 1, true, true, true, 100, stamp())))
        refuses { FamilySnapshotMerger.merge(local, old) }
        val passage = snapshot(emptyList()).copy(passageAttempts = listOf(BackupPassageAttempt(id, child,
            "CONTINUOUS", 1, 1, 2, 2, true, true, false, true, true, 100, stamp())))
        refuses { FamilySnapshotMerger.merge(passage, local) }
        val deleted = snapshot(emptyList()).copy(tombstones = listOf(SyncTombstone(SyncRecordKind.EXERCISE_ATTEMPT,
            child, id, stamp(200, 5))))
        refuses { FamilySnapshotMerger.merge(deleted, old) }
        refuses { FamilySnapshotMerger.merge(deleted, passage) }
        assertTrue(FamilySnapshotMerger.merge(deleted, local).exerciseAttempts.isEmpty())
        val future = local.copy(exerciseAttempts = local.exerciseAttempts.map { it.copy(stamp = stamp(300, 9)) })
        assertTrue(FamilySnapshotMerger.merge(deleted, future).exerciseAttempts.isEmpty())
    }

    @Test fun legacyChildOnlyDeletionPreservesAllKnownEvidenceIdsAndCannotResurrectPractice() {
        val record = snapshot().exerciseAttempts.single()
        val local = snapshot().copy(attempts = listOf(BackupAttempt("known-legacy", child, 1, 1,
            true, true, true, 100, stamp())))
        val deleted = legacy(1).copy(children = emptyList(), tombstones = listOf(
            SyncTombstone(SyncRecordKind.CHILD, child, child, stamp(200, 5))))
        val merged = FamilySnapshotMerger.merge(local, deleted)
        assertTrue(merged.children.isEmpty()); assertTrue(merged.exerciseAttempts.isEmpty())
        assertTrue(merged.attempts.isEmpty())
        assertTrue(merged.tombstones.any { it.kind == SyncRecordKind.EXERCISE_ATTEMPT && it.recordKey == record.exerciseId })
        assertTrue(merged.tombstones.any { it.kind == SyncRecordKind.ATTEMPT && it.recordKey == "known-legacy" })
        val reused = snapshot(emptyList()).copy(children = listOf(BackupChild(sibling, "Sibling", "AGES_7_TO_9", 10, 3, stamp())),
            passageAttempts = listOf(BackupPassageAttempt("known-legacy", sibling, "CONTINUOUS", 1, 1, 2, 2,
                true, true, false, true, true, 100, stamp())))
        refuses { FamilySnapshotMerger.merge(merged, reused) }
        assertEquals(merged, FamilySnapshotMerger.merge(merged, local))
    }

    @Test fun v3ExerciseCountIsBoundedBeforeAllocationAndTruncationOrTrailingDataFailClosed() {
        val bytes = FamilySnapshotCodec.encode(snapshot(emptyList()))
        listOf(-1, FamilySnapshot.MAX_EXERCISE_ATTEMPTS + 1, Int.MAX_VALUE).forEach { count ->
            refuses { FamilySnapshotCodec.decode(bytes.copyOf().also { ByteBuffer.wrap(it).putInt(it.size - 4, count) }) }
        }
        refuses { FamilySnapshotCodec.decode(bytes + byteArrayOf(1)) }
        assertThrows(java.io.EOFException::class.java) { FamilySnapshotCodec.decode(bytes.copyOf(bytes.size - 1)) }
        val record = result().backup(stamp())
        refuses { snapshot(List(FamilySnapshot.MAX_EXERCISE_ATTEMPTS + 1) { record }).validate() }
    }

    @Test fun restoredPracticeHasValueEqualityAndDefensivelyCopiesOrderingAndRejectsSubMilliseconds() {
        val original = result(LearningExerciseKind.ARRANGE_AYAHS)
        val mutable = original.orderedAyahs.toMutableList()
        val restored = LearningExerciseResult.restore(original.target, original.correctItems, original.totalItems,
            original.assisted, original.selfReported, original.audioRequested, null, mutable, original.occurredAt)
        mutable.clear()
        assertEquals(original, restored); assertEquals(original.hashCode(), restored.hashCode())
        assertThrows(UnsupportedOperationException::class.java) { (restored.orderedAyahs as MutableList<*>).clear() }
        refuses { LearningExerciseResult.restore(original.target, original.correctItems, original.totalItems,
            false, false, false, null, original.orderedAyahs, at.plusNanos(1)) }
    }

    @Test fun exhaustedPortableMutationClocksAreRejectedBeforeAnyRestore() {
        val local = snapshot()
        refuses { local.copy(sequence = Long.MAX_VALUE).validate() }
        refuses { local.copy(sequence = FamilySnapshot.MAX_MUTATION_SEQUENCE + 1).validate() }
        refuses { local.copy(sequence = FamilySnapshot.MAX_MUTATION_SEQUENCE).validate() }
        refuses { local.copy(sequence = FamilySnapshot.MAX_PORTABLE_SEQUENCE,
            exerciseAttempts = local.exerciseAttempts.map { it.copy(stamp = stamp(counter = Long.MAX_VALUE)) }).validate() }
        local.copy(sequence = FamilySnapshot.MAX_PORTABLE_SEQUENCE).validate()
    }

    @Test fun erasedLegacyIndividualAyahIdentityCannotMoveToAnotherChildOrReturnWithANewerPayload() {
        val local = legacy(2).copy(attempts = listOf(BackupAttempt("reserved-single", child, 1, 1,
            true, true, true, 100, stamp())))
        val deleted = legacy(2).copy(tombstones = listOf(SyncTombstone(SyncRecordKind.ATTEMPT,
            child, "reserved-single", stamp(200, 5))))
        val newer = local.copy(attempts = local.attempts.map { it.copy(occurredAtMillis = 300, stamp = stamp(300, 9)) })
        assertTrue(FamilySnapshotMerger.merge(deleted, newer).attempts.isEmpty())
        refuses { newer.copy(tombstones = deleted.tombstones).validate() }
        val reassigned = local.copy(children = listOf(BackupChild(sibling, "Sibling", "AGES_7_TO_9", 10, 3, stamp())),
            attempts = local.attempts.map { it.copy(childId = sibling) })
        refuses { FamilySnapshotMerger.merge(deleted, reassigned) }
    }
}

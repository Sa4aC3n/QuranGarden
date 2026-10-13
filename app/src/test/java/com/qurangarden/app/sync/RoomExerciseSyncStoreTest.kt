package com.qurangarden.app.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.*
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.learning.*
import com.qurangarden.core.model.*
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.*
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RoomExerciseSyncStoreTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var catalog: QuranCatalog
    private lateinit var family: QuranGardenRepository
    private lateinit var exercises: ExerciseAttemptRepository
    private lateinit var store: RoomFamilySyncStore
    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = newDatabase(); family = QuranGardenRepository(database)
        exercises = ExerciseAttemptRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        store = RoomFamilySyncStore(database, catalog) { true }
    }
    @After fun close() { database.close() }
    private fun newDatabase() = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
        .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()

    @Test fun encryptedPracticeRoundTripRestoresAllFiveKindsWithStableUUIDAndNoLearningCredit() = runBlocking {
        val child = family.createChild("Fixture child", AgeBand.AGES_7_TO_9)
        LearningExerciseKind.entries.forEach { exercises.record(result(child.id, it), catalog) }
        val original = store.snapshot()
        val phrase = "Fixture protected practice backup".toCharArray()
        val restored = try { EncryptedFamilyBackup.decrypt(EncryptedFamilyBackup.encrypt(original, phrase), phrase) }
            finally { phrase.fill('\u0000') }
        val second = newDatabase()
        try {
            val destination = RoomFamilySyncStore(second, catalog) { true }
            destination.restore(restored, approvedForeignImport = true, adoptForeignFamily = true)
            assertEquals(original.exerciseAttempts.sortedBy { it.exerciseId },
                destination.snapshot().exerciseAttempts.sortedBy { it.exerciseId })
            assertEquals(original.children, destination.snapshot().children)
            destination.restore(restored)
            assertEquals(5, second.exerciseAttemptDao().count())
            assertEquals(0, second.dao().countAttempts(child.id))
            assertTrue(QuranGardenRepository(second).getProgress(child.id).isEmpty())
            assertTrue(QuranGardenRepository(second).unlocks(child.id).isEmpty())
            assertTrue(second.passageRecallDao().list(child.id).isEmpty())
        } finally { second.close() }
    }

    @Test fun legacyImportsKeepNewPracticeAndPassageRecordsAndNeverReplayMastery() = runBlocking {
        val child = family.createChild("Fixture child", AgeBand.AGES_7_TO_9)
        exercises.record(result(child.id, LearningExerciseKind.NEXT_AYAH), catalog)
        PassageRecallRepository(database).record(PassageRecallEvidence("typed-passage", ChildId.parse(child.id),
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 2, 2),
            true, true, false, true, true, Instant.ofEpochMilli(System.currentTimeMillis())), catalog)
        val original = store.snapshot()
        listOf(1, 2).forEach { version ->
            val legacy = original.copy(schemaVersion = version, rewardDefinitions = emptyList(), rewardGrants = emptyList(),
            rewardRedemptions = emptyList(), rewardDecisions = emptyList(), gardenCustomizations = emptyList(), exerciseAttempts = emptyList(), passageAttempts = emptyList())
            val bytes = FamilySnapshotCodec.encode(legacy)
            store.restore(FamilySnapshotCodec.decode(bytes))
            assertEquals(original.exerciseAttempts, store.snapshot().exerciseAttempts)
            assertEquals(original.passageAttempts, store.snapshot().passageAttempts)
        }
        assertTrue(family.getProgress(child.id).isEmpty())
    }

    @Test fun immutablePracticeConflictRollsBackOtherChildChangesIdentityAndTracking() = runBlocking {
        val child = family.createChild("Fixture child", AgeBand.AGES_7_TO_9)
        exercises.record(result(child.id, LearningExerciseKind.NEXT_AYAH), catalog)
        val before = store.snapshot()
        val incoming = before.copy(sequence = before.sequence + 1,
            children = before.children.map { it.copy(name = "Changed", stamp = SyncStamp(before.sequence + 1,
                before.deviceId, it.stamp.updatedAtMillis + 1)) },
            exerciseAttempts = before.exerciseAttempts.map { it.copy(assisted = !it.assisted) })
        rejects { store.restore(incoming) }
        val after = store.snapshot()
        assertEquals(before.children, after.children); assertEquals(before.exerciseAttempts, after.exerciseAttempts)
        assertEquals(before.sequence, after.sequence); assertFalse(database.syncDao().identity().suppressTracking)
    }

    @Test fun oldDeviceChildOnlyDeletionKeepsKnownSinglePassageAndExerciseIdsThroughSqlCascade() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        exercises.record(result(child.id, LearningExerciseKind.NEXT_AYAH), catalog)
        family.recordRecall(RecallEvidence("known-single", ProgressKey(ChildId.parse(child.id), AyahKey(1, 1)),
            true, true, true, Instant.ofEpochMilli(System.currentTimeMillis())))
        PassageRecallRepository(database).record(PassageRecallEvidence("known-passage", ChildId.parse(child.id),
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 2, 2),
            true, true, false, true, true, Instant.ofEpochMilli(System.currentTimeMillis())), catalog)
        val before = store.snapshot()
        val deleted = before.copy(schemaVersion = 1, rewardDefinitions = emptyList(), rewardGrants = emptyList(),
            rewardRedemptions = emptyList(), rewardDecisions = emptyList(), gardenCustomizations = emptyList(), sequence = before.sequence + 1, children = emptyList(),
            progress = emptyList(), attempts = emptyList(), exerciseAttempts = emptyList(), passageAttempts = emptyList(),
            tombstones = listOf(SyncTombstone(SyncRecordKind.CHILD, child.id, child.id,
                SyncStamp(before.sequence + 1, before.deviceId, before.createdAtMillis + 1))))
        store.restore(deleted)
        val after = store.snapshot()
        assertTrue(after.children.isEmpty()); assertTrue(after.exerciseAttempts.isEmpty()); assertTrue(after.attempts.isEmpty())
        assertTrue(after.tombstones.any { it.kind == SyncRecordKind.ATTEMPT && it.recordKey == "known-single" })
        assertTrue(after.tombstones.any { it.kind == SyncRecordKind.PASSAGE_ATTEMPT && it.recordKey == "known-passage" })
        assertTrue(after.tombstones.any { it.kind == SyncRecordKind.EXERCISE_ATTEMPT })
        val sibling = family.createChild("B", AgeBand.AGES_7_TO_9)
        rejects { PassageRecallRepository(database).record(PassageRecallEvidence("known-single", ChildId.parse(sibling.id),
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 2, 2),
            true, true, false, true, true, Instant.ofEpochMilli(System.currentTimeMillis())), catalog) }
        store.restore(before)
        assertEquals(listOf(sibling.id), store.snapshot().children.map { it.id })
    }

    @Test fun malformedImportedClockAndCanonicalScoresDoNotMutateAnyPracticeOrFamilyRow() = runBlocking {
        val child = family.createChild("Fixture child", AgeBand.AGES_7_TO_9)
        exercises.record(result(child.id, LearningExerciseKind.NEXT_AYAH), catalog)
        val before = store.snapshot()
        rejects { store.restore(before.copy(sequence = Long.MAX_VALUE)) }
        rejects { store.restore(before.copy(sequence = FamilySnapshot.MAX_MUTATION_SEQUENCE)) }
        rejects { store.restore(before.copy(exerciseAttempts = before.exerciseAttempts.map { it.copy(correctItems = 0) })) }
        assertEquals(before.children, store.snapshot().children)
        assertEquals(before.exerciseAttempts, store.snapshot().exerciseAttempts)
        assertEquals(before.sequence, store.snapshot().sequence)
    }

    @Test fun localMutationAtClockBoundAbortsBeforeOwnedRowAndRevisionChangesOrRealConversion() = runBlocking {
        val child = family.createChild("Fixture child", AgeBand.AGES_7_TO_9)
        val identity = database.syncDao().identity()
        identity.sequence = FamilySnapshot.MAX_MUTATION_SEQUENCE
        database.syncDao().upsertIdentity(identity)
        val revisions = database.syncDao().revisions().size
        try {
            exercises.record(result(child.id, LearningExerciseKind.NEXT_AYAH), catalog)
            fail("Exhausted local clock must abort before incrementing")
        } catch (_: android.database.sqlite.SQLiteConstraintException) { }
        assertEquals(0, database.exerciseAttemptDao().count())
        assertEquals(revisions, database.syncDao().revisions().size)
        assertEquals(FamilySnapshot.MAX_MUTATION_SEQUENCE, database.syncDao().identity().sequence)
        assertEquals("integer", database.openHelper.readableDatabase.query(
            "SELECT typeof(sequence) FROM sync_identity WHERE id=1").use { check(it.moveToFirst()); it.getString(0) })
    }

    private fun result(owner: String, kind: LearningExerciseKind): LearningExerciseResult {
        val target = LearningExerciseTarget(ChildId.parse(owner), UUID.nameUUIDFromBytes("$owner:$kind".toByteArray()),
            kind, AyahKey(1, 1), if (kind == LearningExerciseKind.ARRANGE_AYAHS) 3 else 1)
        var state = (LearningExercises.prepare(target, catalog, AgeBand.AGES_7_TO_9) as LearningExercisePreparation.Ready).session
        fun act(action: LearningExerciseAction) { state = state.dispatch(target.childId, target.exerciseId, action) }
        val at = Instant.ofEpochMilli(System.currentTimeMillis())
        when (kind) {
            LearningExerciseKind.PROGRESSIVE_HIDE -> {
                while (state.hiddenWordCount < state.challenge.words.size) act(LearningExerciseAction.HideMoreWords)
                act(LearningExerciseAction.SelfAssess(false, at))
            }
            LearningExerciseKind.ARRANGE_AYAHS -> {
                state.challenge.correctOrder.reversed().forEach { act(LearningExerciseAction.AppendAyah(it)) }
                act(LearningExerciseAction.Submit(at))
            }
            else -> {
                if (kind == LearningExerciseKind.AUDIO_MATCH) act(LearningExerciseAction.RequestAudio)
                val choice = if (kind == LearningExerciseKind.NEXT_AYAH) state.challenge.choices.single { it.sourceAyah == AyahKey(1, 2) }
                    else state.challenge.choices.first()
                act(LearningExerciseAction.SelectChoice(choice.id)); act(LearningExerciseAction.Submit(at))
            }
        }
        return checkNotNull(state.result)
    }
    private suspend fun rejects(block: suspend () -> Any?) {
        try { block(); fail("Invalid restoration must fail closed") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}

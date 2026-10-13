package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.app.sync.SyncRevisionEntity
import com.qurangarden.core.learning.*
import com.qurangarden.core.model.*
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.*
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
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
class ExerciseAttemptRepositoryTest {
    private lateinit var database: QuranGardenDatabase
    private lateinit var catalog: QuranCatalog
    private lateinit var family: QuranGardenRepository
    private lateinit var exercises: ExerciseAttemptRepository
    private val at = Instant.parse("2026-10-12T09:00:00Z")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        family = QuranGardenRepository(database)
        exercises = ExerciseAttemptRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
    }
    @After fun cleanup() { database.close() }

    @Test fun practicePersistsOnceWithExactAnswerReferencesWithoutMasteryRecallPassageOrRewards() = runBlocking {
        val owner = child()
        val result = result(owner)
        assertTrue(exercises.record(result, catalog)); assertFalse(exercises.record(result, catalog))
        val record = exercises.list(owner).single()
        assertEquals(result, record.domainResult())
        assertEquals(result.selectedChoiceId, record.selectedChoiceId)
        assertTrue(record.assisted)
        assertTrue(family.getProgress(owner).isEmpty()); assertTrue(family.unlocks(owner).isEmpty())
        assertEquals(0, database.dao().countAttempts(owner))
        assertTrue(database.passageRecallDao().list(owner).isEmpty())
        assertEquals(1, database.syncDao().revisions().count { it.kind == "EXERCISE_ATTEMPT" })
    }

    @Test fun immutableExerciseIdentityRejectsChangedHelpScoreAndTime() = runBlocking {
        val owner = child()
        val original = result(owner)
        exercises.record(original, catalog)
        val record = original.backup(SyncStamp(0, UUID.randomUUID().toString(), at.toEpochMilli()))
        rejects { exercises.record(record.copy(assisted = false).domainResult(), catalog) }
        rejects { exercises.record(record.copy(occurredAtMillis = at.toEpochMilli() + 1).domainResult(), catalog) }
        rejects { exercises.record(record.copy(correctItems = 0).domainResult(), catalog) }
        assertEquals(original, exercises.list(owner).single().domainResult())
    }

    @Test fun practiceCanNeverReuseLiveOrDeletedIndividualAyahEvidence() = runBlocking {
        val owner = child()
        val result = result(owner)
        family.recordRecall(RecallEvidence(result.exerciseId, ProgressKey(ChildId.parse(owner), AyahKey(1, 1)),
            true, true, true, at))
        rejects { exercises.record(result, catalog) }
        database.dao().deleteChild(owner)
        val newOwner = child("Sibling")
        val next = result(newOwner)
        database.syncDao().upsertRevision(SyncRevisionEntity().also {
            it.kind = "ATTEMPT"; it.childId = owner; it.recordKey = next.exerciseId
            it.counter = 0; it.deviceId = database.syncDao().identity().deviceId
            it.updatedAtMillis = at.toEpochMilli(); it.deleted = true
        })
        rejects { exercises.record(next, catalog) }
        assertTrue(exercises.list(newOwner).isEmpty())
    }

    @Test fun practiceAndPassageIdentitiesCannotCrossKindsEvenAfterDeletion() = runBlocking {
        val owner = child()
        val result = result(owner)
        val passages = PassageRecallRepository(database)
        val proof = PassageRecallEvidence(result.exerciseId, ChildId.parse(owner),
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 2, 2),
            true, true, false, true, true, at)
        exercises.record(result, catalog)
        rejects { passages.record(proof, catalog) }
        rejects { family.recordRecall(RecallEvidence(result.exerciseId,
            ProgressKey(ChildId.parse(owner), AyahKey(1, 1)), true, true, true, at)) }
        database.openHelper.writableDatabase.execSQL("DELETE FROM exercise_attempts WHERE exerciseId = ?", arrayOf(result.exerciseId))
        rejects { exercises.record(result, catalog) }
        rejects { passages.record(proof, catalog) }
        rejects { family.recordRecall(RecallEvidence(result.exerciseId,
            ProgressKey(ChildId.parse(owner), AyahKey(1, 1)), true, true, true, at)) }
        assertTrue(database.syncDao().revisions().single { it.kind == "EXERCISE_ATTEMPT" }.deleted)
    }

    @Test fun deletedPassageIdentityCannotBeRepurposedForPractice() = runBlocking {
        val owner = child()
        val result = result(owner)
        PassageRecallRepository(database).record(PassageRecallEvidence(result.exerciseId, ChildId.parse(owner),
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 2, 2),
            true, true, false, true, true, at), catalog)
        rejects { exercises.record(result, catalog) }
        database.openHelper.writableDatabase.execSQL("DELETE FROM passage_attempts WHERE eventId = ?", arrayOf(result.exerciseId))
        rejects { exercises.record(result, catalog) }
        assertTrue(exercises.list(owner).isEmpty())
    }

    @Test fun staleForegroundGuardRollsBackPracticeAndRevisionIncludingIdenticalRetries() = runBlocking {
        val owner = child()
        val result = result(owner)
        val sequence = database.syncDao().identity().sequence
        var checks = 0
        rejects { exercises.record(result, catalog) { check(++checks == 1) { "Exercise scope changed" } } }
        assertEquals(2, checks); assertTrue(exercises.list(owner).isEmpty())
        assertEquals(sequence, database.syncDao().identity().sequence)
        assertTrue(database.syncDao().revisions().none { it.kind == "EXERCISE_ATTEMPT" })
        exercises.record(result, catalog)
        checks = 0
        rejects { exercises.record(result, catalog) { check(++checks == 1) { "Foreground expired" } } }
        assertEquals(result, exercises.list(owner).single().domainResult())
    }

    @Test fun coroutineCancellationAfterInsertRollsBackTheWholePracticeTransaction() = runBlocking {
        val owner = child()
        var checks = 0
        try {
            exercises.record(result(owner), catalog) { if (++checks == 2) throw CancellationException("Backgrounded") }
            fail("A canceled practice save must not commit")
        } catch (_: CancellationException) { }
        assertTrue(exercises.list(owner).isEmpty())
        assertTrue(database.syncDao().revisions().none { it.kind == "EXERCISE_ATTEMPT" })
    }

    @Test fun canonicalAnswerUnknownOwnerAndBeforeCreationAreRefusedBeforeInsert() = runBlocking {
        val owner = child()
        val record = result(owner).backup(SyncStamp(0, UUID.randomUUID().toString(), at.toEpochMilli()))
        rejects { exercises.record(record.copy(selectedChoiceId = "ayah-114-999").domainResult(), catalog) }
        rejects { exercises.record(record.copy(occurredAtMillis = at.minusSeconds(101).toEpochMilli()).domainResult(), catalog) }
        rejects { exercises.record(result(UUID.randomUUID().toString()), catalog) }
        assertTrue(exercises.list(owner).isEmpty())
    }

    @Test fun childDeletionCascadesPracticeAndKeepsSiblingEvidenceAndDeletedIdentity() = runBlocking {
        val a = child("A"); val b = child("B")
        val aResult = result(a); val bResult = result(b)
        exercises.record(aResult, catalog); exercises.record(bResult, catalog)
        family.deleteChild(a)
        assertNull(database.exerciseAttemptDao().get(aResult.exerciseId))
        assertEquals(bResult, exercises.list(b).single().domainResult())
        assertTrue(database.syncDao().revisions().single { it.recordKey == aResult.exerciseId }.deleted)
    }

    @Test fun practiceAndItsImmutableRevisionSurviveClosingAndReopeningTheDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "exercise-restart-${UUID.randomUUID()}.db"
        database.close()
        fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        try {
            database = open(); family = QuranGardenRepository(database); exercises = ExerciseAttemptRepository(database)
            val owner = child(); val original = result(owner)
            exercises.record(original, catalog)
            val before = exercises.list(owner)
            val sequence = database.syncDao().identity().sequence
            database.close(); database = open(); exercises = ExerciseAttemptRepository(database)
            assertEquals(before, exercises.list(owner))
            assertEquals(sequence, database.syncDao().identity().sequence)
            assertFalse(exercises.record(original, catalog))
        } finally { database.close(); context.deleteDatabase(name) }
    }

    @Test fun malformedStoredOrderingCannotCoerceStringsFractionsOrOversizedIntegers() {
        listOf("[[1,1.5]]", "[[\"1\",2]]", "[[4294967297,2]]", "[[1,2,3]]").forEach { serialized ->
            assertThrows(IllegalArgumentException::class.java) { readExerciseAyahs(serialized) }
        }
        assertEquals(listOf(AyahKey(1, 2)), readExerciseAyahs("[[1,2]]"))
    }

    @Test fun erasedLegacyIndividualAyahIdentityCannotBeReusedForANewChildOrResurrected() = runBlocking {
        val a = child("A"); val b = child("B")
        family.recordRecall(RecallEvidence("reserved-legacy", ProgressKey(ChildId.parse(a), AyahKey(1, 1)),
            true, true, true, at))
        family.deleteChild(a)
        rejects { family.recordRecall(RecallEvidence("reserved-legacy", ProgressKey(ChildId.parse(b), AyahKey(1, 1)),
            true, true, true, at.plusSeconds(1))) }
        assertEquals(0, database.dao().countAttempts(b)); assertTrue(family.getProgress(b).isEmpty())
    }

    private suspend fun child(name: String = "Seed"): String {
        val child = family.createChild(name, AgeBand.AGES_7_TO_9)
        database.dao().getChild(child.id)!!.also {
            it.createdAtMillis = at.minusSeconds(100).toEpochMilli(); it.updatedAtMillis = it.createdAtMillis
            database.dao().upsertChild(it)
        }
        return child.id
    }
    private fun result(owner: String): LearningExerciseResult {
        val target = LearningExerciseTarget(ChildId.parse(owner), UUID.nameUUIDFromBytes(owner.toByteArray()),
            LearningExerciseKind.NEXT_AYAH, AyahKey(1, 1))
        var state = (LearningExercises.prepare(target, catalog, AgeBand.AGES_7_TO_9) as LearningExercisePreparation.Ready).session
        fun act(action: LearningExerciseAction) { state = state.dispatch(target.childId, target.exerciseId, action) }
        act(LearningExerciseAction.ShowHelp); act(LearningExerciseAction.HideHelp)
        act(LearningExerciseAction.SelectChoice(state.challenge.choices.single { it.sourceAyah == AyahKey(1, 2) }.id))
        act(LearningExerciseAction.Submit(at))
        return checkNotNull(state.result)
    }
    private suspend fun rejects(block: suspend () -> Any?) {
        try { block(); fail("Invalid or stale practice save must fail closed") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}

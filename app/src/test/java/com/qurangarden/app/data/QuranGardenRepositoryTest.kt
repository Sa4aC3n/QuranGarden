package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.model.ProgressKey
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** These use generated Room adapters against native SQLite, not a map implementation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class QuranGardenRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var repository: QuranGardenRepository
    private val at = Instant.parse("2026-10-07T09:00:00Z")

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .allowMainThreadQueries().build()
        repository = QuranGardenRepository(database)
    }

    @After fun teardown() {
        repository.close()
        database.close()
    }

    @Test fun aliasesWithSameNameHaveSeparateIdentitiesAndPlans() = runBlocking {
        val a = repository.createChild("Sprout", AgeBand.AGES_4_TO_6, 2)
        val b = repository.createChild("Sprout", AgeBand.AGES_7_TO_9, 5)
        assertNotEquals(a.id, b.id)
        repository.savePlan(a.id, 4)
        assertEquals(4, repository.getChild(a.id)?.dailyAyahs)
        assertEquals(5, repository.getChild(b.id)?.dailyAyahs)
        assertEquals(2, repository.listChildren().size)
        assertEquals(repository.listChildren(), repository.children.value)
    }

    @Test fun revokedParentGrantCannotCreateOrLeaveAPartialProfile() = runBlocking {
        expectFailure {
            repository.createChild("Denied", AgeBand.AGES_7_TO_9, commitGuard = {
                throw ParentOperationRejectedException()
            })
        }
        var checks = 0
        expectFailure {
            repository.createChild("Rolled back", AgeBand.AGES_7_TO_9, commitGuard = {
                if (++checks == 2) throw ParentOperationRejectedException()
            })
        }
        assertEquals(2, checks)
        assertTrue(repository.listChildren().isEmpty())
        assertTrue(repository.children.value.isEmpty())
    }

    @Test fun revocationBeforePlanCommitPreservesThePriorDailyQuantity() = runBlocking {
        val child = repository.createChild("Plan", AgeBand.AGES_7_TO_9, 3)
        var checks = 0
        expectFailure {
            repository.savePlan(child.id, 8) {
                if (++checks == 2) throw ParentOperationRejectedException()
            }
        }
        assertEquals(2, checks)
        assertEquals(3, repository.getChild(child.id)?.dailyAyahs)
        assertEquals(3, repository.children.value.single().dailyAyahs)
    }

    @Test fun revocationBeforeDeleteCommitPreservesChildAndOwnedHistory() = runBlocking {
        val child = repository.createChild("Preserved", AgeBand.AGES_7_TO_9)
        val other = repository.createChild("Other", AgeBand.AGES_7_TO_9)
        repository.recordRecall(evidence(child.id, "owned-attempt"))
        repository.saveSession(child.id, session(child.id))
        var checks = 0
        expectFailure {
            repository.deleteChild(child.id) {
                if (++checks == 2) throw ParentOperationRejectedException()
            }
        }
        assertEquals(2, checks)
        assertNotNull(repository.getChild(child.id))
        assertNotNull(repository.getChild(other.id))
        assertEquals(1, database.dao().countAttempts(child.id))
        assertEquals(1, repository.getProgress(child.id).single().successfulRecallCount)
        assertEquals(session(child.id), repository.getSession(child.id))
    }

    @Test fun expiredVerificationRollsBackCompletionCreditAndSessionTogether() = runBlocking {
        val child = repository.createChild("Recall", AgeBand.AGES_7_TO_9)
        val ready = session(child.id).copy(step = "VERIFY", recallSuccess = true, linked = true)
        repository.saveSession(child.id, ready)
        var checks = 0
        expectFailure {
            repository.completeSession(child.id, ready.startedAtMillis, ready.startedAtMillis + 1_000) {
                if (++checks == 2) throw ParentOperationRejectedException()
            }
        }
        assertEquals(2, checks)
        assertEquals(ready, repository.getSession(child.id))
        assertEquals(0, database.dao().countAttempts(child.id))
        assertTrue(repository.getProgress(child.id).isEmpty())
        assertTrue(repository.unlocks(child.id).isEmpty())
    }

    @Test fun progressAndSessionsStayScopedAcrossChildren() = runBlocking {
        val a = repository.createChild("Seed A", AgeBand.AGES_4_TO_6)
        val b = repository.createChild("Seed B", AgeBand.AGES_4_TO_6)
        repository.recordRecall(evidence(a.id, "first-a"))
        repository.saveSession(a.id, session(a.id))
        repository.saveSession(b.id, session(b.id).copy(surah = 2, rangeStart = 2, rangeEnd = 3))
        assertEquals(1, repository.getProgress(a.id).single().successfulRecallCount)
        assertTrue(repository.getProgress(b.id).isEmpty())
        assertNull(repository.getProgress(b.id, 1, 1))
        assertEquals(1, repository.getSession(a.id)?.surah)
        assertEquals(2, repository.getSession(b.id)?.surah)
        expectFailure { repository.saveSession(a.id, session(b.id)) }
        assertEquals(1, repository.getSession(a.id)?.surah)
    }

    @Test fun sameEventIsDurablyIdempotentWithoutAnExtraRecall() = runBlocking {
        val a = repository.createChild("Seed", AgeBand.AGES_7_TO_9)
        val event = evidence(a.id, "stable-event-id")
        assertTrue(repository.recordRecall(event).applied)
        assertFalse(repository.recordRecall(event).applied)
        assertEquals(1, repository.getProgress(a.id).single().successfulRecallCount)
        assertEquals(1, database.dao().countAttempts(a.id))
    }

    @Test fun concurrentIdenticalEventsHaveOneCommittedEffect() = runBlocking {
        val a = repository.createChild("Concurrent seed", AgeBand.AGES_7_TO_9)
        val event = evidence(a.id, "concurrent-event")
        val outcomes = listOf(async { repository.recordRecall(event) },
            async { repository.recordRecall(event) }).awaitAll()
        assertEquals(1, outcomes.count { it.applied })
        assertEquals(1, repository.getProgress(a.id).single().successfulRecallCount)
        assertEquals(1, database.dao().countAttempts(a.id))
    }

    @Test fun reusedEventCannotChangeEvidenceOrCrossChildren() = runBlocking {
        val a = repository.createChild("A", AgeBand.AGES_7_TO_9)
        val b = repository.createChild("B", AgeBand.AGES_7_TO_9)
        val event = evidence(a.id, "one-owner")
        repository.recordRecall(event)
        expectFailure { repository.recordRecall(event.copy(recalledWithoutText = false)) }
        expectFailure { repository.recordRecall(evidence(b.id, "one-owner")) }
        assertTrue(repository.getProgress(b.id).isEmpty())
        assertEquals(0, database.dao().countAttempts(b.id))
        assertEquals(1, database.dao().countAttempts(a.id))
    }

    @Test fun invalidDomainTransitionRollsBackTheAttemptAndProgressTogether() = runBlocking {
        val a = repository.createChild("A", AgeBand.AGES_7_TO_9)
        repository.recordRecall(evidence(a.id, "newer"))
        expectFailure { repository.recordRecall(evidence(a.id, "older", at.minusSeconds(1))) }
        assertEquals(1, database.dao().countAttempts(a.id))
        assertEquals(1, repository.getProgress(a.id).single().successfulRecallCount)
        assertNull(database.dao().getAttempt(a.id, "older"))
    }

    @Test fun parentUnconfirmedAndFailureCannotUnlockTheGarden() = runBlocking {
        val a = repository.createChild("A", AgeBand.AGES_7_TO_9)
        repository.recordRecall(evidence(a.id, "unconfirmed").copy(parentConfirmed = false))
        assertEquals(MemorizationStatus.LEARNING, repository.getProgress(a.id).single().status)
        assertEquals(0, repository.getProgress(a.id).single().successfulRecallCount)
        repository.recordRecall(evidence(a.id, "failure").copy(recalledWithoutText = false))
        assertEquals(MemorizationStatus.NEEDS_REVIEW, repository.getProgress(a.id).single().status)
        assertEquals(1, repository.getProgress(a.id).single().recentFailureCount)
        assertTrue(repository.unlocks(a.id).isEmpty())
    }

    @Test fun gardenUnlockIsUniqueAndSurvivesLaterReviewFailure() = runBlocking {
        val a = repository.createChild("A", AgeBand.AGES_7_TO_9)
        makeStable(a.id)
        assertEquals(listOf("verified-ayahs-1"), repository.unlocks(a.id))
        val third = evidence(a.id, "third", at.plus(1, ChronoUnit.DAYS))
        assertFalse(repository.recordRecall(third).applied)
        assertEquals(1, database.dao().listUnlocks(a.id).size)
        repository.recordRecall(evidence(a.id, "later-failure", at.plus(2, ChronoUnit.DAYS))
            .copy(recalledWithoutText = false))
        assertEquals(MemorizationStatus.NEEDS_REVIEW, repository.getProgress(a.id).single().status)
        assertEquals(listOf("verified-ayahs-1"), repository.unlocks(a.id))
    }

    @Test fun deletingAChildCascadesOnlyItsOwnMutableData() = runBlocking {
        val a = repository.createChild("A", AgeBand.AGES_7_TO_9)
        val b = repository.createChild("B", AgeBand.AGES_7_TO_9)
        makeStable(a.id)
        repository.recordRecall(evidence(b.id, "b-attempt"))
        repository.saveSession(a.id, session(a.id))
        repository.saveSession(b.id, session(b.id))
        repository.deleteChild(a.id)
        assertNull(repository.getChild(a.id))
        assertTrue(repository.getProgress(a.id).isEmpty())
        assertEquals(0, database.dao().countAttempts(a.id))
        assertNull(repository.getSession(a.id))
        assertTrue(repository.unlocks(a.id).isEmpty())
        assertEquals(b.id, repository.listChildren().single().id)
        assertEquals(1, repository.getProgress(b.id).single().successfulRecallCount)
        assertEquals(1, database.dao().countAttempts(b.id))
        assertNotNull(repository.getSession(b.id))
        expectFailure { repository.recordRecall(evidence(a.id, "deleted")) }
    }

    @Test fun planAndProfileValidationDoesNotMutateExistingChildren() = runBlocking {
        val a = repository.createChild("A", AgeBand.AGES_7_TO_9, 3)
        expectFailure { repository.savePlan(a.id, 0) }
        expectFailure { repository.savePlan(a.id, 11) }
        expectFailure { repository.createChild(" ", AgeBand.AGES_7_TO_9) }
        assertEquals(3, repository.getChild(a.id)?.dailyAyahs)
        assertEquals(1, repository.listChildren().size)
    }

    @Test fun databaseReopenKeepsPlansSessionsProgressAndEventDeduplication() = runBlocking {
        val name = "quran-restart-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
            .allowMainThreadQueries().build()
        var durableDatabase = open()
        var durableRepository = QuranGardenRepository(durableDatabase)
        try {
            val a = durableRepository.createChild("Restart seed", AgeBand.AGES_10_TO_12, 2)
            val event = evidence(a.id, "survives-restart")
            durableRepository.recordRecall(event)
            durableRepository.saveSession(a.id, session(a.id))
            durableRepository.close()
            durableDatabase.close()
            durableDatabase = open()
            durableRepository = QuranGardenRepository(durableDatabase)
            assertEquals(a, durableRepository.listChildren().single())
            assertEquals(session(a.id), durableRepository.getSession(a.id))
            assertFalse(durableRepository.recordRecall(event).applied)
            assertEquals(1, durableRepository.getProgress(a.id).single().successfulRecallCount)
            assertEquals(1, durableDatabase.dao().countAttempts(a.id))
        } finally {
            durableRepository.close()
            durableDatabase.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun changedSessionIdentityCannotCompleteOrWriteAnyRecall() = runBlocking {
        val a = repository.createChild("Session seed", AgeBand.AGES_7_TO_9)
        val ready = session(a.id).copy(step = "VERIFY", recallSuccess = true, linked = true)
        repository.saveSession(a.id, ready)
        expectFailure {
            repository.completeSession(a.id, ready.startedAtMillis + 1, ready.startedAtMillis + 1_000)
        }
        assertEquals(ready, repository.getSession(a.id))
        assertTrue(repository.getProgress(a.id).isEmpty())
        assertEquals(0, database.dao().countAttempts(a.id))
        repository.saveSession(a.id, ready.copy(linked = false))
        expectFailure {
            repository.completeSession(a.id, ready.startedAtMillis, ready.startedAtMillis + 1_000)
        }
        assertEquals(0, database.dao().countAttempts(a.id))
    }

    @Test fun completionFailureKeepsVerificationSessionAndRollsBackItsEvent() = runBlocking {
        val a = repository.createChild("Rollback seed", AgeBand.AGES_7_TO_9)
        val ready = session(a.id).copy(step = "VERIFY", recallSuccess = true, linked = true)
        repository.saveSession(a.id, ready)
        repository.recordRecall(evidence(a.id, "newer-progress", at.plusSeconds(600)))
        expectFailure {
            repository.completeSession(a.id, ready.startedAtMillis, ready.startedAtMillis + 60_000)
        }
        assertEquals(ready, repository.getSession(a.id))
        assertEquals(1, database.dao().countAttempts(a.id))
        assertEquals(1, repository.getProgress(a.id).single().successfulRecallCount)
        val completionId = "${a.id}:${ready.startedAtMillis}:1:1:complete"
        assertNull(database.dao().getAttempt(a.id, completionId))
    }

    @Test fun completedSessionReplayAfterReopenUsesItsOriginalTimestamp() = runBlocking {
        val name = "quran-completion-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
            .allowMainThreadQueries().build()
        var durableDatabase = open()
        var durableRepository = QuranGardenRepository(durableDatabase)
        try {
            val a = durableRepository.createChild("Completion seed", AgeBand.AGES_10_TO_12)
            val ready = session(a.id).copy(step = "VERIFY", recallSuccess = true, linked = true)
            val completedAt = ready.startedAtMillis + 60_000
            durableRepository.saveSession(a.id, ready)
            assertTrue(durableRepository.completeSession(a.id, ready.startedAtMillis, completedAt).applied)
            val completed = checkNotNull(durableRepository.getSession(a.id))
            assertEquals("COMPLETE", completed.step)
            assertTrue(completed.parentConfirmed)
            assertEquals(completedAt, completed.completedAtMillis)
            durableRepository.close()
            durableDatabase.close()
            durableDatabase = open()
            durableRepository = QuranGardenRepository(durableDatabase)
            assertFalse(durableRepository.completeSession(a.id, ready.startedAtMillis,
                completedAt + 30_000).applied)
            assertEquals(completed, durableRepository.getSession(a.id))
            assertEquals(1, durableRepository.getProgress(a.id).single().successfulRecallCount)
            assertEquals(Instant.ofEpochMilli(completedAt),
                durableRepository.getProgress(a.id).single().lastRecallAt)
            assertEquals(1, durableDatabase.dao().countAttempts(a.id))
        } finally {
            durableRepository.close()
            durableDatabase.close()
            context.deleteDatabase(name)
        }
    }

    private suspend fun makeStable(childId: String) {
        repository.recordRecall(evidence(childId, "first"))
        repository.recordRecall(evidence(childId, "second"))
        repository.recordRecall(evidence(childId, "third", at.plus(1, ChronoUnit.DAYS)))
    }

    private fun evidence(childId: String, eventId: String, whenAt: Instant = at) = RecallEvidence(
        eventId, ProgressKey(ChildId.parse(childId), AyahKey(1, 1)), true, true, true, whenAt)

    private fun session(childId: String) = SessionRecord(childId, 1, 1, 1, "RECALL",
        startedAtMillis = at.toEpochMilli())

    private suspend fun expectFailure(block: suspend () -> Any?) {
        try {
            block()
            fail("Expected rejected storage operation")
        } catch (failure: IllegalArgumentException) {
            assertNotNull(failure.message)
        } catch (failure: IllegalStateException) {
            assertNotNull(failure.message)
        }
    }
}

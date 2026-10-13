package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ProgressKey
import com.qurangarden.core.quran.QuranCatalog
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
class PassageRecallRepositoryTest {
    private lateinit var database: QuranGardenDatabase
    private lateinit var catalog: QuranCatalog
    private lateinit var family: QuranGardenRepository
    private lateinit var passages: PassageRecallRepository
    private val at = Instant.parse("2026-10-12T09:00:00Z")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        family = QuranGardenRepository(database)
        passages = PassageRecallRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
    }

    @After fun cleanup() { database.close() }

    @Test fun verifiedRangePersistsOnceWithoutCreditingEveryAyahOrUnlockingRewards() = runBlocking {
        val child = child()
        val proof = evidence(child)
        assertTrue(passages.record(proof, catalog))
        assertFalse(passages.record(proof, catalog))
        assertEquals(proof, passages.get(proof.eventId))
        assertEquals(listOf(proof), passages.list(child))
        assertTrue(family.getProgress(child).isEmpty())
        assertEquals(0, database.dao().countAttempts(child))
        assertTrue(family.unlocks(child).isEmpty())
        assertEquals(1, database.syncDao().revisions().count { it.kind == "PASSAGE_ATTEMPT" })
    }

    @Test fun globalEventIdentityCannotChangePayloadOrMoveToAnotherChild() = runBlocking {
        val a = child("A"); val b = child("B")
        val proof = evidence(a)
        passages.record(proof, catalog)
        reject { passages.record(proof.copy(childId = ChildId.parse(b)), catalog) }
        reject { passages.record(proof.copy(assisted = true), catalog) }
        reject { passages.record(proof.copy(occurredAt = at.plusSeconds(1)), catalog) }
        assertEquals(listOf(proof), passages.list(a))
        assertTrue(passages.list(b).isEmpty())
    }

    @Test fun individualAyahEventCannotBecomePassageEvidence() = runBlocking {
        val child = child()
        family.recordRecall(RecallEvidence("already-single", ProgressKey(ChildId.parse(child), AyahKey(1, 1)),
            true, true, true, at))
        reject { passages.record(evidence(child, "already-single"), catalog) }
        assertTrue(passages.list(child).isEmpty())
        assertEquals(1, database.dao().countAttempts(child))
        assertEquals(1, family.getProgress(child).single().successfulRecallCount)
    }

    @Test fun passageEventCannotBecomeIndividualAyahEvidenceOrSurviveOwnerDeletionAsNewIdentity() = runBlocking {
        val a = child("A"); val b = child("B")
        passages.record(evidence(a, "forever-passage"), catalog)
        reject { family.recordRecall(RecallEvidence("forever-passage", ProgressKey(ChildId.parse(a), AyahKey(1, 1)),
            true, true, true, at)) }
        family.deleteChild(a)
        reject { passages.record(evidence(b, "forever-passage"), catalog) }
        reject { family.recordRecall(RecallEvidence("forever-passage", ProgressKey(ChildId.parse(b), AyahKey(1, 1)),
            true, true, true, at)) }
        assertTrue(passages.list(b).isEmpty())
        assertTrue(family.getProgress(b).isEmpty())
    }

    @Test fun deletedIndividualAyahEventIdCannotBeReusedByAnotherChildsPassage() = runBlocking {
        val a = child("A"); val b = child("B")
        family.recordRecall(RecallEvidence("forever-single", ProgressKey(ChildId.parse(a), AyahKey(1, 1)),
            true, true, true, at))
        family.deleteChild(a)
        reject { passages.record(evidence(b, "forever-single"), catalog) }
        assertTrue(passages.list(b).isEmpty())
    }

    @Test fun helpedAndFailedParentConfirmedPracticeCanBeRecordedButIsNeverVerified() = runBlocking {
        val child = child()
        val practice = listOf(evidence(child, "helped").copy(assisted = true),
            evidence(child, "shown").copy(hiddenText = false),
            evidence(child, "interrupted").copy(continuous = false),
            evidence(child, "failed").copy(succeeded = false))
        practice.forEach { assertTrue(passages.record(it, catalog)); assertFalse(it.verifiedSuccess) }
        assertEquals(practice.sortedBy { it.eventId }, passages.list(child))
        assertTrue(family.getProgress(child).isEmpty())
    }

    @Test fun unconfirmedOutOfBoundsBeforeCreationAndUnknownChildAreRefused() = runBlocking {
        val child = child()
        reject { passages.record(evidence(child).copy(parentConfirmed = false), catalog) }
        reject { passages.record(evidence(child).copy(target = PassageRecallTarget(
            PassageRecallKind.CONTINUOUS, 114, 1, 7, 7)), catalog) }
        reject { passages.record(evidence(child).copy(occurredAt = at.minusSeconds(101)), catalog) }
        reject { passages.record(evidence(UUID.randomUUID().toString()), catalog) }
        assertTrue(passages.list(child).isEmpty())
    }

    @Test fun lostAuthorizationAfterInsertionRollsBackEvidenceAndSyncRevision() = runBlocking {
        val child = child()
        val sequence = database.syncDao().identity().sequence
        var checks = 0
        reject { passages.record(evidence(child), catalog) { check(++checks == 1) { "Expired confirmation" } } }
        assertEquals(2, checks)
        assertTrue(passages.list(child).isEmpty())
        assertEquals(sequence, database.syncDao().identity().sequence)
        assertTrue(database.syncDao().revisions().none { it.kind == "PASSAGE_ATTEMPT" })
    }

    @Test fun cancellationAfterInsertionRollsBackRatherThanLeavingAnApprovedEvent() = runBlocking {
        val child = child()
        var checks = 0
        try {
            passages.record(evidence(child), catalog) { if (++checks == 2) throw CancellationException("Backgrounded") }
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
        assertTrue(passages.list(child).isEmpty())
        assertTrue(database.syncDao().revisions().none { it.kind == "PASSAGE_ATTEMPT" })
    }

    @Test fun deletedChildCascadesItsRangeEvidenceAndKeepsOtherChildEvents() = runBlocking {
        val a = child("A"); val b = child("B")
        val aProof = evidence(a, "a"); val bProof = evidence(b, "b")
        passages.record(aProof, catalog); passages.record(bProof, catalog)
        family.deleteChild(a)
        assertNull(passages.get("a"))
        assertEquals(listOf(bProof), passages.list(b))
        assertTrue(database.syncDao().revisions().single {
            it.kind == "PASSAGE_ATTEMPT" && it.recordKey == "a"
        }.deleted)
    }

    private suspend fun child(name: String = "Seed"): String {
        val child = family.createChild(name, AgeBand.AGES_7_TO_9)
        database.dao().getChild(child.id)!!.also {
            it.createdAtMillis = at.minusSeconds(100).toEpochMilli()
            it.updatedAtMillis = it.createdAtMillis
            database.dao().upsertChild(it)
        }
        return child.id
    }

    private fun evidence(childId: String, eventId: String = "passage") = PassageRecallEvidence(
        eventId, ChildId.parse(childId), PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 3, 3),
        true, true, false, true, true, at)

    private suspend fun reject(block: suspend () -> Any?) {
        try { block(); fail("Expected rejected passage operation") }
        catch (failure: IllegalArgumentException) { assertNotNull(failure.message) }
        catch (failure: IllegalStateException) { assertNotNull(failure.message) }
    }
}

package com.qurangarden.app.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.app.data.SessionRecord
import com.qurangarden.app.data.PassageRecallRepository
import com.qurangarden.app.journey.JourneyRepository
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.journey.*
import com.qurangarden.core.model.*
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.time.Instant
import java.time.Clock
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RoomFamilySyncStoreTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var repository: QuranGardenRepository
    private lateinit var catalog: QuranCatalog
    private lateinit var store: RoomFamilySyncStore
    private var authorized = true

    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = newDatabase()
        repository = QuranGardenRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        store = RoomFamilySyncStore(database, catalog) { authorized }
    }
    @After fun teardown() { database.close() }
    private fun newDatabase() = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
        .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()

    @Test fun fullFamilyRoundTripPreservesUUIDProgressSessionAndImmutableDeduplication() = runBlocking {
        val a = repository.createChild("نور", AgeBand.AGES_7_TO_9, 4)
        val at = Instant.ofEpochMilli(System.currentTimeMillis())
        val startedAtMillis = at.toEpochMilli() - 1_000
        val evidence = RecallEvidence("${a.id}:$startedAtMillis:1:1:complete", ProgressKey(ChildId.parse(a.id), AyahKey(1, 1)),
            true, true, true, at)
        repository.saveSession(a.id, SessionRecord(a.id, 1, 1, 1, "VERIFY", recallSuccess = true,
            linked = true, startedAtMillis = startedAtMillis))
        assertTrue(repository.completeSession(a.id, startedAtMillis, at.toEpochMilli()).applied)
        val snapshot = store.snapshot()
        assertEquals(a.id, snapshot.children.single().id)
        assertEquals(1, snapshot.progress.single().successfulRecallCount)
        assertEquals(evidence.eventId, snapshot.attempts.single().eventId)
        val encrypted = EncryptedFamilyBackup.encrypt(snapshot, "parent backup phrase 2026".toCharArray())
        val second = newDatabase()
        try {
            val destination = RoomFamilySyncStore(second, catalog) { true }
            destination.restore(EncryptedFamilyBackup.decrypt(encrypted, "parent backup phrase 2026".toCharArray()),
                approvedForeignImport = true, adoptForeignFamily = true)
            val restoredRepository = QuranGardenRepository(second)
            assertEquals(a, restoredRepository.listChildren().single())
            assertEquals(repository.getSession(a.id), restoredRepository.getSession(a.id))
            assertFalse(restoredRepository.recordRecall(evidence).applied)
            assertFalse(restoredRepository.completeSession(a.id, startedAtMillis, at.toEpochMilli() + 1_000).applied)
            assertEquals(1, second.dao().countAttempts(a.id))
            assertEquals(1, restoredRepository.getProgress(a.id).single().successfulRecallCount)
            assertEquals(snapshot.familyId, destination.snapshot().familyId)
            assertNotEquals(snapshot.deviceId, destination.snapshot().deviceId)
        } finally { second.close() }
    }

    @Test fun ordinaryRestoreRejectsUnrelatedFamilyAndExplicitImportRejectsCollidingUUIDs() = runBlocking {
        repository.createChild("طفل", AgeBand.AGES_4_TO_6)
        val snapshot = store.snapshot()
        val foreign = snapshot.copy(familyId = UUID.randomUUID().toString())
        rejects { store.restore(foreign) }
        rejects { store.restore(foreign, approvedForeignImport = true) }
        rejects { store.restore(foreign, approvedForeignImport = true, adoptForeignFamily = true) }
        assertEquals(snapshot.children, store.snapshot().children)
    }

    @Test fun typedJourneyEvidenceHabitAndBedtimeCursorSurviveFullRoomRestoreWithoutExtraCredit() = runBlocking {
        val child = repository.createChild("رحلة", AgeBand.AGES_7_TO_9, 1)
        val at = Instant.now()
        val zone = ZoneId.of("Africa/Cairo")
        val sourceJourneys = JourneyRepository(database, Clock.fixed(at, zone), zone, catalogProvider = { catalog })
        var journey = sourceJourneys.today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        journey = sourceJourneys.acknowledge(journey.key, checkNotNull(journey.currentItem).index)
        repository.recordRecall(RecallEvidence("${child.id}:journey-recall",
            ProgressKey(ChildId.parse(child.id), AyahKey(1, 1)), true, true, true, at))
        while (journey.currentItem != null) {
            val item = checkNotNull(journey.currentItem)
            if (item.kind in setOf(JourneyStepKind.LINK, JourneyStepKind.CONNECTED_RECITATION)) {
                sourceJourneys.missingPassageTargets(journey.key, item.index).forEachIndexed { index, target ->
                    PassageRecallRepository(database).record(PassageRecallEvidence("${child.id}:passage:${item.index}:$index",
                        ChildId.parse(child.id), target, true, true, false, true, true,
                        Instant.ofEpochMilli(at.toEpochMilli())), catalog)
                }
            }
            journey = if (item.kind.requiresVerifiedRecall) sourceJourneys.completeFromStoredRecall(journey.key, item.index)
                else sourceJourneys.acknowledge(journey.key, item.index)
        }
        val anchor = HabitAnchor(UUID.randomUUID(), ChildId.parse(child.id), HabitAnchorType.AFTER_BREAKFAST,
            "بعد الفطور", "After breakfast", LocalTime.of(8, 0), true, JourneyType.MORNING)
        val companion = CompanionState(CompanionSession(ChildId.parse(child.id), CompanionMode.BEDTIME,
            listOf(AyahKey(1, 1), AyahKey(1, 2)), 3), 1, 2)
        sourceJourneys.saveAnchor(child.id, anchor)
        sourceJourneys.saveCompanion(child.id, companion)
        val original = store.snapshot()
        assertEquals(1, original.journeys.size)
        assertEquals(journey.items.size, original.journeyItems.size)
        val second = newDatabase()
        try {
            val destination = RoomFamilySyncStore(second, catalog) { true }
            destination.restore(original, approvedForeignImport = true, adoptForeignFamily = true)
            val restoredJourneys = JourneyRepository(second, Clock.fixed(at, zone), zone, catalogProvider = { catalog })
            assertEquals(journey, restoredJourneys.get(journey.key))
            assertEquals(listOf(anchor), restoredJourneys.anchors(child.id))
            assertEquals(companion, restoredJourneys.companion(child.id))
            assertFalse(checkNotNull(restoredJourneys.companion(child.id)).autoPlayOnRestore)
            assertEquals(original.progress, destination.snapshot().progress)
            assertEquals(original.passageAttempts, destination.snapshot().passageAttempts)
            assertEquals(1, second.dao().countAttempts(child.id))
            assertEquals(1, QuranGardenRepository(second).getProgress(child.id).single().successfulRecallCount)
        } finally { second.close() }
    }

    @Test fun conflictingImmutableEvidenceAbortsProfileAndRevisionChangesTogether() = runBlocking {
        val child = repository.createChild("طفل", AgeBand.AGES_7_TO_9, 3)
        repository.recordRecall(RecallEvidence("durable-event", ProgressKey(ChildId.parse(child.id), AyahKey(1, 1)),
            true, true, true, Instant.now()))
        val before = store.snapshot()
        val conflicting = before.copy(sequence = before.sequence + 1, progress = emptyList(),
            attempts = before.attempts.map { it.copy(parentConfirmed = false) },
            children = before.children.map { it.copy(dailyAyahs = 5,
                stamp = SyncStamp(before.sequence + 1, before.deviceId, it.stamp.updatedAtMillis + 1)) })
        rejects { store.restore(conflicting) }
        val after = store.snapshot()
        assertEquals(before.children, after.children)
        assertEquals(before.progress, after.progress)
        assertEquals(before.attempts, after.attempts)
        assertEquals(before.sequence, after.sequence)
    }

    @Test fun invalidCanonicalAyahOrOrphanRowDoesNotMutateAnyTable() = runBlocking {
        repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        val before = store.snapshot()
        val id = before.children.single().id
        val stamp = SyncStamp(before.sequence, before.deviceId, before.createdAtMillis)
        val invalid = BackupProgress(id, 1, 8, "NEW", null, null, null, 0, 0, 0.0,
            null, stamp.updatedAtMillis, 1, stamp)
        rejects { store.restore(before.copy(progress = listOf(invalid))) }
        rejects { store.restore(before.copy(progress = listOf(invalid.copy(childId = UUID.randomUUID().toString())))) }
        assertTrue(repository.getProgress(id).isEmpty())
        assertEquals(before.children, store.snapshot().children)
    }

    @Test fun laterLocalProgressSurvivesRestoringAnOlderBackup() = runBlocking {
        val a = repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        val at = Instant.now()
        fun evidence(id: String, instant: Instant) = RecallEvidence(id,
            ProgressKey(ChildId.parse(a.id), AyahKey(1, 1)), true, true, true, instant)
        repository.recordRecall(evidence("first", at))
        val old = store.snapshot()
        repository.recordRecall(evidence("second", at.plusSeconds(1)))
        val newer = repository.getProgress(a.id).single()
        store.restore(old)
        assertEquals(newer, repository.getProgress(a.id).single())
        assertEquals(2, database.dao().countAttempts(a.id))
        store.restore(old)
        assertEquals(newer, repository.getProgress(a.id).single())
    }

    @Test fun childDeletionTombstoneSurvivesOldBackupWithoutTouchingASibling() = runBlocking {
        val a = repository.createChild("أ", AgeBand.AGES_4_TO_6)
        val b = repository.createChild("ب", AgeBand.AGES_7_TO_9)
        repository.saveSession(a.id, SessionRecord(a.id, 1, 1, 1, "LISTEN", startedAtMillis = System.currentTimeMillis()))
        val old = store.snapshot()
        repository.deleteChild(a.id)
        val result = store.restore(old)
        assertEquals(listOf(b.id), result.children.map { it.id })
        assertTrue(result.tombstones.any { it.kind == SyncRecordKind.CHILD && it.childId == a.id })
        assertNull(repository.getSession(a.id))
        assertEquals(b.id, repository.listChildren().single().id)
    }

    @Test fun sessionDeletionRemainsNewerThanAnImportedDeviceWithAFutureWallClock() = runBlocking {
        val child = repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        repository.saveSession(child.id, SessionRecord(child.id, 1, 1, 1, "LISTEN", startedAtMillis = System.currentTimeMillis()))
        val local = store.snapshot()
        val futureTime = System.currentTimeMillis() + 86_400_000
        val incoming = local.copy(sequence = local.sequence + 1,
            sessions = local.sessions.map { it.copy(stamp = SyncStamp(local.sequence + 1, local.deviceId, futureTime)) })
        store.restore(incoming)
        repository.deleteSession(child.id)
        store.restore(incoming)
        assertNull(repository.getSession(child.id))
        assertTrue(store.snapshot().tombstones.any { it.kind == SyncRecordKind.SESSION && it.childId == child.id })
    }

    @Test fun authorizationExpiryAtCommitRollsBackRowsIdentityAndTrackingFlag() = runBlocking {
        repository.createChild("طفل", AgeBand.AGES_7_TO_9, 3)
        val before = store.snapshot()
        val modified = before.copy(sequence = before.sequence + 10, children = before.children.map {
            it.copy(dailyAyahs = 5, stamp = SyncStamp(before.sequence + 10, before.deviceId,
                it.stamp.updatedAtMillis + 1_000))
        })
        var checks = 0
        val expiring = RoomFamilySyncStore(database, catalog) { ++checks <= 3 }
        rejects { expiring.restore(modified) }
        val after = store.snapshot()
        assertEquals(before.children, after.children)
        assertEquals(before.familyId, after.familyId)
        assertEquals(before.sequence, after.sequence)
        assertFalse(database.syncDao().identity().suppressTracking)
    }

    @Test fun parentLockBlocksBothExportAndMutation() = runBlocking {
        repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        val snapshot = store.snapshot()
        authorized = false
        rejects { store.snapshot() }
        rejects { store.restore(snapshot) }
        authorized = true
        assertEquals(snapshot.children, store.snapshot().children)
    }

    @Test fun canceledImportCannotCommitEvenIfParentAuthorizationRemainsTrue() = runBlocking {
        repository.createChild("طفل", AgeBand.AGES_7_TO_9, 3)
        val before = store.snapshot()
        val incoming = before.copy(sequence = before.sequence + 10, children = before.children.map {
            it.copy(dailyAyahs = 5, stamp = SyncStamp(before.sequence + 10, before.deviceId, it.stamp.updatedAtMillis + 1))
        })
        lateinit var operation: Job
        var checks = 0
        val canceling = RoomFamilySyncStore(database, catalog) {
            if (++checks == 3) operation.cancel()
            true
        }
        operation = launch(start = CoroutineStart.LAZY) { canceling.restore(incoming) }
        operation.start()
        operation.join()
        assertTrue(operation.isCancelled)
        val after = store.snapshot()
        assertEquals(before.children, after.children)
        assertEquals(before.sequence, after.sequence)
        assertEquals(before.familyId, after.familyId)
        assertFalse(database.syncDao().identity().suppressTracking)
    }

    private suspend fun rejects(block: suspend () -> Any?) {
        try { block(); fail("Invalid or unauthorized restoration should fail.") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}

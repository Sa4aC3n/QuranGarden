package com.qurangarden.app.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.PassageRecallRepository
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.*
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RoomPassageSyncTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var repository: QuranGardenRepository
    private lateinit var passages: PassageRecallRepository
    private lateinit var catalog: QuranCatalog
    private lateinit var store: RoomFamilySyncStore

    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = newDatabase()
        repository = QuranGardenRepository(database)
        passages = PassageRecallRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        store = RoomFamilySyncStore(database, catalog) { true }
    }
    @After fun teardown() { database.close() }
    private fun newDatabase() = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
        .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
    private fun proof(childId: String, event: String = "passage-sync") = PassageRecallEvidence(event,
        ChildId.parse(childId), PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 3, 3),
        true, true, false, true, true, Instant.ofEpochMilli(System.currentTimeMillis()))

    @Test fun encryptedAtomicRestorePreservesPassageDeduplicatesAndAwardsNoAyahProgress() = runBlocking {
        val child = repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        val evidence = proof(child.id)
        passages.record(evidence, catalog)
        val before = store.snapshot()
        assertEquals(FamilySnapshot.CURRENT_SCHEMA_VERSION, before.schemaVersion)
        assertEquals(1, before.passageAttempts.size)
        assertEquals(evidence.target.kind.name, before.passageAttempts.single().kind)
        val phrase = "synthetic passage restore phrase".toCharArray()
        val encrypted = EncryptedFamilyBackup.encrypt(before, phrase)
        val second = newDatabase()
        try {
            val destination = RoomFamilySyncStore(second, catalog) { true }
            val decoded = EncryptedFamilyBackup.decrypt(encrypted, phrase)
            destination.restore(decoded, approvedForeignImport = true, adoptForeignFamily = true)
            assertEquals(before.passageAttempts, destination.snapshot().passageAttempts)
            destination.restore(decoded)
            assertEquals(before.passageAttempts, destination.snapshot().passageAttempts)
            val restoredPassages = PassageRecallRepository(second)
            assertFalse(restoredPassages.record(evidence, catalog))
            assertEquals(listOf(evidence), restoredPassages.list(child.id))
            assertTrue(QuranGardenRepository(second).getProgress(child.id).isEmpty())
            assertEquals(0, second.dao().countAttempts(child.id))
            assertTrue(destination.snapshot().unlocks.isEmpty())
        } finally { phrase.fill('\u0000'); second.close() }
    }

    @Test fun v1AndV2RestoreDoNotEraseCurrentPassageOrRevision() = runBlocking {
        val child = repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        passages.record(proof(child.id), catalog)
        val before = store.snapshot()
        listOf(1, 2).forEach { version ->
            store.restore(before.copy(schemaVersion = version, rewardDefinitions = emptyList(), rewardGrants = emptyList(),
            rewardRedemptions = emptyList(), rewardDecisions = emptyList(), gardenCustomizations = emptyList(), passageAttempts = emptyList(),
                childSettings = emptyList(), memorizationPlans = emptyList()))
            assertEquals(before.passageAttempts, store.snapshot().passageAttempts)
            assertEquals(before.sequence, store.snapshot().sequence)
        }
    }

    @Test fun passageDeletionTracksTombstoneAndOldRestoreCannotRecreateIt() = runBlocking {
        val child = repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        passages.record(proof(child.id), catalog)
        val before = store.snapshot()
        database.openHelper.writableDatabase.execSQL("DELETE FROM passage_attempts WHERE childId = ?", arrayOf(child.id))
        val removed = store.snapshot()
        assertTrue(removed.passageAttempts.isEmpty())
        assertTrue(removed.sequence > before.sequence)
        assertTrue(removed.tombstones.any { it.kind == SyncRecordKind.PASSAGE_ATTEMPT && it.childId == child.id })
        store.restore(before)
        assertTrue(passages.list(child.id).isEmpty())
        assertTrue(store.snapshot().tombstones.any { it.kind == SyncRecordKind.PASSAGE_ATTEMPT })
    }

    @Test fun childCascadeDeletionPermanentlyRemovesPassageAndPreservesSibling() = runBlocking {
        val child = repository.createChild("أ", AgeBand.AGES_7_TO_9)
        val sibling = repository.createChild("ب", AgeBand.AGES_4_TO_6)
        passages.record(proof(child.id), catalog)
        passages.record(proof(sibling.id, "sibling-passage"), catalog)
        val before = store.snapshot()
        repository.deleteChild(child.id)
        val merged = store.restore(before)
        assertEquals(listOf(sibling.id), merged.children.map { it.id })
        assertEquals(listOf(sibling.id), merged.passageAttempts.map { it.childId })
        assertTrue(passages.list(child.id).isEmpty())
        assertEquals(1, passages.list(sibling.id).size)
        assertTrue(merged.tombstones.any { it.kind == SyncRecordKind.CHILD && it.childId == child.id })
    }

    @Test fun legacyChildOnlyDeletionExportsPassageIdentityForAnotherDevice() = runBlocking {
        val child = repository.createChild("أ", AgeBand.AGES_7_TO_9)
        val sibling = repository.createChild("ب", AgeBand.AGES_4_TO_6)
        passages.record(proof(child.id, "deleted-passage-identity"), catalog)
        val before = store.snapshot()
        val deletionStamp = SyncStamp(before.sequence + 10, before.deviceId, before.createdAtMillis + 1_000)
        val oldDeviceDeletion = before.copy(schemaVersion = 1, rewardDefinitions = emptyList(), rewardGrants = emptyList(),
            rewardRedemptions = emptyList(), rewardDecisions = emptyList(), gardenCustomizations = emptyList(), sequence = deletionStamp.counter,
            children = before.children.filter { it.id != child.id }, passageAttempts = emptyList(),
            tombstones = listOf(SyncTombstone(SyncRecordKind.CHILD, child.id, child.id, deletionStamp)))
        store.restore(oldDeviceDeletion)
        val portable = store.snapshot()
        assertTrue(portable.passageAttempts.isEmpty())
        assertTrue(portable.tombstones.any { it.kind == SyncRecordKind.PASSAGE_ATTEMPT &&
            it.recordKey == "deleted-passage-identity" && it.childId == child.id })
        val second = newDatabase()
        try {
            val destination = RoomFamilySyncStore(second, catalog) { true }
            destination.restore(portable, approvedForeignImport = true, adoptForeignFamily = true)
            rejects { PassageRecallRepository(second).record(proof(sibling.id, "deleted-passage-identity"), catalog) }
            assertTrue(destination.snapshot().passageAttempts.isEmpty())
            assertTrue(destination.snapshot().progress.isEmpty())
        } finally { second.close() }
    }

    @Test fun conflictingPassagePayloadRollsBackProfileIdentityAndAllRevisions() = runBlocking {
        val child = repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        passages.record(proof(child.id), catalog)
        val before = store.snapshot()
        val incoming = changedChild(before).copy(passageAttempts = before.passageAttempts.map { it.copy(assisted = true) })
        rejects { store.restore(incoming) }
        unchanged(before)
    }

    @Test fun invalidCanonicalRangeAndCrossChildOwnershipRejectBeforeMutation() = runBlocking {
        repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        val before = store.snapshot()
        val valid = incomingPassage(before)
        rejects { store.restore(valid.copy(passageAttempts = valid.passageAttempts.map { it.copy(endAyah = 8, anchorAyah = 8) })) }
        unchanged(before)
        rejects { store.restore(valid.copy(passageAttempts = valid.passageAttempts.map {
            it.copy(childId = "00000000-0000-4000-8000-000000000003") })) }
        unchanged(before)
    }

    @Test fun authorizationExpiryAfterWriteRollsBackPassageTrackingAndFamilyMetadata() = runBlocking {
        repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        val before = store.snapshot()
        var checks = 0
        val expiring = RoomFamilySyncStore(database, catalog) { ++checks <= 3 }
        rejects { expiring.restore(incomingPassage(before)) }
        assertTrue(checks >= 4)
        unchanged(before)
    }

    @Test fun cancellationDuringImportRollsBackNewPassageAndTrackingFlag() = runBlocking {
        repository.createChild("طفل", AgeBand.AGES_7_TO_9)
        val before = store.snapshot()
        lateinit var operation: Job
        var checks = 0
        val canceling = RoomFamilySyncStore(database, catalog) {
            if (++checks == 3) operation.cancel()
            true
        }
        operation = launch(start = CoroutineStart.LAZY) { canceling.restore(incomingPassage(before)) }
        operation.start(); operation.join()
        assertTrue(operation.isCancelled)
        unchanged(before)
    }

    private fun changedChild(before: FamilySnapshot): FamilySnapshot {
        val stamp = SyncStamp(before.sequence + 10, before.deviceId, before.createdAtMillis + 1_000)
        return before.copy(sequence = stamp.counter, children = before.children.map { it.copy(name = "تعديل مستعاد", stamp = stamp) })
    }
    private fun incomingPassage(before: FamilySnapshot): FamilySnapshot {
        val changed = changedChild(before)
        return changed.copy(passageAttempts = listOf(BackupPassageAttempt("incoming-passage", before.children.single().id,
            "CONTINUOUS", 1, 1, 3, 3, true, true, false, true, true, before.createdAtMillis,
            changed.children.single().stamp)))
    }
    private suspend fun unchanged(before: FamilySnapshot) {
        val after = store.snapshot()
        assertEquals(before.children, after.children); assertEquals(before.passageAttempts, after.passageAttempts)
        assertEquals(before.attempts, after.attempts); assertEquals(before.progress, after.progress)
        assertEquals(before.familyId, after.familyId); assertEquals(before.sequence, after.sequence)
        assertFalse(database.syncDao().identity().suppressTracking)
    }
    private suspend fun rejects(block: suspend () -> Any?) {
        try { block(); fail("Invalid or unauthorized passage restore must fail.") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}

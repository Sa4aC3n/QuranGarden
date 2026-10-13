package com.qurangarden.app.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.ChildConfiguration
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ChildSettings
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.*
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
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RoomProfilePlanSyncTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var repository: QuranGardenRepository
    private lateinit var catalog: QuranCatalog
    private lateinit var store: RoomFamilySyncStore

    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = newDatabase()
        repository = QuranGardenRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        store = RoomFamilySyncStore(database, catalog) { true }
    }
    @After fun teardown() { database.close() }
    private fun newDatabase() = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
        .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()

    private suspend fun configured(name: String = "طفل"): ChildConfiguration {
        val child = repository.createChild(name, AgeBand.AGES_7_TO_9, 3)
        val owner = ChildId.parse(child.id)
        return repository.saveChildProfileAndPlan(child.id, child.name, child.ageBand, child.dailyAyahs,
            ChildSettings(owner, AppLanguage.ENGLISH, "seedling", Instant.EPOCH),
            MemorizationPlan(owner, 1, 1, 7, 31, 127, 12, Instant.EPOCH), catalog) { }
    }

    private fun legacy(snapshot: FamilySnapshot) = snapshot.copy(schemaVersion = 1, rewardDefinitions = emptyList(), rewardGrants = emptyList(),
            rewardRedemptions = emptyList(), rewardDecisions = emptyList(), gardenCustomizations = emptyList(),
        childSettings = emptyList(), memorizationPlans = emptyList(),
        tombstones = snapshot.tombstones.filter { it.kind.ordinal <= 8 })

    @Test fun encryptedRestoreRetainsConfigurationIdentityAndDoesNotInventLearning() = runBlocking {
        val configured = configured()
        val original = store.snapshot()
        assertEquals(FamilySnapshot.CURRENT_SCHEMA_VERSION, original.schemaVersion)
        assertEquals("en", original.childSettings.single().uiLanguageTag)
        assertEquals(12, original.memorizationPlans.single().weeklyTargetAyahs)
        val phrase = "synthetic family roundtrip phrase".toCharArray()
        val encrypted = EncryptedFamilyBackup.encrypt(original, phrase)
        val second = newDatabase()
        try {
            val destination = RoomFamilySyncStore(second, catalog) { true }
            val incoming = EncryptedFamilyBackup.decrypt(encrypted, phrase)
            destination.restore(incoming, approvedForeignImport = true, adoptForeignFamily = true)
            val restored = QuranGardenRepository(second)
            assertEquals(configured, restored.getChildConfiguration(configured.child.id))
            assertEquals(original.childSettings, destination.snapshot().childSettings)
            assertEquals(original.memorizationPlans, destination.snapshot().memorizationPlans)
            assertEquals(original.familyId, destination.snapshot().familyId)
            assertNotEquals(original.deviceId, destination.snapshot().deviceId)
            destination.restore(incoming)
            assertEquals(original.childSettings, destination.snapshot().childSettings)
            assertEquals(original.memorizationPlans, destination.snapshot().memorizationPlans)
            assertTrue(restored.getProgress(configured.child.id).isEmpty())
            assertEquals(0, second.dao().countAttempts(configured.child.id))
        } finally { phrase.fill('\u0000'); second.close() }
    }

    @Test fun bothOlderAndNewerV1ChildMetadataLeaveV2PreferencesAndPlanIntact() = runBlocking {
        val configured = configured()
        val before = store.snapshot()
        val older = legacy(before)
        store.restore(older)
        assertEquals(configured, repository.getChildConfiguration(configured.child.id))
        val stamp = SyncStamp(before.sequence + 10, before.deviceId,
            before.children.single().stamp.updatedAtMillis + 1_000)
        val newer = older.copy(sequence = stamp.counter, children = older.children.map {
            it.copy(name = "اسم مستعاد", dailyAyahs = 4, stamp = stamp)
        })
        store.restore(newer)
        val after = store.snapshot()
        assertEquals("اسم مستعاد", after.children.single().name)
        assertEquals(4, after.children.single().dailyAyahs)
        assertEquals(before.childSettings, after.childSettings)
        assertEquals(before.memorizationPlans, after.memorizationPlans)
    }

    @Test fun explicitForeignV1ImportAddsAnUnconfiguredChildWithoutErasingItsSibling() = runBlocking {
        val sibling = configured("قديم")
        val second = newDatabase()
        try {
            val foreignRepository = QuranGardenRepository(second)
            val incomingChild = foreignRepository.createChild("مستعاد", AgeBand.AGES_4_TO_6, 2)
            val foreign = legacy(RoomFamilySyncStore(second, catalog) { true }.snapshot())
            store.restore(foreign, approvedForeignImport = true)
            assertEquals(sibling, repository.getChildConfiguration(sibling.child.id))
            val restored = checkNotNull(repository.getChildConfiguration(incomingChild.id))
            assertEquals(incomingChild, restored.child)
            assertNull(restored.settings); assertNull(restored.plan)
            assertEquals(listOf(sibling.child.id), store.snapshot().childSettings.map { it.childId })
        } finally { second.close() }
    }

    @Test fun explicitClearsKeepDeletionRevisionsAndAnOldBackupCannotReviveThem() = runBlocking {
        val configured = configured()
        val old = store.snapshot()
        val child = configured.child
        repository.saveChildProfileAndPlan(child.id, child.name, child.ageBand, child.dailyAyahs,
            null, null, catalog) { }
        val deleted = store.snapshot()
        assertTrue(deleted.childSettings.isEmpty()); assertTrue(deleted.memorizationPlans.isEmpty())
        assertEquals(setOf(SyncRecordKind.CHILD_SETTINGS, SyncRecordKind.MEMORIZATION_PLAN),
            deleted.tombstones.map { it.kind }.toSet())
        store.restore(old)
        assertNull(checkNotNull(repository.getChildConfiguration(child.id)).settings)
        assertNull(checkNotNull(repository.getChildConfiguration(child.id)).plan)
        assertTrue(store.snapshot().childSettings.isEmpty())
        assertTrue(store.snapshot().memorizationPlans.isEmpty())
    }

    @Test fun permanentChildDeletionRemovesNewDescendantsDespiteNewerImportedStamps() = runBlocking {
        val deleted = configured("أ")
        val sibling = configured("ب")
        val old = store.snapshot()
        repository.deleteChild(deleted.child.id)
        val future = SyncStamp(old.sequence + 100, old.deviceId, old.createdAtMillis + 86_400_000)
        val incoming = old.copy(sequence = future.counter,
            children = old.children.map { if (it.id == deleted.child.id) it.copy(stamp = future) else it },
            childSettings = old.childSettings.map { if (it.childId == deleted.child.id) it.copy(stamp = future) else it },
            memorizationPlans = old.memorizationPlans.map { if (it.childId == deleted.child.id) it.copy(stamp = future) else it })
        val merged = store.restore(incoming)
        assertEquals(listOf(sibling.child.id), merged.children.map { it.id })
        assertEquals(listOf(sibling.child.id), merged.childSettings.map { it.childId })
        assertEquals(listOf(sibling.child.id), merged.memorizationPlans.map { it.childId })
        assertNull(repository.getChildConfiguration(deleted.child.id))
        assertEquals(sibling, repository.getChildConfiguration(sibling.child.id))
        assertTrue(merged.tombstones.any { it.kind == SyncRecordKind.CHILD && it.childId == deleted.child.id })
    }

    @Test fun parentEditsAdvanceBeyondImportedFutureConfigurationStamps() = runBlocking {
        val configured = configured()
        val before = store.snapshot()
        val future = SyncStamp(before.sequence + 10, before.deviceId, before.createdAtMillis + 86_400_000)
        val imported = before.copy(sequence = future.counter,
            childSettings = before.childSettings.map { it.copy(stamp = future) },
            memorizationPlans = before.memorizationPlans.map { it.copy(stamp = future) })
        store.restore(imported)
        val child = configured.child
        val owner = ChildId.parse(child.id)
        val edited = repository.saveChildProfileAndPlan(child.id, child.name, child.ageBand, child.dailyAyahs,
            ChildSettings(owner, AppLanguage.ARABIC, "flower", Instant.EPOCH),
            MemorizationPlan(owner, 1, 2, 5, 63, 127, 9, Instant.EPOCH), catalog) { }
        assertTrue(checkNotNull(edited.settings).updatedAt.toEpochMilli() > future.updatedAtMillis)
        assertTrue(checkNotNull(edited.plan).updatedAt.toEpochMilli() > future.updatedAtMillis)
        store.restore(imported)
        assertEquals(edited, repository.getChildConfiguration(child.id))
        val after = store.snapshot()
        assertEquals(edited.settings!!.updatedAt.toEpochMilli(), after.childSettings.single().stamp.updatedAtMillis)
        assertEquals(edited.plan!!.updatedAt.toEpochMilli(), after.memorizationPlans.single().stamp.updatedAtMillis)
    }

    @Test fun equalStampConflictsAbortMetadataAndAllConfigurationTogether() = runBlocking {
        configured()
        val before = store.snapshot()
        val changedChild = changedChild(before)
        val settingsConflict = before.copy(sequence = changedChild.stamp.counter,
            children = listOf(changedChild), childSettings = before.childSettings.map { it.copy(avatarRef = "leaf") })
        rejects { store.restore(settingsConflict) }
        assertUnchanged(before)
        val planConflict = before.copy(sequence = changedChild.stamp.counter,
            children = listOf(changedChild), memorizationPlans = before.memorizationPlans.map { it.copy(weeklyTargetAyahs = 13) })
        rejects { store.restore(planConflict) }
        assertUnchanged(before)
    }

    @Test fun noncanonicalOrOrphanNewRecordsRejectBeforeAnyDatabaseMutation() = runBlocking {
        configured()
        val before = store.snapshot()
        val changedChild = changedChild(before)
        val candidate = before.copy(sequence = changedChild.stamp.counter, children = listOf(changedChild),
            memorizationPlans = before.memorizationPlans.map { it.copy(endAyah = 8, stamp = changedChild.stamp) })
        rejects { store.restore(candidate) }
        assertUnchanged(before)
        rejects { store.restore(candidate.copy(memorizationPlans = candidate.memorizationPlans.map {
            it.copy(childId = UUID.randomUUID().toString(), endAyah = 7)
        })) }
        assertUnchanged(before)
        rejects { store.restore(before.copy(childSettings = before.childSettings.map {
            it.copy(avatarRef = "https://example.invalid/photo")
        })) }
        assertUnchanged(before)
    }

    @Test fun expiredParentGrantRollsBackNewTablesIdentityAndTrackingAsOneTransaction() = runBlocking {
        configured()
        val before = store.snapshot()
        val incoming = changedConfiguration(before)
        var checks = 0
        val expiring = RoomFamilySyncStore(database, catalog) { ++checks <= 3 }
        rejects { expiring.restore(incoming) }
        assertTrue(checks >= 4)
        assertUnchanged(before)
    }

    @Test fun canceledImportRollsBackNewTablesEvenWithAnOtherwiseValidParentGrant() = runBlocking {
        configured()
        val before = store.snapshot()
        val incoming = changedConfiguration(before)
        lateinit var operation: Job
        var checks = 0
        val canceling = RoomFamilySyncStore(database, catalog) {
            if (++checks == 3) operation.cancel()
            true
        }
        operation = launch(start = CoroutineStart.LAZY) { canceling.restore(incoming) }
        operation.start(); operation.join()
        assertTrue(operation.isCancelled)
        assertUnchanged(before)
    }

    @Test fun nullableChoicesAreRealRecordsAndRemainDistinctFromExplicitDeletion() = runBlocking {
        val configured = configured()
        val child = configured.child
        val owner = ChildId.parse(child.id)
        repository.saveChildProfileAndPlan(child.id, child.name, child.ageBand, child.dailyAyahs,
            ChildSettings(owner, null, null, Instant.EPOCH),
            MemorizationPlan(owner, 1, 1, 7, 0, 127, null, Instant.EPOCH), catalog) { }
        val original = store.snapshot()
        assertNotNull(original.childSettings.single())
        assertNull(original.childSettings.single().uiLanguageTag)
        assertNull(original.childSettings.single().avatarRef)
        assertNull(original.memorizationPlans.single().weeklyTargetAyahs)
        assertTrue(original.tombstones.isEmpty())
        val second = newDatabase()
        try {
            val destination = RoomFamilySyncStore(second, catalog) { true }
            destination.restore(original, approvedForeignImport = true, adoptForeignFamily = true)
            val restored = checkNotNull(QuranGardenRepository(second).getChildConfiguration(child.id))
            assertNotNull(restored.settings); assertNotNull(restored.plan)
            assertEquals(AppLanguage.ENGLISH, restored.settings!!.effectiveLanguage(AppLanguage.ENGLISH))
            assertEquals(0, restored.plan!!.memorizationDaysMask)
        } finally { second.close() }
    }

    private fun changedChild(snapshot: FamilySnapshot): BackupChild = snapshot.children.single().copy(
        name = "تعديل مستعاد", dailyAyahs = 4,
        stamp = SyncStamp(snapshot.sequence + 10, snapshot.deviceId, snapshot.createdAtMillis + 1_000))

    private fun changedConfiguration(snapshot: FamilySnapshot): FamilySnapshot {
        val child = changedChild(snapshot)
        return snapshot.copy(sequence = child.stamp.counter, children = listOf(child),
            childSettings = snapshot.childSettings.map { it.copy(uiLanguageTag = "ar", avatarRef = "tree", stamp = child.stamp) },
            memorizationPlans = snapshot.memorizationPlans.map { it.copy(startAyah = 2, weeklyTargetAyahs = 13, stamp = child.stamp) })
    }

    private suspend fun assertUnchanged(before: FamilySnapshot) {
        val after = store.snapshot()
        assertEquals(before.children, after.children)
        assertEquals(before.childSettings, after.childSettings)
        assertEquals(before.memorizationPlans, after.memorizationPlans)
        assertEquals(before.progress, after.progress)
        assertEquals(before.attempts, after.attempts)
        assertEquals(before.familyId, after.familyId)
        assertEquals(before.sequence, after.sequence)
        assertFalse(database.syncDao().identity().suppressTracking)
    }

    private suspend fun rejects(block: suspend () -> Any?) {
        try { block(); fail("Invalid or unauthorized configuration restore should fail.") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}

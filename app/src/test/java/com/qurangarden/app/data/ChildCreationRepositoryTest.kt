package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.journey.JourneyRepository
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.app.sync.RoomFamilySyncStore
import com.qurangarden.app.sync.SyncRevisionEntity
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ChildSettings
import com.qurangarden.core.model.ProgressKey
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.EncryptedFamilyBackup
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** Actual Room adapters and native SQLite prove atomic creation; no installed-flow claim. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ChildCreationRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var repository: QuranGardenRepository
    private lateinit var catalog: QuranCatalog
    private val at = Instant.parse("2026-10-11T09:00:00Z")

    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = newDatabase()
        repository = QuranGardenRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        database.openHelper.writableDatabase // Initialize the real identity and tracking callbacks.
        Unit
    }

    @After fun teardown() { repository.close(); database.close() }

    @Test fun fullCreationUsesTheDraftUuidAndStorageTimeAndTracksExactlyThreeOwnedRecords() = runBlocking {
        val id = UUID.randomUUID().toString()
        val future = Instant.parse("2100-01-01T00:00:00Z")
        val sequence = database.syncDao().identity().sequence
        var checks = 0
        var entryAt = 0L
        var commitAt = 0L
        val saved = create(id, name = "  نبتة  ", dailyAyahs = 4,
            settings = settings(id).copy(updatedAt = future), plan = plan(id).copy(updatedAt = future)) {
            checks++
            if (checks == 1) entryAt = System.currentTimeMillis() else commitAt = System.currentTimeMillis()
            assertTrue(repository.children.value.isEmpty())
        }

        assertEquals(2, checks)
        assertEquals(id, saved.child.id)
        assertEquals("نبتة", saved.child.name)
        assertEquals(4, saved.child.dailyAyahs)
        assertTrue(saved.child.createdAtMillis in entryAt..commitAt)
        assertEquals(saved.child.createdAtMillis, database.dao().getChild(id)?.updatedAtMillis)
        assertEquals(settings(id).copy(updatedAt = saved.settings!!.updatedAt), saved.settings)
        assertEquals(plan(id).copy(updatedAt = saved.plan!!.updatedAt), saved.plan)
        assertTrue(saved.settings!!.updatedAt.toEpochMilli() > saved.child.createdAtMillis)
        assertTrue(saved.plan!!.updatedAt.toEpochMilli() > saved.child.createdAtMillis)
        val latestGeneratedStamp = maxOf(commitAt, Math.addExact(saved.child.createdAtMillis, 1L))
        assertTrue(saved.settings!!.updatedAt.toEpochMilli() <= latestGeneratedStamp)
        assertTrue(saved.plan!!.updatedAt.toEpochMilli() <= latestGeneratedStamp)
        assertEquals(sequence + 3, database.syncDao().identity().sequence)
        val revisions = database.syncDao().revisions().associateBy { it.kind }
        assertEquals(setOf("CHILD", "CHILD_SETTINGS", "MEMORIZATION_PLAN"), revisions.keys)
        assertEquals(sequence + 1, revisions.getValue("CHILD").counter)
        assertEquals(sequence + 2, revisions.getValue("CHILD_SETTINGS").counter)
        assertEquals(sequence + 3, revisions.getValue("MEMORIZATION_PLAN").counter)
        revisions.values.forEach {
            assertEquals(id, it.childId); assertEquals(id, it.recordKey); assertFalse(it.deleted)
        }
        assertEquals(saved, repository.getChildConfiguration(id))
        assertEquals(listOf(saved.child), repository.children.value)
        assertNoLearning(id)
    }

    @Test fun defaultCreationWithoutSourceKeepsOptionalRecordsAbsentAndAddsOneRevision() = runBlocking {
        val id = UUID.randomUUID().toString()
        val sequence = database.syncDao().identity().sequence
        val saved = create(id, settings = null, plan = null, source = null)
        assertEquals(3, saved.child.dailyAyahs)
        assertNull(saved.settings); assertNull(saved.plan)
        assertEquals(sequence + 1, database.syncDao().identity().sequence)
        assertEquals(listOf("CHILD"), database.syncDao().revisions().map { it.kind })
        assertTrue(rows("child_settings").isEmpty()); assertTrue(rows("memorization_plans").isEmpty())
        assertNoLearning(id)
    }

    @Test fun settingsOnlyCreationWorksWithoutSourceAndKeepsThePlanAbsent() = runBlocking {
        val id = UUID.randomUUID().toString()
        val sequence = database.syncDao().identity().sequence
        val saved = create(id, settings = settings(id, AppLanguage.ARABIC, "tree"), plan = null, source = null)
        assertEquals(AppLanguage.ARABIC, saved.settings?.uiLanguage)
        assertEquals("tree", saved.settings?.avatarRef)
        assertNull(saved.plan)
        assertEquals(sequence + 2, database.syncDao().identity().sequence)
        assertEquals(setOf("CHILD", "CHILD_SETTINGS"), database.syncDao().revisions().map { it.kind }.toSet())
        assertNoLearning(id)
    }

    @Test fun planOnlyCreationSupportsAReviewOnlyRoutineAndPreservesAbsentSettings() = runBlocking {
        val id = UUID.randomUUID().toString()
        val sequence = database.syncDao().identity().sequence
        val saved = create(id, dailyAyahs = 10, settings = null,
            plan = plan(id).copy(memorizationDaysMask = 0, reviewDaysMask = 127, weeklyTargetAyahs = null))
        assertNull(saved.settings)
        assertEquals(0, saved.plan?.memorizationDaysMask)
        assertEquals(127, saved.plan?.reviewDaysMask)
        assertNull(saved.plan?.weeklyTargetAyahs)
        assertEquals(sequence + 2, database.syncDao().identity().sequence)
        assertEquals(setOf("CHILD", "MEMORIZATION_PLAN"), database.syncDao().revisions().map { it.kind }.toSet())
        assertNoLearning(id)
    }

    @Test fun explicitInheritedSettingsRemainARealRecordInsteadOfAnAbsentDefault() = runBlocking {
        val id = UUID.randomUUID().toString()
        val sequence = database.syncDao().identity().sequence
        val saved = create(id, settings = settings(id, null, null), plan = null, source = null)
        assertNotNull(saved.settings)
        assertNull(saved.settings!!.uiLanguage); assertNull(saved.settings!!.avatarRef)
        assertEquals(AppLanguage.ARABIC, saved.settings!!.effectiveLanguage(AppLanguage.ARABIC))
        assertEquals(AppLanguage.ENGLISH, saved.settings!!.effectiveLanguage(AppLanguage.ENGLISH))
        assertNull(saved.plan)
        assertEquals(sequence + 2, database.syncDao().identity().sequence)
        assertEquals(1, rows("child_settings").size)
        assertNoLearning(id)
    }

    @Test fun invalidAliasesQuantityAndUuidCannotWriteRowsOrTracking() = runBlocking {
        val id = UUID.randomUUID().toString()
        val before = fingerprint()
        var checks = 0
        for (alias in listOf("  ", "x".repeat(41), "ali\u0000as", "line\nname")) {
            rejects { create(id, name = alias) { checks++ } }
            assertEquals(before, fingerprint())
        }
        for (quantity in listOf(0, 11)) {
            rejects { create(id, dailyAyahs = quantity) { checks++ } }
            assertEquals(before, fingerprint())
        }
        rejects { create("not-a-uuid", settings = null, plan = null) { checks++ } }
        assertEquals(0, checks)
        assertEquals(before, fingerprint())
        assertTrue(repository.children.value.isEmpty())
    }

    @Test fun crossChildOptionsNoncanonicalRangeAndUnavailableSourceRejectBeforeTheGuard() = runBlocking {
        val id = UUID.randomUUID().toString()
        val other = UUID.randomUUID().toString()
        val before = fingerprint()
        var checks = 0
        rejects { create(id, settings = settings(other)) { checks++ } }
        rejects { create(id, plan = plan(other)) { checks++ } }
        rejects { create(id, plan = plan(id).copy(endAyah = 7)) { checks++ } }
        rejects { create(id, source = null) { checks++ } }
        assertEquals(0, checks)
        assertEquals(before, fingerprint())
        assertTrue(repository.children.value.isEmpty())
    }

    @Test fun deniedEntryCannotInsertAPartialChildOrPublishIt() = runBlocking {
        assertRevocationAt(1)
    }

    @Test fun revokedPrecommitRollsBackChildOptionsRevisionsAndSequence() = runBlocking {
        assertRevocationAt(2)
    }

    @Test fun cancellationWithinTheEntryGuardLeavesAllTablesAndTheFlowUnchanged() = runBlocking {
        assertCancellationAt(1)
    }

    @Test fun cancellationWithinThePrecommitGuardRollsBackAllInsertedRecords() = runBlocking {
        assertCancellationAt(2)
    }

    @Test fun duplicateSubmissionCannotRewriteAnExistingConfigurationOrItsCreationTime() = runBlocking {
        val id = UUID.randomUUID().toString()
        val saved = create(id)
        val before = fingerprint()
        rejects { create(id, name = "Resubmitted", dailyAyahs = 9,
            settings = settings(id, AppLanguage.ARABIC, "flower"), plan = plan(id).copy(startAyah = 2)) }
        assertEquals(before, fingerprint())
        assertEquals(saved, repository.getChildConfiguration(id))
        assertEquals(listOf(saved.child), repository.children.value)
    }

    @Test fun concurrentSubmissionsOfOneDraftCommitExactlyOnce() = runBlocking {
        val id = UUID.randomUUID().toString()
        val sequence = database.syncDao().identity().sequence
        val attempts = (1..2).map { async { runCatching { create(id) } } }.awaitAll()
        assertEquals(1, attempts.count { it.isSuccess })
        assertEquals(1, attempts.count { it.exceptionOrNull() is IllegalStateException })
        assertEquals(listOf(attempts.single { it.isSuccess }.getOrThrow().child), repository.listChildren())
        assertEquals(sequence + 3, database.syncDao().identity().sequence)
        assertEquals(3, database.syncDao().revisions().size)
        assertEquals(1, rows("child_settings").size); assertEquals(1, rows("memorization_plans").size)
        assertNoLearning(id)
    }

    @Test fun anyHistoricalChildRevisionBlocksReuseEvenIfTheProfileAndDeletionFlagAreAbsent() = runBlocking {
        val id = UUID.randomUUID().toString()
        database.syncDao().upsertRevision(SyncRevisionEntity().also {
            it.kind = "CHILD"; it.childId = id; it.recordKey = id
            it.deviceId = database.syncDao().identity().deviceId
            it.counter = 0; it.updatedAtMillis = 0; it.deleted = false
        })
        val before = fingerprint()
        rejects { create(id) }
        assertEquals(before, fingerprint())
        assertNull(repository.getChild(id))
        assertTrue(repository.children.value.isEmpty())
    }

    @Test fun deletedDraftIdentityCannotReviveItsChildOrOptionalConfiguration() = runBlocking {
        val id = UUID.randomUUID().toString()
        create(id)
        repository.deleteChild(id) {}
        val before = fingerprint()
        assertTrue(database.syncDao().revisions().all { it.deleted })
        rejects { create(id, name = "Recreated") }
        assertEquals(before, fingerprint())
        assertNull(repository.getChildConfiguration(id))
        assertTrue(repository.children.value.isEmpty())
    }

    @Test fun uppercaseEquivalentOfADeletedUuidCannotBypassItsPermanentHistory() = runBlocking {
        val id = "a12b34cd-1234-4567-890a-bcdef0123456"
        create(id)
        repository.deleteChild(id) {}
        val before = fingerprint()
        var checks = 0
        rejects { create(id.uppercase(), settings = null, plan = null, source = null) { checks++ } }
        assertEquals(0, checks)
        assertEquals(before, fingerprint())
        assertNull(repository.getChild(id))
        assertNull(repository.getChild(id.uppercase()))
        assertTrue(repository.children.value.isEmpty())
    }

    @Test fun sameAliasWithDifferentDraftIdsCreatesIndependentOptionalChoices() = runBlocking {
        val firstId = UUID.randomUUID().toString()
        val secondId = UUID.randomUUID().toString()
        val first = create(firstId, name = "نبتة", settings = settings(firstId, AppLanguage.ARABIC, "leaf"))
        val firstRows = ownedRows(firstId)
        val second = create(secondId, name = "نبتة", dailyAyahs = 1, settings = null, plan = null, source = null)
        assertNotEquals(first.child.id, second.child.id)
        assertEquals(firstRows, ownedRows(firstId))
        assertEquals(first, repository.getChildConfiguration(firstId))
        assertEquals(second, repository.getChildConfiguration(secondId))
        assertEquals(setOf(firstId, secondId), repository.children.value.map { it.id }.toSet())
    }

    @Test fun creationPreservesAnotherChildsLearningSessionJourneyAndConfiguration() = runBlocking {
        val otherId = UUID.randomUUID().toString()
        val other = create(otherId)
        repository.recordRecall(RecallEvidence("owned-recall", ProgressKey(ChildId.parse(otherId), AyahKey(114, 1)),
            true, true, true, at))
        val session = SessionRecord(otherId, 114, 2, 2, "REPEAT", startedAtMillis = at.toEpochMilli())
        repository.saveSession(otherId, session)
        val journeys = JourneyRepository(database, Clock.fixed(at, ZoneId.of("UTC")), ZoneId.of("UTC"),
            catalogProvider = { catalog })
        val journey = journeys.today(otherId, JourneyType.MORNING, listOf(AyahKey(114, 2)))
        val before = ownedRows(otherId)
        val sequence = database.syncDao().identity().sequence
        val saved = create(UUID.randomUUID().toString())
        assertEquals(before, ownedRows(otherId))
        assertEquals(other, repository.getChildConfiguration(otherId))
        assertEquals(session, repository.getSession(otherId))
        assertEquals(journey, journeys.get(journey.key))
        assertEquals(sequence + 3, database.syncDao().identity().sequence)
        assertNoLearning(saved.child.id)
    }

    @Test fun atomicCreationSurvivesDatabaseReopeningWithIdentityTimesAndRevisionsUnchanged() = runBlocking {
        val name = "child-creation-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
            .addMigrations(QuranGardenDatabase.MIGRATION_1_2, QuranGardenDatabase.MIGRATION_2_3, QuranGardenDatabase.MIGRATION_3_4, QuranGardenDatabase.MIGRATION_4_5, QuranGardenDatabase.MIGRATION_5_6, QuranGardenDatabase.MIGRATION_6_7)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        var durable = open()
        var repo = QuranGardenRepository(durable)
        try {
            val id = UUID.randomUUID().toString()
            val saved = repo.createChildProfileAndPlan(id, "Saved alias", AgeBand.AGES_10_TO_12, 5,
                settings(id), plan(id), catalog) {}
            val before = fingerprint(durable)
            repo.close(); durable.close()
            durable = open(); repo = QuranGardenRepository(durable)
            assertEquals(saved, repo.getChildConfiguration(id))
            assertEquals(before, fingerprint(durable))
            assertEquals(listOf(saved.child), repo.listChildren())
            assertEquals(7, durable.openHelper.readableDatabase.version)
        } finally { repo.close(); durable.close(); context.deleteDatabase(name) }
    }

    @Test fun encryptedBackupRoundtripPreservesAllFourCreationShapesWithoutInventingLearning() = runBlocking {
        val configurations = (0..3).map { shape ->
            val id = UUID.randomUUID().toString()
            create(id, settings = settings(id).takeIf { (shape and 1) != 0 },
                plan = plan(id).takeIf { (shape and 2) != 0 })
        }
        val source = RoomFamilySyncStore(database, catalog) { true }.snapshot()
        val phrase = "synthetic onboarding roundtrip phrase".toCharArray()
        val second = newDatabase()
        val destinationRepository = QuranGardenRepository(second)
        try {
            val payload = EncryptedFamilyBackup.encrypt(source, phrase)
            val decoded = EncryptedFamilyBackup.decrypt(payload, phrase)
            assertEquals(source, decoded)
            val destination = RoomFamilySyncStore(second, catalog) { true }
            destination.restore(decoded, approvedForeignImport = true, adoptForeignFamily = true)
            configurations.forEach { saved ->
                assertEquals(saved, destinationRepository.getChildConfiguration(saved.child.id))
                assertTrue(destinationRepository.getProgress(saved.child.id).isEmpty())
                assertNull(destinationRepository.getSession(saved.child.id))
                assertTrue(destinationRepository.unlocks(saved.child.id).isEmpty())
                assertEquals(0, second.dao().countAttempts(saved.child.id))
            }
            val restored = destination.snapshot()
            // Merge preserves complete records and sorts their identities; source SQLite row order is not a contract.
            assertEquals(source.children.sortedBy { it.id }, restored.children.sortedBy { it.id })
            assertEquals(source.childSettings.sortedBy { it.childId }, restored.childSettings.sortedBy { it.childId })
            assertEquals(source.memorizationPlans.sortedBy { it.childId }, restored.memorizationPlans.sortedBy { it.childId })
            assertEquals(source.familyId, restored.familyId)
            assertNotEquals(source.deviceId, restored.deviceId)
            destination.restore(decoded)
            val restoredAgain = destination.snapshot()
            assertEquals(source.children.sortedBy { it.id }, restoredAgain.children.sortedBy { it.id })
            assertEquals(source.childSettings.sortedBy { it.childId }, restoredAgain.childSettings.sortedBy { it.childId })
            assertEquals(source.memorizationPlans.sortedBy { it.childId }, restoredAgain.memorizationPlans.sortedBy { it.childId })
            assertTrue(restoredAgain.attempts.isEmpty())
        } finally { phrase.fill('\u0000'); destinationRepository.close(); second.close() }
    }

    private fun newDatabase() = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
        .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()

    private suspend fun create(id: String, name: String = "Sprout", ageBand: AgeBand = AgeBand.AGES_7_TO_9,
        dailyAyahs: Int = 3, settings: ChildSettings? = settings(id), plan: MemorizationPlan? = plan(id),
        source: QuranCatalog? = catalog, guard: () -> Unit = {}): ChildConfiguration =
        repository.createChildProfileAndPlan(id, name, ageBand, dailyAyahs, settings, plan, source, guard)

    private fun settings(id: String, language: AppLanguage? = AppLanguage.ENGLISH, avatar: String? = "leaf") =
        ChildSettings(ChildId.parse(id), language, avatar, Instant.EPOCH)

    private fun plan(id: String) = MemorizationPlan(ChildId.parse(id), 114, 1, 6, 21, 106, 6, Instant.EPOCH)

    private suspend fun assertRevocationAt(deniedAt: Int) {
        val before = fingerprint()
        var checks = 0
        rejects {
            create(UUID.randomUUID().toString()) {
                if (++checks == deniedAt) throw ParentOperationRejectedException()
            }
        }
        assertEquals(deniedAt, checks)
        assertEquals(before, fingerprint())
        assertTrue(repository.children.value.isEmpty())
        assertFalse(database.syncDao().identity().suppressTracking)
    }

    private suspend fun assertCancellationAt(cancelAt: Int) {
        val before = fingerprint()
        var checks = 0
        supervisorScope {
            lateinit var operation: Job
            operation = launch(start = CoroutineStart.LAZY) {
                create(UUID.randomUUID().toString()) {
                    if (++checks == cancelAt) operation.cancel()
                }
                fail("Cancelled creation must not return or publish a child.")
            }
            operation.start(); operation.join()
            assertTrue(operation.isCancelled)
        }
        assertEquals(cancelAt, checks)
        assertEquals(before, fingerprint())
        assertTrue(repository.children.value.isEmpty())
        assertFalse(database.syncDao().identity().suppressTracking)
    }

    private fun learningRows(id: String) = listOf("ayah_progress", "recall_attempts", "session_state",
        "garden_unlocks", "daily_journeys", "daily_journey_items", "habit_anchors", "companion_state")
        .associateWith { rows(it, "childId", id) }

    private fun assertNoLearning(id: String) {
        learningRows(id).forEach { (table, records) -> assertTrue("Creation must not insert $table", records.isEmpty()) }
    }

    private fun ownedRows(id: String) = learningRows(id) + mapOf(
        "child_profiles" to rows("child_profiles", "id", id), "child_settings" to rows("child_settings", "childId", id),
        "memorization_plans" to rows("memorization_plans", "childId", id), "sync_revisions" to rows("sync_revisions", "childId", id))

    private fun fingerprint(db: QuranGardenDatabase = database) = listOf("child_profiles", "ayah_progress", "recall_attempts",
        "session_state", "garden_unlocks", "daily_journeys", "daily_journey_items", "habit_anchors", "companion_state",
        "child_settings", "memorization_plans", "sync_identity", "sync_revisions").associateWith { rows(it, db = db) }

    private fun rows(table: String, ownerColumn: String? = null, id: String? = null,
        db: QuranGardenDatabase = database): List<List<String?>> {
        val where = if (ownerColumn == null) "" else " WHERE $ownerColumn = ?"
        val args = if (id == null) emptyArray() else arrayOf(id)
        return db.openHelper.readableDatabase.query("SELECT * FROM $table$where ORDER BY 1, 2", args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add((0 until cursor.columnCount).map { column ->
                    if (cursor.isNull(column)) null else cursor.getString(column)
                })
            }
        }
    }

    private suspend fun rejects(block: suspend () -> Any?) {
        try { block(); fail("Expected creation to be rejected without any partial data.") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}

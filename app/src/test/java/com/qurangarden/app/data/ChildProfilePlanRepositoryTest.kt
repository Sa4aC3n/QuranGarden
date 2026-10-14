package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.journey.JourneyRepository
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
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
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Job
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

/** Generated Room adapters, native SQLite FKs and tracking; no device/PIN acceptance claim. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ChildProfilePlanRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var repository: QuranGardenRepository
    private lateinit var catalog: QuranCatalog
    private val at = Instant.parse("2026-10-11T09:00:00Z")

    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        repository = QuranGardenRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
    }

    @After fun teardown() { repository.close(); database.close() }

    @Test fun legacyReadsRemainAbsentAndDoNotSeedRowsOrRevisions() = runBlocking {
        val child = repository.createChild("Legacy", AgeBand.AGES_7_TO_9, 4)
        val before = fingerprint()
        repeat(2) {
            assertEquals(ChildConfiguration(child, null, null), repository.getChildConfiguration(child.id))
        }
        assertNull(repository.getChildConfiguration(UUID.randomUUID().toString()))
        assertEquals(before, fingerprint())
    }

    @Test fun planOffAllowsMetadataAndSettingsWithoutCatalogButPlanOnRejectsBeforeAnyWrite() = runBlocking {
        val child = repository.createChild("Legacy", AgeBand.AGES_7_TO_9, 2)
        seedLearning(child.id)
        val learning = learningRows(child.id)
        var checks = 0
        val saved = repository.saveChildProfileAndPlan(child.id, "Edited without source", AgeBand.AGES_10_TO_12,
            4, settings(child.id), null, null) { checks++ }
        assertEquals(2, checks)
        assertEquals(child.copy(name = "Edited without source", ageBand = AgeBand.AGES_10_TO_12,
            dailyAyahs = 4), saved.child)
        assertEquals(child.id, saved.settings?.childId.toString())
        assertNull(saved.plan)
        assertEquals(learning, learningRows(child.id))
        assertEquals(saved, repository.getChildConfiguration(child.id))
        val before = fingerprint()
        var rejectedChecks = 0
        rejects {
            repository.saveChildProfileAndPlan(child.id, "Must reject", AgeBand.AGES_4_TO_6, 8,
                settings(child.id, AppLanguage.ARABIC, "tree"), plan(child.id), null) { rejectedChecks++ }
        }
        assertEquals(0, rejectedChecks)
        assertEquals(before, fingerprint())
        assertEquals(saved.child, repository.children.value.single())
    }

    @Test fun combinedSavePreservesIdentityLearningHistorySavedJourneyAndOtherChild() = runBlocking {
        val child = repository.createChild("Old alias", AgeBand.AGES_4_TO_6, 2)
        val other = repository.createChild("Other", AgeBand.AGES_10_TO_12, 5)
        seedLearning(child.id)
        seedLearning(other.id)
        save(other)
        val journeys = JourneyRepository(database, Clock.fixed(at, ZoneId.of("UTC")), ZoneId.of("UTC"))
        val savedJourney = journeys.today(child.id, JourneyType.MORNING, listOf(AyahKey(114, 2)))
        val beforeLearning = learningRows(child.id)
        val beforeOther = ownedRows(other.id)
        val sequence = database.syncDao().identity().sequence
        var checks = 0

        val edited = save(child, name = "  New alias  ", ageBand = AgeBand.AGES_7_TO_9,
            dailyAyahs = 4) { checks++ }

        assertEquals(2, checks)
        assertEquals(child.copy(name = "New alias", ageBand = AgeBand.AGES_7_TO_9, dailyAyahs = 4), edited.child)
        assertEquals(edited, repository.getChildConfiguration(child.id))
        assertEquals(child.id, edited.settings?.childId.toString())
        assertEquals(AppLanguage.ENGLISH, edited.settings?.uiLanguage)
        assertEquals("leaf", edited.settings?.avatarRef)
        assertEquals(114, edited.plan?.surah)
        assertEquals(beforeLearning, learningRows(child.id))
        assertEquals(savedJourney, journeys.get(savedJourney.key))
        assertEquals(beforeOther, ownedRows(other.id))
        assertEquals(sequence + 3, database.syncDao().identity().sequence)
        assertEquals(edited.child, repository.children.value.first { it.id == child.id })
    }

    @Test fun unchangedPayloadIgnoresIncomingTimestampsAndChecksBothGuardsWithoutAnyWrite() = runBlocking {
        val child = repository.createChild("Saved", AgeBand.AGES_7_TO_9)
        val saved = save(child)
        val before = fingerprint()
        var checks = 0
        val result = repository.saveChildProfileAndPlan(child.id, " Saved ", child.ageBand, child.dailyAyahs,
            saved.settings?.copy(updatedAt = at.plusSeconds(864000)),
            saved.plan?.copy(updatedAt = at.plusSeconds(864000)), catalog) { checks++ }
        assertEquals(2, checks)
        assertEquals(saved, result)
        assertEquals(before, fingerprint())
    }

    @Test fun eachChangedRecordAdvancesBeyondFutureRestoredTimestampWithoutChangingCreation() = runBlocking {
        val child = repository.createChild("Future", AgeBand.AGES_7_TO_9, 2)
        save(child)
        val future = System.currentTimeMillis() + 604_800_000L
        database.dao().upsertChild(checkNotNull(database.dao().getChild(child.id)).also {
            it.updatedAtMillis = future
        })
        database.childProfilePlanDao().upsertSettings(checkNotNull(database.childProfilePlanDao().getSettings(child.id)).also {
            it.updatedAtMillis = future
        })
        database.childProfilePlanDao().upsertPlan(checkNotNull(database.childProfilePlanDao().getPlan(child.id)).also {
            it.updatedAtMillis = future
        })
        val sequence = database.syncDao().identity().sequence

        val saved = save(child, name = "Future edit", dailyAyahs = 6,
            settings = settings(child.id, AppLanguage.ARABIC, "flower"),
            plan = plan(child.id).copy(startAyah = 2))

        assertEquals(child.createdAtMillis, saved.child.createdAtMillis)
        assertEquals(future + 1, database.dao().getChild(child.id)?.updatedAtMillis)
        assertEquals(Instant.ofEpochMilli(future + 1), saved.settings?.updatedAt)
        assertEquals(Instant.ofEpochMilli(future + 1), saved.plan?.updatedAt)
        assertEquals(sequence + 3, database.syncDao().identity().sequence)
        database.syncDao().revisions().filter { it.childId == child.id }.forEach {
            assertEquals(future + 1, it.updatedAtMillis)
            assertFalse(it.deleted)
        }
    }

    @Test fun quantityOnlyAndPreferenceOnlyChangesDoNotWriteUnchangedRecords() = runBlocking {
        val child = repository.createChild("Selective", AgeBand.AGES_7_TO_9, 2)
        val saved = save(child)
        val settingsRows = rows("child_settings", "childId", child.id)
        val planRows = rows("memorization_plans", "childId", child.id)
        var sequence = database.syncDao().identity().sequence
        val quantity = save(child, dailyAyahs = 5, settings = saved.settings, plan = saved.plan)
        assertEquals(sequence + 1, database.syncDao().identity().sequence)
        assertEquals(settingsRows, rows("child_settings", "childId", child.id))
        assertEquals(planRows, rows("memorization_plans", "childId", child.id))
        val childRows = rows("child_profiles", "id", child.id)
        sequence = database.syncDao().identity().sequence
        save(quantity.child, settings = settings(child.id, AppLanguage.ARABIC, "tree"), plan = quantity.plan)
        assertEquals(sequence + 1, database.syncDao().identity().sequence)
        assertEquals(childRows, rows("child_profiles", "id", child.id))
        assertEquals(planRows, rows("memorization_plans", "childId", child.id))
    }

    @Test fun invalidOwnerQuantityAliasCanonicalRangeAndMissingChildCannotChangeAnyRows() = runBlocking {
        val child = repository.createChild("Original", AgeBand.AGES_7_TO_9)
        val other = repository.createChild("Other", AgeBand.AGES_4_TO_6)
        save(child)
        val before = fingerprint()
        rejects { save(child, settings = settings(other.id)) }
        rejects { save(child, plan = plan(other.id)) }
        rejects { save(child, dailyAyahs = 0) }
        rejects { save(child, dailyAyahs = 11) }
        rejects { save(child, name = "  ") }
        rejects { save(child, name = "x".repeat(41)) }
        rejects { save(child, name = "ali\u0000as") }
        rejects { save(child, plan = plan(child.id).copy(endAyah = 99)) }
        rejects { repository.saveChildProfileAndPlan("not-a-uuid", "Valid", child.ageBand, 3, null, null, catalog) {} }
        rejects { repository.saveChildProfileAndPlan(UUID.randomUUID().toString(), "Valid", child.ageBand, 3, null, null, catalog) {} }
        assertEquals(before, fingerprint())
    }

    @Test fun authorizationDeniedAtEntryOrBeforeCommitRollsBackAllDataAndTracking() = runBlocking {
        val child = repository.createChild("Original", AgeBand.AGES_7_TO_9)
        seedLearning(child.id)
        save(child)
        val before = fingerprint()
        for (deniedAt in 1..2) {
            var checks = 0
            rejects {
                save(child, name = "Denied", dailyAyahs = 8,
                    settings = settings(child.id, AppLanguage.ARABIC, "tree"),
                    plan = plan(child.id).copy(startAyah = 2)) {
                    if (++checks == deniedAt) throw ParentOperationRejectedException()
                }
            }
            assertEquals(deniedAt, checks)
            assertEquals(before, fingerprint())
            assertEquals(child, repository.children.value.single())
        }
    }

    @Test fun cancellationInsidePrecommitGuardWithUnrevokedAuthorityRollsBackTheWholeSave() = runBlocking {
        val child = repository.createChild("Original", AgeBand.AGES_7_TO_9)
        seedLearning(child.id)
        save(child)
        val before = fingerprint()
        var checks = 0
        supervisorScope {
            val operation = launch {
                val operationJob = checkNotNull(coroutineContext[Job])
                save(child, name = "Cancelled", dailyAyahs = 8,
                    settings = settings(child.id, AppLanguage.ARABIC, "tree"),
                    plan = plan(child.id).copy(startAyah = 2)) {
                    if (++checks == 2) operationJob.cancel()
                }
                fail("A cancelled operation must not return saved data.")
            }
            operation.join()
            assertTrue(operation.isCancelled)
        }
        assertEquals(2, checks)
        assertEquals(before, fingerprint())
        assertEquals(child, repository.children.value.single())
        assertFalse(database.syncDao().identity().suppressTracking)
    }

    @Test fun clearingAndRecreatingFutureDatedOptionalRowsPreservesTheirDeletionOrder() = runBlocking {
        val child = repository.createChild("Reset", AgeBand.AGES_7_TO_9)
        save(child)
        val future = System.currentTimeMillis() + 604_800_000L
        database.childProfilePlanDao().upsertSettings(checkNotNull(database.childProfilePlanDao().getSettings(child.id)).also {
            it.updatedAtMillis = future
        })
        database.childProfilePlanDao().upsertPlan(checkNotNull(database.childProfilePlanDao().getPlan(child.id)).also {
            it.updatedAtMillis = future
        })
        val cleared = save(child, settings = null, plan = null)
        assertNull(cleared.settings)
        assertNull(cleared.plan)
        val dead = database.syncDao().revisions().filter { it.kind != "CHILD" }
        assertEquals(2, dead.size)
        assertTrue(dead.all { it.deleted && it.updatedAtMillis >= future })
        val restored = save(child)
        assertTrue(checkNotNull(restored.settings).updatedAt.toEpochMilli() > dead.first { it.kind == "CHILD_SETTINGS" }.updatedAtMillis)
        assertTrue(checkNotNull(restored.plan).updatedAt.toEpochMilli() > dead.first { it.kind == "MEMORIZATION_PLAN" }.updatedAtMillis)
        assertTrue(database.syncDao().revisions().all { !it.deleted })
    }

    @Test fun deletingAChildCascadesItsConfigurationAndCannotResurrectItsUuidOrOtherRows() = runBlocking {
        val child = repository.createChild("Delete", AgeBand.AGES_7_TO_9)
        val other = repository.createChild("Retain", AgeBand.AGES_4_TO_6)
        save(child); save(other)
        seedLearning(child.id); seedLearning(other.id)
        val otherRows = ownedRows(other.id)
        repository.deleteChild(child.id)
        assertNull(repository.getChildConfiguration(child.id))
        assertNull(database.childProfilePlanDao().getSettings(child.id))
        assertNull(database.childProfilePlanDao().getPlan(child.id))
        val before = fingerprint()
        rejects { save(child, name = "Recreated") }
        assertEquals(before, fingerprint())
        assertEquals(otherRows, ownedRows(other.id))
        assertTrue(database.syncDao().revisions().single { it.kind == "CHILD" && it.childId == child.id }.deleted)
    }

    @Test fun unadvanceableImportedTimestampRollsBackEarlierMetadataAndItsRevision() = runBlocking {
        val child = repository.createChild("Original", AgeBand.AGES_7_TO_9)
        save(child)
        database.childProfilePlanDao().upsertSettings(checkNotNull(database.childProfilePlanDao().getSettings(child.id)).also {
            it.updatedAtMillis = Long.MAX_VALUE
        })
        val before = fingerprint()
        try {
            save(child, name = "Must roll back", settings = settings(child.id, AppLanguage.ARABIC, "tree"))
            fail("An overflowing restored timestamp must not silently wrap or partially save.")
        } catch (_: ArithmeticException) { }
        assertEquals(before, fingerprint())
        assertEquals(child, repository.children.value.single())
    }

    @Test fun unconfiguredNoopStillChecksAuthorityAndCannotCreateNewPreferences() = runBlocking {
        val child = repository.createChild("Legacy", AgeBand.AGES_7_TO_9)
        val before = fingerprint()
        var checks = 0
        assertEquals(ChildConfiguration(child, null, null), save(child, settings = null, plan = null) { checks++ })
        assertEquals(2, checks)
        assertEquals(before, fingerprint())
    }

    @Test fun quickQuantitySaveAdvancesFutureStampOnceAndIdenticalQuantityDoesNotWrite() = runBlocking {
        val child = repository.createChild("Quantity", AgeBand.AGES_7_TO_9, 3)
        save(child)
        val future = System.currentTimeMillis() + 604_800_000L
        database.dao().upsertChild(checkNotNull(database.dao().getChild(child.id)).also { it.updatedAtMillis = future })
        val beforeOptional = rows("child_settings", "childId", child.id) + rows("memorization_plans", "childId", child.id)
        val sequence = database.syncDao().identity().sequence
        repository.savePlan(child.id, 4) {}
        assertEquals(future + 1, database.dao().getChild(child.id)?.updatedAtMillis)
        assertEquals(sequence + 1, database.syncDao().identity().sequence)
        assertEquals(beforeOptional, rows("child_settings", "childId", child.id) + rows("memorization_plans", "childId", child.id))
        val before = fingerprint()
        var checks = 0
        repository.savePlan(child.id, 4) { checks++ }
        assertEquals(2, checks)
        assertEquals(before, fingerprint())
    }

    @Test fun durableConfigurationAndSessionReopenWithTheSameIdentityAndRevisions() = runBlocking {
        val name = "profile-plan-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
            .addMigrations(QuranGardenDatabase.MIGRATION_1_2, QuranGardenDatabase.MIGRATION_2_3, QuranGardenDatabase.MIGRATION_3_4, QuranGardenDatabase.MIGRATION_4_5, QuranGardenDatabase.MIGRATION_5_6, QuranGardenDatabase.MIGRATION_6_7)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        var durable = open()
        var repo = QuranGardenRepository(durable)
        try {
            val child = repo.createChild("Saved", AgeBand.AGES_7_TO_9, 5)
            val session = SessionRecord(child.id, 114, 1, 1, "REPEAT", startedAtMillis = at.toEpochMilli())
            repo.saveSession(child.id, session)
            val saved = repo.saveChildProfileAndPlan(child.id, "Saved alias", AgeBand.AGES_10_TO_12, 4,
                settings(child.id), plan(child.id), catalog) {}
            val revisions = durable.syncDao().revisions().map {
                listOf(it.kind, it.childId, it.recordKey, it.counter, it.deviceId, it.updatedAtMillis, it.deleted)
            }
            val identity = durable.syncDao().identity()
            repo.close(); durable.close()
            durable = open(); repo = QuranGardenRepository(durable)
            assertEquals(saved, repo.getChildConfiguration(child.id))
            assertEquals(session, repo.getSession(child.id))
            assertEquals(revisions, durable.syncDao().revisions().map {
                listOf(it.kind, it.childId, it.recordKey, it.counter, it.deviceId, it.updatedAtMillis, it.deleted)
            })
            assertEquals(identity.familyId, durable.syncDao().identity().familyId)
            assertEquals(identity.deviceId, durable.syncDao().identity().deviceId)
            assertEquals(identity.sequence, durable.syncDao().identity().sequence)
            assertEquals(7, durable.openHelper.readableDatabase.version)
        } finally { repo.close(); durable.close(); context.deleteDatabase(name) }
    }

    private suspend fun save(child: ChildRecord, name: String = child.name, ageBand: AgeBand = child.ageBand,
        dailyAyahs: Int = child.dailyAyahs, settings: ChildSettings? = settings(child.id),
        plan: MemorizationPlan? = plan(child.id), guard: () -> Unit = {}): ChildConfiguration =
        repository.saveChildProfileAndPlan(child.id, name, ageBand, dailyAyahs, settings, plan, catalog, guard)

    private fun settings(id: String, language: AppLanguage? = AppLanguage.ENGLISH, avatar: String? = "leaf") =
        ChildSettings(ChildId.parse(id), language, avatar, Instant.EPOCH)

    private fun plan(id: String) = MemorizationPlan(childId = ChildId.parse(id), surah = 114,
        startAyah = 1, endAyah = 6, memorizationDaysMask = 0b0010101, reviewDaysMask = 0b1101010,
        weeklyTargetAyahs = 6, updatedAt = Instant.EPOCH)

    private suspend fun seedLearning(id: String) {
        repository.recordRecall(RecallEvidence("$id:owned-recall", ProgressKey(ChildId.parse(id), AyahKey(114, 1)),
            true, true, true, at))
        repository.saveSession(id, SessionRecord(id, 114, 2, 2, "REPEAT", repeatIndex = 1,
            startedAtMillis = at.toEpochMilli()))
    }

    private fun learningRows(id: String) = listOf("ayah_progress", "recall_attempts", "session_state",
        "garden_unlocks", "daily_journeys", "daily_journey_items", "habit_anchors", "companion_state")
        .associateWith { rows(it, "childId", id) }

    private fun ownedRows(id: String) = learningRows(id) + mapOf(
        "child_profiles" to rows("child_profiles", "id", id), "child_settings" to rows("child_settings", "childId", id),
        "memorization_plans" to rows("memorization_plans", "childId", id), "sync_revisions" to rows("sync_revisions", "childId", id))

    private fun fingerprint() = listOf("child_profiles", "ayah_progress", "recall_attempts", "session_state",
        "garden_unlocks", "daily_journeys", "daily_journey_items", "habit_anchors", "companion_state",
        "child_settings", "memorization_plans", "sync_identity", "sync_revisions").associateWith { rows(it) }

    private fun rows(table: String, ownerColumn: String? = null, id: String? = null): List<List<String?>> {
        val where = if (ownerColumn == null) "" else " WHERE $ownerColumn = ?"
        val args = if (id == null) emptyArray() else arrayOf(id)
        return database.openHelper.readableDatabase.query("SELECT * FROM $table$where ORDER BY 1, 2", args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add((0 until cursor.columnCount).map { column ->
                    if (cursor.isNull(column)) null else cursor.getString(column)
                })
            }
        }
    }

    private suspend fun rejects(block: suspend () -> Unit) {
        try { block(); fail("Expected the child configuration mutation to be refused.") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}

package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.journey.JourneyRepository
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.journey.CompanionSession
import com.qurangarden.core.journey.CompanionState
import com.qurangarden.core.journey.HabitAnchor
import com.qurangarden.core.journey.HabitAnchorType
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.model.ProgressKey
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** Opens the actual exported v1 schema through the additive migrations to the real v4 adapters. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class QuranGardenMigrationTest {
    private lateinit var context: Context
    private lateinit var name: String
    private var migrated: QuranGardenDatabase? = null
    private val childA = "12345678-abcd-4abc-8def-123456789abc"
    private val childB = "22345678-abcd-4abc-8def-123456789abc"
    private val at = Instant.parse("2026-10-07T09:00:00Z")

    @Before fun createVersionOneDatabase() {
        context = ApplicationProvider.getApplicationContext()
        name = "migration-v1-${UUID.randomUUID()}.db"
        val stream = checkNotNull(javaClass.getResourceAsStream("/database-v1.json"))
        val schema = JSONObject(stream.bufferedReader().use { it.readText() }).getJSONObject("database")
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { legacy ->
            legacy.execSQL("PRAGMA foreign_keys = ON")
            val entities = schema.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                legacy.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                entity.optJSONArray("indices")?.let { indices ->
                    for (i in 0 until indices.length()) legacy.execSQL(indices.getJSONObject(i)
                        .getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (index in 0 until setup.length()) legacy.execSQL(setup.getString(index))
            val millis = at.toEpochMilli()
            legacy.execSQL("INSERT INTO child_profiles VALUES(?,?,?,?,?)",
                arrayOf(childA, "Seed", "AGES_7_TO_9", millis - 100_000, 2))
            legacy.execSQL("INSERT INTO child_profiles VALUES(?,?,?,?,?)",
                arrayOf(childB, "Seed", "AGES_4_TO_6", millis - 90_000, 1))
            legacy.execSQL("INSERT INTO ayah_progress VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                arrayOf(childA, 2, 1, "STABLE", millis - 86_400_000, millis, millis,
                    3, 0, 0.0, millis + 86_400_000, millis, 1))
            legacy.execSQL("INSERT INTO ayah_progress VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                arrayOf(childB, 1, 1, "MEMORIZED", millis, millis, millis,
                    1, 0, 0.0, millis, millis, 1))
            legacy.execSQL("INSERT INTO recall_attempts VALUES(?,?,?,?,?,?,?,?)",
                arrayOf("legacy-a-event", childA, 2, 1, 1, 1, 1, millis))
            legacy.execSQL("INSERT INTO recall_attempts VALUES(?,?,?,?,?,?,?,?)",
                arrayOf("legacy-b-event", childB, 1, 1, 1, 1, 1, millis))
            legacy.execSQL("INSERT INTO session_state VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                arrayOf(childA, 2, 1, 1, "RECALL", 2, 0, 0, 0, millis - 60_000, null, 1))
            legacy.execSQL("INSERT INTO session_state VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                arrayOf(childB, 1, 1, 1, "VERIFY", 0, 1, 1, 0, millis - 30_000, null, 0))
            legacy.execSQL("INSERT INTO garden_unlocks VALUES(?,?,?)",
                arrayOf(childA, "verified-ayahs-1", "legacy-a-event"))
            legacy.version = 1
        }
    }

    @After fun cleanup() {
        migrated?.close()
        context.deleteDatabase(name)
    }

    @Test fun additiveMigrationPreservesAliasesPlansHistoryAndAssistanceFlags() = runBlocking {
        val db = openMigrated()
        val family = QuranGardenRepository(db)
        assertEquals(2, family.listChildren().size)
        assertEquals("Seed", family.getChild(childA)?.name)
        assertEquals("Seed", family.getChild(childB)?.name)
        assertEquals(2, family.getChild(childA)?.dailyAyahs)
        assertEquals(1, family.getChild(childB)?.dailyAyahs)
        val progress = checkNotNull(family.getProgress(childA, 2, 1))
        assertEquals(MemorizationStatus.STABLE, progress.status)
        assertEquals(3, progress.successfulRecallCount)
        assertEquals(at.plusSeconds(86400), progress.nextReviewAt)
        assertEquals(1, db.dao().listAttempts(childA).size)
        assertEquals("legacy-a-event", db.dao().listAttempts(childA).single().eventId)
        assertEquals(2, family.getSession(childA)?.repeatIndex)
        assertTrue(checkNotNull(family.getSession(childA)).textRevealed)
        assertFalse(checkNotNull(family.getSession(childB)).textRevealed)
        assertEquals("VERIFY", family.getSession(childB)?.step)
        assertEquals(listOf("verified-ayahs-1"), family.unlocks(childA))
        assertEquals(7, db.openHelper.readableDatabase.version)
        assertNull(family.getChildConfiguration(childA)?.settings)
        assertNull(family.getChildConfiguration(childA)?.plan)
        assertNull(family.getChildConfiguration(childB)?.settings)
        assertNull(family.getChildConfiguration(childB)?.plan)
    }

    @Test fun migrationCreatesEmptyNewTablesWithoutSeedingOrLosingRecallDeduplication() = runBlocking {
        val db = openMigrated()
        val store = journeys(db)
        assertTrue(store.list(childA).isEmpty())
        assertTrue(store.list(childB).isEmpty())
        assertTrue(store.anchors(childA).isEmpty())
        assertNull(store.companion(childA))
        val family = QuranGardenRepository(db)
        val replay = family.recordRecall(RecallEvidence("legacy-a-event",
            ProgressKey(ChildId.parse(childA), AyahKey(2, 1)), true, true, true, at))
        assertFalse(replay.applied)
        assertEquals(3, replay.progress.successfulRecallCount)
        assertEquals(1, db.dao().countAttempts(childA))
        assertEquals(listOf("verified-ayahs-1"), replay.gardenRuleIds)
    }

    @Test fun upsertingAProfilePreservesOwnedRowsAndCascadeDeletionRemainsScoped() = runBlocking {
        val db = openMigrated()
        val store = journeys(db)
        val aJourney = store.today(childA, JourneyType.MORNING)
        val bJourney = store.today(childB, JourneyType.MORNING)
        for (id in listOf(childA, childB)) {
            store.saveAnchor(id, HabitAnchor(UUID.randomUUID(), ChildId.parse(id), HabitAnchorType.AFTER_BREAKFAST,
                "بعد الإفطار", "After breakfast", journeyType = JourneyType.MORNING))
            store.saveCompanion(id, CompanionState(CompanionSession(ChildId.parse(id),
                CompanionMode.BEDTIME, listOf(AyahKey(1, 1)))))
        }
        val child = checkNotNull(db.dao().getChild(childA))
        child.name = "Updated seed"
        db.dao().upsertChild(child)
        assertNotNull(db.dao().getProgress(childA, 2, 1))
        assertEquals(1, db.dao().countAttempts(childA))
        assertNotNull(store.get(aJourney.key))
        assertEquals(1, store.anchors(childA).size)
        assertNotNull(store.companion(childA))
        QuranGardenRepository(db).deleteChild(childA)
        assertNull(store.get(aJourney.key))
        assertTrue(store.anchors(childA).isEmpty())
        assertNull(store.companion(childA))
        assertEquals(bJourney, store.get(bJourney.key))
        assertEquals(1, store.anchors(childB).size)
        assertNotNull(store.companion(childB))
        assertNotNull(db.dao().getProgress(childB, 1, 1))
        assertEquals(1, db.dao().countAttempts(childB))
    }

    @Test fun migratedFileReopensWithoutRerunningMigrationOrResettingNewData() = runBlocking {
        var db = openMigrated()
        val plan = journeys(db).today(childA, JourneyType.EVENING)
        db.close()
        migrated = null
        db = openMigrated()
        assertEquals(plan, journeys(db).get(plan.key))
        assertEquals(3, checkNotNull(db.dao().getProgress(childA, 2, 1)).successfulRecallCount)
        assertEquals(1, db.dao().countAttempts(childA))
        assertEquals(2, db.dao().listChildren().size)
    }

    private fun openMigrated(): QuranGardenDatabase = Room.databaseBuilder(context,
        QuranGardenDatabase::class.java, name)
        .addMigrations(QuranGardenDatabase.MIGRATION_1_2, QuranGardenDatabase.MIGRATION_2_3, QuranGardenDatabase.MIGRATION_3_4, QuranGardenDatabase.MIGRATION_4_5, QuranGardenDatabase.MIGRATION_5_6, QuranGardenDatabase.MIGRATION_6_7)
        .allowMainThreadQueries().build().also { migrated = it }

    private fun journeys(db: QuranGardenDatabase) = JourneyRepository(db,
        Clock.fixed(at, ZoneId.of("UTC")), ZoneId.of("Africa/Cairo"))
}

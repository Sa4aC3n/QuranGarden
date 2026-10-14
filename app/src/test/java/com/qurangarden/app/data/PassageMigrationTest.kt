package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.journey.JourneyRepository
import com.qurangarden.core.journey.JourneyKey
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.model.ChildId
import java.security.MessageDigest
import java.time.LocalDate
import java.time.Instant
import java.util.UUID
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import kotlinx.coroutines.runBlocking

/** Historical v3 bytes are the real checked compiler export; no fixture reclassifies single ayahs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class PassageMigrationTest {
    private lateinit var context: Context
    private lateinit var name: String
    private var database: QuranGardenDatabase? = null
    private lateinit var beforeRows: Map<String, List<List<String?>>>
    private lateinit var beforeDefinitions: Map<String, String>
    private lateinit var tableNames: List<String>
    private val child = "12345678-abcd-4abc-8def-123456789abc"
    private val family = "22345678-abcd-4abc-8def-123456789abc"
    private val device = "32345678-abcd-4abc-8def-123456789abc"
    private val at = Instant.parse("2026-10-12T09:00:00Z").toEpochMilli()

    @Before fun historicalFile() {
        context = ApplicationProvider.getApplicationContext()
        name = "passage-v3-${UUID.randomUUID()}.db"
        val bytes = checkNotNull(javaClass.getResourceAsStream("/database-v3.json")).use { it.readBytes() }
        assertEquals("8002ef59974d018aa8291a2e2df057c1b34ff6a45c45204c465de45576c1b1bf",
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val schema = JSONObject(bytes.toString(Charsets.UTF_8)).getJSONObject("database")
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { legacy ->
            legacy.execSQL("PRAGMA foreign_keys = ON")
            val entities = schema.getJSONArray("entities")
            tableNames = (0 until entities.length()).map { index ->
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                legacy.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                entity.optJSONArray("indices")?.let { indices ->
                    for (i in 0 until indices.length()) legacy.execSQL(indices.getJSONObject(i)
                        .getString("createSql").replace("\${TABLE_NAME}", table))
                }
                table
            }
            assertEquals(13, tableNames.size)
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) legacy.execSQL(setup.getString(i))
            fun insert(table: String, vararg values: Any?) = legacy.execSQL(
                "INSERT INTO $table VALUES(${values.joinToString(",") { "?" }})", values)
            insert("child_profiles", child, "Original", "AGES_7_TO_9", at - 100_000, at, 2)
            insert("ayah_progress", child, 1, 1, "MEMORIZED", at, at, at, 1, 0, 0.0, at, at, 1)
            insert("recall_attempts", "old-single", child, 1, 1, 1, 1, 1, at)
            insert("session_state", child, 1, 1, 1, "COMPLETE", 0, 1, 1, 1, at - 100, at, 0)
            insert("garden_unlocks", child, "verified-ayahs-1", "old-single")
            insert("daily_journeys", child, "2026-10-12", "MORNING", "UTC", at - 100, 0, 1, 1, at)
            insert("daily_journey_items", child, "2026-10-12", "MORNING", 0, "LINK", "[[1,1]]",
                "COMPLETED", null, null, at, "[\"old-single\"]")
            insert("child_settings", child, "en", "flower", at)
            insert("memorization_plans", child, 1, 1, 7, 127, 127, 5, 1, at)
            insert("sync_identity", 1, family, device, 10, 0)
            val revisions = listOf("CHILD" to child, "PROGRESS" to "$child:1:1", "ATTEMPT" to "old-single",
                "SESSION" to child, "UNLOCK" to "$child:verified-ayahs-1",
                "JOURNEY" to "$child:2026-10-12:MORNING", "JOURNEY_ITEM" to "$child:2026-10-12:MORNING:0",
                "CHILD_SETTINGS" to child, "MEMORIZATION_PLAN" to child)
            revisions.forEachIndexed { index, (kind, key) ->
                insert("sync_revisions", kind, child, key, index + 1, device, at, 0)
            }
            legacy.version = 3
            beforeRows = tableNames.associateWith { table ->
                legacy.rawQuery("SELECT * FROM $table ORDER BY 1, 2", null).use { cursor ->
                    buildList { while (cursor.moveToNext()) add((0 until cursor.columnCount).map {
                        if (cursor.isNull(it)) null else cursor.getString(it)
                    }) }
                }
            }
            beforeDefinitions = tableNames.associateWith { table ->
                legacy.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table))
                    .use { cursor -> check(cursor.moveToFirst()); cursor.getString(0) }
            }
        }
    }

    @After fun cleanup() { database?.close(); context.deleteDatabase(name) }

    @Test fun threeToFourAddsOnlyEmptyPassageAndExerciseTablesAndPreservesAllThirteenTableRowsAndDefinitions() {
        val db = open()
        assertEquals(7, db.openHelper.readableDatabase.version)
        assertEquals(beforeRows, tableNames.associateWith { rows(db, it) })
        assertEquals(beforeDefinitions, tableNames.associateWith { table ->
            db.openHelper.readableDatabase.query("SELECT sql FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(table)).use { cursor -> check(cursor.moveToFirst()); cursor.getString(0).replace(" passageRecallTargets TEXT NOT NULL DEFAULT '[]',", "") }
        })
        assertEquals("[]", db.openHelper.readableDatabase.query("SELECT passageRecallTargets FROM daily_journey_items").use {
            check(it.moveToFirst()); it.getString(0)
        })
        assertTrue(db.passageRecallDao().list(child).isEmpty())
        assertTrue(db.exerciseAttemptDao().list(child).isEmpty())
        assertEquals(22, db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT IN ('room_master_table','android_metadata','sqlite_sequence')"
        ).use { it.count })
        assertTrue(db.syncDao().revisions().none { it.kind in setOf("PASSAGE_ATTEMPT", "EXERCISE_ATTEMPT") })
    }

    @Test fun historicalCompletedLinkRemainsReadableAndIsNotConvertedIntoPassageProof() = runBlocking {
        val db = open()
        val store = JourneyRepository(db)
        val key = JourneyKey(ChildId.parse(child), LocalDate.parse("2026-10-12"), JourneyType.MORNING)
        val old = checkNotNull(store.get(key))
        assertEquals(setOf("old-single"), old.items.single().evidenceEventIds)
        assertEquals(old, store.completeFromStoredRecall(key, 0))
        assertTrue(PassageRecallRepository(db).list(child).isEmpty())
        assertEquals(1, db.dao().getProgress(child, 1, 1)!!.successfulRecallCount)
    }

    @Test fun newPassageForeignKeyAndChildCascadeAreEnforcedAfterTheMigration() {
        val db = open()
        fun row(owner: String) = PassageAttemptEntity().also {
            it.eventId = "new-proof"; it.childId = owner; it.kind = "CONTINUOUS"
            it.surah = 1; it.startAyah = 1; it.endAyah = 2; it.anchorAyah = 2
            it.hiddenText = true; it.continuous = true; it.succeeded = true; it.parentConfirmed = true
            it.occurredAtMillis = at
        }
        try {
            db.passageRecallDao().insert(row(UUID.randomUUID().toString()))
            fail("A passage without an owning child must fail its FK")
        } catch (_: android.database.sqlite.SQLiteConstraintException) { }
        db.passageRecallDao().insert(row(child))
        assertEquals(1, db.passageRecallDao().list(child).size)
        db.dao().deleteChild(child)
        assertNull(db.passageRecallDao().get("new-proof"))
    }

    @Test fun newExerciseForeignKeyAndChildCascadeAreEnforcedAfterTheSameAdditiveMigration() {
        val db = open()
        fun row(owner: String) = ExerciseAttemptEntity().also {
            it.exerciseId = "migration-practice"; it.childId = owner; it.sessionId = UUID.randomUUID().toString()
            it.kind = "NEXT_AYAH"; it.surah = 1; it.startAyah = 1; it.endAyah = 1
            it.correctItems = 1; it.totalItems = 1; it.selectedChoiceId = "ayah-1-2"; it.occurredAtMillis = at
        }
        try {
            db.exerciseAttemptDao().insert(row(UUID.randomUUID().toString()))
            fail("An exercise without an owning child must fail its FK")
        } catch (_: android.database.sqlite.SQLiteConstraintException) { }
        db.exerciseAttemptDao().insert(row(child))
        assertEquals(1, db.exerciseAttemptDao().list(child).size)
        db.dao().deleteChild(child)
        assertNull(db.exerciseAttemptDao().get("migration-practice"))
        assertTrue(db.syncDao().revisions().single { it.kind == "EXERCISE_ATTEMPT" }.deleted)
    }

    @Test fun migratedFileReopensWithTheSameIdentityHistoryAndPassageTracking() {
        var db = open()
        db.passageRecallDao().insert(PassageAttemptEntity().also {
            it.eventId = "new-proof"; it.childId = child; it.kind = "PREVIOUS_TO_CURRENT"
            it.surah = 1; it.startAyah = 1; it.endAyah = 2; it.anchorAyah = 2
            it.hiddenText = true; it.continuous = true; it.succeeded = true; it.parentConfirmed = true
            it.occurredAtMillis = at
        })
        val expected = (tableNames + "passage_attempts").associateWith { rows(db, it) }
        db.close(); database = null
        db = open()
        assertEquals(expected, expected.keys.associateWith { rows(db, it) })
        assertEquals(family, db.syncDao().identity().familyId)
        assertEquals(device, db.syncDao().identity().deviceId)
        assertEquals(1, db.passageRecallDao().list(child).size)
        assertEquals(1, db.dao().countAttempts(child))
    }

    private fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
        .addMigrations(QuranGardenDatabase.MIGRATION_3_4, QuranGardenDatabase.MIGRATION_4_5, QuranGardenDatabase.MIGRATION_5_6, QuranGardenDatabase.MIGRATION_6_7).addCallback(QuranGardenDatabase.CALLBACK)
        .allowMainThreadQueries().build().also { database = it }

    private fun rows(db: QuranGardenDatabase, table: String): List<List<String?>> =
        db.openHelper.readableDatabase.query("SELECT * FROM $table ORDER BY 1, 2").use { cursor ->
            buildList { while (cursor.moveToNext()) add((0 until cursor.columnCount).filter {
                cursor.getColumnName(it) != "passageRecallTargets"
            }.map { if (cursor.isNull(it)) null else cursor.getString(it) }) }
        }
}

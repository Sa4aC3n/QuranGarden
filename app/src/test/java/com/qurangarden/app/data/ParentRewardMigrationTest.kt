package com.qurangarden.app.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.core.learning.ParentRewardDraft
import com.qurangarden.core.learning.ParentRewardKind
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ProgressKey
import java.security.MessageDigest
import java.time.Instant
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

/** Opens the actual compiler-exported v4 file; historical learning is never replayed as stars. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ParentRewardMigrationTest {
    private lateinit var context: Context
    private lateinit var name: String
    private var database: QuranGardenDatabase? = null
    private lateinit var originalColumns: Map<String, List<String>>
    private lateinit var originalRows: Map<String, List<List<String?>>>
    private lateinit var originalDefinitions: Map<String, String>
    private lateinit var originalColumnDefinitions: Map<String, List<List<String?>>>
    private val child = "12345678-abcd-4abc-8def-123456789abc"
    private val family = "22345678-abcd-4abc-8def-123456789abc"
    private val device = "32345678-abcd-4abc-8def-123456789abc"
    private val habit = "42345678-abcd-4abc-8def-123456789abc"
    private val exerciseSession = "52345678-abcd-4abc-8def-123456789abc"
    private val at = Instant.parse("2026-10-12T09:00:00Z")
    private val newTables = listOf("parent_reward_definitions", "parent_reward_grants",
        "parent_reward_redemptions", "parent_reward_decisions", "garden_customizations")

    @Before fun historicalVersionFourFile() {
        context = ApplicationProvider.getApplicationContext()
        name = "parent-reward-v4-${UUID.randomUUID()}.db"
        val bytes = checkNotNull(javaClass.getResourceAsStream("/database-v4.json")).use { it.readBytes() }
        assertEquals("4a02791fd6c44d0b65c841d585fce58406507224441c7ae114933dc0778ab412",
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val schema = JSONObject(bytes.toString(Charsets.UTF_8)).getJSONObject("database")
        assertEquals(4, schema.getInt("version"))
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { legacy ->
            legacy.execSQL("PRAGMA foreign_keys = ON")
            val entities = schema.getJSONArray("entities")
            originalColumns = (0 until entities.length()).associate { index ->
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                legacy.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                entity.optJSONArray("indices")?.let { indices ->
                    for (i in 0 until indices.length()) legacy.execSQL(indices.getJSONObject(i)
                        .getString("createSql").replace("\${TABLE_NAME}", table))
                }
                val fields = entity.getJSONArray("fields")
                table to (0 until fields.length()).map { fields.getJSONObject(it).getString("columnName") }
            }
            assertEquals(15, originalColumns.size)
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) legacy.execSQL(setup.getString(i))
            fun insert(table: String, vararg values: Any?) = legacy.execSQL(
                "INSERT INTO $table VALUES(${values.joinToString(",") { "?" }})", values)
            val time = at.toEpochMilli()
            insert("child_profiles", child, "Original", "AGES_7_TO_9", time - 100_000, time, 2)
            insert("ayah_progress", child, 1, 1, "MEMORIZED", time, time, time, 1, 0, 0.0,
                time, time, 1)
            insert("recall_attempts", "historical-single", child, 1, 1, 1, 1, 1, time)
            insert("session_state", child, 1, 1, 1, "COMPLETE", 0, 1, 1, 1, time - 100, time, 0)
            insert("garden_unlocks", child, "verified-ayahs-1", "historical-single")
            insert("daily_journeys", child, "2026-10-12", "MORNING", "UTC", time - 100, 0, 1, 1, time)
            insert("daily_journey_items", child, "2026-10-12", "MORNING", 0, "LINK", "[[1,1]]",
                "COMPLETED", null, null, time, "[\"historical-single\"]")
            insert("habit_anchors", child, habit, "AFTER_BREAKFAST", "بعد الفطور", "After breakfast",
                480, 1, "MORNING")
            insert("companion_state", child, "BEDTIME", "[[1,1],[1,2]]", 3, 1, 2)
            insert("child_settings", child, "en", "flower", time)
            insert("memorization_plans", child, 1, 1, 7, 127, 127, 5, 1, time)
            insert("passage_attempts", "historical-passage", child, "CONTINUOUS", 1, 1, 2, 2,
                1, 1, 0, 1, 1, time + 1)
            insert("exercise_attempts", "historical-practice", child, exerciseSession, "NEXT_AYAH",
                1, 1, 1, 1, 1, 0, 0, 0, "ayah-1-2", "[]", time + 2)
            insert("sync_identity", 1, family, device, 20, 0)
            val revisions = listOf("CHILD" to child, "PROGRESS" to "$child:1:1",
                "ATTEMPT" to "historical-single", "SESSION" to child,
                "UNLOCK" to "$child:verified-ayahs-1", "JOURNEY" to "$child:2026-10-12:MORNING",
                "JOURNEY_ITEM" to "$child:2026-10-12:MORNING:0", "HABIT" to "$child:$habit",
                "COMPANION" to child, "CHILD_SETTINGS" to child, "MEMORIZATION_PLAN" to child,
                "PASSAGE_ATTEMPT" to "historical-passage", "EXERCISE_ATTEMPT" to "historical-practice")
            revisions.forEachIndexed { index, (kind, key) ->
                insert("sync_revisions", kind, child, key, index + 1, device,
                    time + if (kind == "PASSAGE_ATTEMPT") 1 else if (kind == "EXERCISE_ATTEMPT") 2 else 0, 0)
            }
            legacy.version = 4
            originalRows = originalColumns.mapValues { (table, columns) ->
                legacy.rawQuery(select(table, columns), null).use(::cursorRows)
            }
            originalDefinitions = originalColumns.keys.associateWith { table ->
                legacy.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table))
                    .use { cursor -> check(cursor.moveToFirst()); cursor.getString(0) }
            }
            originalColumnDefinitions = originalColumns.keys.associateWith { table ->
                legacy.rawQuery("PRAGMA table_info($table)", null).use(::cursorRows)
            }
        }
    }

    @After fun cleanup() { database?.close(); context.deleteDatabase(name) }

    @Test fun fourToFivePreservesEveryHistoricalValueAndOnlyAddsOptionalTablesAndTargetColumn() = runBlocking {
        val db = open()
        assertEquals(7, db.openHelper.readableDatabase.version)
        assertEquals(originalRows, originalColumns.mapValues { (table, columns) -> rows(db, table, columns) })
        originalDefinitions.filterKeys { it != "daily_journey_items" }.forEach { (table, definition) ->
            assertEquals(table, definition, db.openHelper.readableDatabase.query(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table))
                .use { cursor -> check(cursor.moveToFirst()); cursor.getString(0) })
        }
        originalColumnDefinitions.forEach { (table, columns) ->
            val current = db.openHelper.readableDatabase.query("PRAGMA table_info($table)").use(::cursorRows)
            assertEquals(table, columns, current.take(columns.size))
            assertEquals(table, columns.size + if (table == "daily_journey_items") 1 else 0, current.size)
        }
        db.openHelper.readableDatabase.query("PRAGMA table_info(daily_journey_items)").use { cursor ->
            assertTrue(cursor.moveToLast())
            assertEquals("passageRecallTargets", cursor.getString(cursor.getColumnIndexOrThrow("name")))
            assertEquals("TEXT", cursor.getString(cursor.getColumnIndexOrThrow("type")))
            assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow("notnull")))
            assertEquals("'[]'", cursor.getString(cursor.getColumnIndexOrThrow("dflt_value")))
        }
        assertEquals(listOf(listOf("[]")), rows(db, "daily_journey_items", listOf("passageRecallTargets")))
        assertEquals(22, db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT IN ('room_master_table','android_metadata','sqlite_sequence')"
        ).use { it.count })
        newTables.forEach { assertTrue(it, rows(db, it).isEmpty()) }
        assertEquals(0, ParentRewardRepository(db).wallet(child).totalEarnedStars)
        assertEquals(20L, db.syncDao().identity().sequence)
        assertEquals(family, db.syncDao().identity().familyId)
        assertEquals(device, db.syncDao().identity().deviceId)
        assertTrue(db.syncDao().revisions().none { it.kind.startsWith("REWARD_") || it.kind == "GARDEN_CUSTOMIZATION" })
    }

    @Test fun historicalPassageExerciseAndSingleAyahStayDistinctWithoutAnyBackfilledGrant() = runBlocking {
        val db = open()
        assertEquals("historical-single", db.dao().getAttempt(child, "historical-single")!!.eventId)
        assertEquals(1, db.dao().getProgress(child, 1, 1)!!.successfulRecallCount)
        assertEquals(listOf("historical-passage"), db.passageRecallDao().list(child).map { it.eventId })
        assertEquals(listOf("historical-practice"), db.exerciseAttemptDao().list(child).map { it.exerciseId })
        assertEquals(listOf(listOf("[\"historical-single\"]", "[]")), rows(db, "daily_journey_items",
            listOf("evidenceEventIds", "passageRecallTargets")))
        assertTrue(ParentRewardRepository(db).wallet(child).grants.isEmpty())
        QuranGardenRepository(db).recordRecall(RecallEvidence("actual-new-credit",
            ProgressKey(ChildId.parse(child), AyahKey(1, 1)), true, true, true, at.plusSeconds(86_400)))
        val wallet = ParentRewardRepository(db).wallet(child)
        assertEquals(1, wallet.totalEarnedStars)
        assertEquals("actual-new-credit", wallet.grants.single().recallEventId)
        assertEquals(2, wallet.grants.single().creditedRecallCount)
        assertEquals(1, db.passageRecallDao().list(child).size)
        assertEquals(1, db.exerciseAttemptDao().list(child).size)
    }

    @Test fun migratedFiveReopensWithUnchangedIdentityHistoryAndDurableNewLedgers() = runBlocking {
        var db = open()
        populateNewTables(db)
        val columns = allTableColumns(db)
        val expected = columns.mapValues { (table, names) -> rows(db, table, names) }
        db.close(); database = null
        db = open()
        assertEquals(expected, columns.mapValues { (table, names) -> rows(db, table, names) })
        assertEquals(family, db.syncDao().identity().familyId)
        assertEquals(device, db.syncDao().identity().deviceId)
        assertFalse(db.syncDao().identity().suppressTracking)
        assertEquals(1, ParentRewardRepository(db).wallet(child).totalEarnedStars)
        assertEquals("verified-ayahs-1", GardenCustomizationRepository(db).customization(child))
    }

    @Test fun eachNewTableRejectsOrphanChildrenAndAllFiveCascadeWithDurableDeletionRevisions() = runBlocking {
        val db = open()
        populateNewTables(db)
        val missing = UUID.randomUUID().toString()
        val sql = db.openHelper.writableDatabase
        val orphanRows = listOf(
            "INSERT INTO parent_reward_definitions VALUES(?,?,'CUSTOM','Orphan',1,1,?)" to
                arrayOf<Any>(UUID.randomUUID().toString(), missing, at.toEpochMilli()),
            "INSERT INTO parent_reward_grants VALUES(?,?,?,1,1,1,1,?)" to
                arrayOf<Any>("$missing:credited-recall:orphan", missing, "orphan", at.toEpochMilli()),
            "INSERT INTO parent_reward_redemptions VALUES(?, ?, ?, 'CUSTOM', 'Orphan', 1, ?, ?)" to
                arrayOf<Any>(UUID.randomUUID().toString(), missing, UUID.randomUUID().toString(),
                    "[\"$missing:credited-recall:orphan\"]", at.toEpochMilli()),
            "INSERT INTO parent_reward_decisions VALUES(?, ?, ?, 'APPROVE', ?, NULL)" to
                arrayOf<Any>(UUID.randomUUID().toString(), missing, UUID.randomUUID().toString(), at.toEpochMilli()),
            "INSERT INTO garden_customizations VALUES(?, NULL, ?)" to arrayOf<Any>(missing, at.toEpochMilli()))
        orphanRows.forEach { (query, args) ->
            try { sql.execSQL(query, args); fail("An owned reward row needs a real child FK") }
            catch (failure: SQLiteConstraintException) { assertTrue(failure.message.orEmpty().contains("FOREIGN KEY")) }
        }
        newTables.forEach { assertEquals(it, 1, rows(db, it).size) }
        QuranGardenRepository(db).deleteChild(child)
        newTables.forEach { assertTrue(it, rows(db, it).isEmpty()) }
        assertTrue(db.passageRecallDao().list(child).isEmpty())
        assertTrue(db.exerciseAttemptDao().list(child).isEmpty())
        val erased = db.syncDao().revisions().filter { it.deleted }.map { it.kind }.toSet()
        assertTrue(erased.containsAll(setOf("CHILD", "REWARD_DEFINITION", "REWARD_GRANT",
            "REWARD_REDEMPTION", "REWARD_DECISION", "GARDEN_CUSTOMIZATION", "PASSAGE_ATTEMPT", "EXERCISE_ATTEMPT")))
    }

    @Test fun nativeImmutableLedgerGuardsRejectRawPayloadUpdatesWithoutChangingRevisions() = runBlocking {
        val db = open()
        populateNewTables(db)
        val before = (newTables + "sync_identity" + "sync_revisions").associateWith { rows(db, it) }
        val sql = db.openHelper.writableDatabase
        listOf("UPDATE parent_reward_grants SET creditedRecallCount = 99",
            "UPDATE parent_reward_redemptions SET title = 'Changed immutable request'",
            "UPDATE parent_reward_decisions SET kind = 'CANCEL'").forEach { query ->
            try { sql.execSQL(query); fail("Raw SQL must not rewrite append-only reward evidence") }
            catch (_: SQLiteConstraintException) { }
        }
        assertEquals(before, before.keys.associateWith { rows(db, it) })
    }

    private suspend fun populateNewTables(db: QuranGardenDatabase) {
        QuranGardenRepository(db).recordRecall(RecallEvidence("actual-new-credit",
            ProgressKey(ChildId.parse(child), AyahKey(1, 1)), true, true, true, at.plusSeconds(86_400)))
        val rewards = ParentRewardRepository(db)
        val rewardId = UUID.randomUUID(); val requestId = UUID.randomUUID()
        rewards.saveDefinition(child, rewardId, ParentRewardDraft(ParentRewardKind.FAMILY_TIME, "Read together", 1),
            at.plusSeconds(86_401)) { }
        rewards.request(child, rewardId, requestId, at.plusSeconds(86_402)) { }
        rewards.approve(child, requestId, UUID.randomUUID(), at.plusSeconds(86_403)) { }
        GardenCustomizationRepository(db).selectCustomization(child, "verified-ayahs-1", at.plusSeconds(86_404)) { }
    }

    private fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
        .addMigrations(QuranGardenDatabase.MIGRATION_4_5, QuranGardenDatabase.MIGRATION_5_6, QuranGardenDatabase.MIGRATION_6_7).addCallback(QuranGardenDatabase.CALLBACK)
        .allowMainThreadQueries().build().also { database = it }

    private fun allTableColumns(db: QuranGardenDatabase) = (originalColumns.keys + newTables).associateWith { table ->
        db.openHelper.readableDatabase.query("PRAGMA table_info($table)").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name"))) }
        }
    }
    private fun rows(db: QuranGardenDatabase, table: String, columns: List<String>? = null): List<List<String?>> =
        db.openHelper.readableDatabase.query(if (columns == null) "SELECT * FROM $table ORDER BY 1, 2"
            else select(table, columns)).use(::cursorRows)
    private fun select(table: String, columns: List<String>) =
        "SELECT ${columns.joinToString(",")} FROM $table ORDER BY ${columns.indices.joinToString(",") { (it + 1).toString() }}"
    private fun cursorRows(cursor: android.database.Cursor): List<List<String?>> = buildList {
        while (cursor.moveToNext()) add((0 until cursor.columnCount).map { if (cursor.isNull(it)) null else cursor.getString(it) })
    }
}

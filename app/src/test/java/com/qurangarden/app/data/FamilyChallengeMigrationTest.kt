package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.core.journey.FamilyChallengeFocus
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

/** Historical v5 bytes come from the actual compiler; migration does not replay learning. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class FamilyChallengeMigrationTest {
    private lateinit var context: Context
    private lateinit var name: String
    private var database: QuranGardenDatabase? = null
    private lateinit var oldTables: List<String>
    private lateinit var oldRows: Map<String, List<List<String?>>>
    private lateinit var oldColumns: Map<String, List<List<String?>>>
    private lateinit var oldDefinitions: Map<String, String>
    private val child = "12345678-abcd-4abc-8def-123456789abc"
    private val family = "22345678-abcd-4abc-8def-123456789abc"
    private val device = "32345678-abcd-4abc-8def-123456789abc"
    private val at = Instant.parse("2030-01-01T09:00:00Z")

    @Before fun oldVersionFive() {
        context = ApplicationProvider.getApplicationContext()
        name = "challenge-v5-${UUID.randomUUID()}.db"
        val bytes = checkNotNull(javaClass.getResourceAsStream("/database-v5.json")).use { it.readBytes() }
        assertEquals("a989296ff9f1a9a54fd61cdd2d6f91f4966141879d167fddee918d120a56cd30",
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val schema = JSONObject(bytes.toString(Charsets.UTF_8)).getJSONObject("database")
        assertEquals(5, schema.getInt("version"))
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
            old.execSQL("PRAGMA foreign_keys=ON")
            val entities = schema.getJSONArray("entities")
            oldTables = (0 until entities.length()).map { index ->
                val entity = entities.getJSONObject(index); val table = entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices")
                if (indices != null) for (i in 0 until indices.length()) old.execSQL(indices.getJSONObject(i).getString("createSql").replace("\${TABLE_NAME}", table))
                table
            }
            assertEquals(20, oldTables.size)
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            val timestamp = at.toEpochMilli()
            old.execSQL("INSERT INTO sync_identity VALUES(1,?,?,12,0)", arrayOf(family, device))
            old.execSQL("INSERT INTO child_profiles VALUES(?,?,?,?,?,?)", arrayOf(child, "Original fixture", "AGES_7_TO_9", timestamp - 1000, timestamp, 3))
            old.execSQL("INSERT INTO recall_attempts VALUES(?,?,?,?,?,?,?,?)", arrayOf("actual", child, 1, 1, 1, 1, 1, timestamp))
            old.execSQL("INSERT INTO ayah_progress VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)", arrayOf(child, 1, 1, "MEMORIZED", timestamp, timestamp, timestamp, 1, 0, 0.0, timestamp + 86_400_000, timestamp, 1))
            old.execSQL("INSERT INTO parent_reward_grants VALUES(?,?,?,?,?,?,?,?)", arrayOf("$child:credited-recall:actual", child, "actual", 1, 1, 1, 1, timestamp))
            oldColumns = oldTables.associateWith { table -> old.rawQuery("PRAGMA table_info($table)", null).use { c ->
                buildList { while (c.moveToNext()) add((0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }) }
            } }
            oldDefinitions = oldTables.associateWith { table -> old.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { c -> c.moveToFirst(); c.getString(0) } }
            oldRows = oldTables.filter { it != "sync_revisions" }.associateWith { table -> old.rawQuery("SELECT * FROM $table", null).use { c ->
                buildList { while (c.moveToNext()) add((0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }) }
            } }
            old.version = 5
        }
    }
    @After fun close() { database?.close(); context.deleteDatabase(name) }
    private fun open(): QuranGardenDatabase = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
        .addMigrations(QuranGardenDatabase.MIGRATION_5_6, QuranGardenDatabase.MIGRATION_6_7).addCallback(QuranGardenDatabase.CALLBACK)
        .allowMainThreadQueries().build().also { database = it }
    private fun rows(db: QuranGardenDatabase, sql: String): List<List<String?>> = db.openHelper.readableDatabase.query(sql).use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }) }
    }

    @Test fun additiveMigrationRetainsAllTwentyHistoricalTableColumnsDefinitionsAndOwnedRows() {
        val db = open()
        assertEquals(7, db.openHelper.readableDatabase.version)
        oldTables.forEach { table ->
            assertEquals(table, oldColumns.getValue(table), rows(db, "PRAGMA table_info($table)"))
            assertEquals(table, oldDefinitions.getValue(table), rows(db, "SELECT sql FROM sqlite_master WHERE type='table' AND name='$table'").single().single())
        }
        oldRows.forEach { (table, expected) -> assertEquals(table, expected, rows(db, "SELECT * FROM $table")) }
        assertTrue(rows(db, "SELECT * FROM family_challenge_ledgers").isEmpty())
        assertTrue(rows(db, "PRAGMA foreign_key_list(family_challenge_ledgers)").isEmpty())
        assertEquals(1, db.parentRewardDao().grants(child).size)
    }

    @Test fun RestartPreservesFamilyAuthorityLedgerAndLearningWithoutDuplicateClockWrites() = runBlocking {
        var db = open()
        val repo = FamilyChallengeRepository(db, db.familyChallengeDao())
        repo.create(UUID.fromString(family), child, UUID.randomUUID(), FamilyChallengeFocus.VERIFIED_RECALL,
            7, 3, at.plusSeconds(1)) {}
        val before = db.familyChallengeDao().get(family)!!.ledger.copyOf()
        val sequence = db.syncDao().identity().sequence
        db.close(); database = null; db = open()
        assertArrayEquals(before, db.familyChallengeDao().get(family)!!.ledger)
        assertEquals(family, db.syncDao().identity().familyId); assertEquals(sequence, db.syncDao().identity().sequence)
        assertEquals(1, db.parentRewardDao().grants(child).size)
        assertEquals(1, db.dao().getProgress(child, 1, 1)!!.successfulRecallCount)
    }

    @Test fun foreignFamilySqlCannotInsertPrivateLedgerUnderAnotherAuthority() {
        val db = open()
        assertThrows(Exception::class.java) {
            db.familyChallengeDao().upsert(FamilyChallengeLedgerEntity().also {
                it.familyId = UUID.randomUUID().toString(); it.ledger = byteArrayOf(1)
            })
        }
        assertTrue(rows(db, "SELECT * FROM family_challenge_ledgers").isEmpty())
        assertEquals(12L, db.syncDao().identity().sequence)
    }
}

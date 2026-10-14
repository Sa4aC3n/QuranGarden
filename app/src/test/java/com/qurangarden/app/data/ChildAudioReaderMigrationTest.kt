package com.qurangarden.app.data

import android.content.Context
import android.database.Cursor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.journey.*
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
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

/** Actual compiler-exported v6 storage survives the additive reader migration unchanged. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ChildAudioReaderMigrationTest {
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

    @Before fun historicalVersionSix() {
        context = ApplicationProvider.getApplicationContext(); name = "reader-v6-${UUID.randomUUID()}.db"
        val bytes = checkNotNull(javaClass.getResourceAsStream("/database-v6.json")).use { it.readBytes() }
        assertEquals("0a5eadbeae20fb6c9dd808396578aeae60c6929179ac965d744375eaca5adbb0",
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val schema = JSONObject(bytes.toString(Charsets.UTF_8)).getJSONObject("database")
        assertEquals(6, schema.getInt("version"))
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
            old.execSQL("PRAGMA foreign_keys=ON")
            val entities = schema.getJSONArray("entities")
            oldTables = (0 until entities.length()).map { index ->
                val entity = entities.getJSONObject(index); val table = entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices")
                if (indices != null) for (i in 0 until indices.length()) {
                    old.execSQL(indices.getJSONObject(i).getString("createSql").replace("\${TABLE_NAME}", table))
                }
                table
            }
            assertEquals(21, oldTables.size)
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            val timestamp = at.toEpochMilli()
            old.execSQL("INSERT INTO sync_identity VALUES(1,?,?,12,0)", arrayOf(family, device))
            old.execSQL("INSERT INTO child_profiles VALUES(?,?,?,?,?,?)", arrayOf(child, "Original fixture", "AGES_7_TO_9", timestamp - 1000, timestamp, 3))
            old.execSQL("INSERT INTO child_settings VALUES(?,?,?,?)", arrayOf(child, "en", "flower", timestamp))
            old.execSQL("INSERT INTO recall_attempts VALUES(?,?,?,?,?,?,?,?)", arrayOf("actual", child, 1, 1, 1, 1, 1, timestamp))
            old.execSQL("INSERT INTO ayah_progress VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)", arrayOf(child, 1, 1, "MEMORIZED", timestamp, timestamp, timestamp, 1, 0, 0.0, timestamp + 86_400_000, timestamp, 1))
            old.execSQL("INSERT INTO parent_reward_grants VALUES(?,?,?,?,?,?,?,?)", arrayOf("$child:credited-recall:actual", child, "actual", 1, 1, 1, 1, timestamp))
            val ledger = FamilyChallengeLedger(UUID.fromString(family), challenges = listOf(FamilyChallenge(
                UUID.fromString("42345678-abcd-4abc-8def-123456789abc"), UUID.fromString(family), UUID.fromString(family),
                FamilyChallengeFocus.VERIFIED_RECALL, 7, 3, at)))
            old.execSQL("INSERT INTO family_challenge_ledgers VALUES(?,?,?)", arrayOf(family, FamilyChallengeCodec.encode(ledger), 1))
            oldColumns = oldTables.associateWith { table -> old.rawQuery("PRAGMA table_info($table)", null).use(::readRows) }
            oldDefinitions = oldTables.associateWith { table -> old.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { c -> c.moveToFirst(); c.getString(0) } }
            oldRows = oldTables.filter { it != "sync_revisions" }.associateWith { table -> old.rawQuery("SELECT * FROM $table", null).use(::readRows) }
            old.version = 6
        }
    }
    @After fun close() { database?.close(); context.deleteDatabase(name) }
    private fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
        .addMigrations(QuranGardenDatabase.MIGRATION_6_7).addCallback(QuranGardenDatabase.CALLBACK)
        .allowMainThreadQueries().build().also { database = it }
    private fun readRows(c: Cursor): List<List<String?>> = buildList {
        while (c.moveToNext()) add((0 until c.columnCount).map { index ->
            when (c.getType(index)) {
                Cursor.FIELD_TYPE_NULL -> null
                Cursor.FIELD_TYPE_BLOB -> "blob:" + Base64.getEncoder().encodeToString(c.getBlob(index))
                else -> c.getString(index)
            }
        })
    }
    private fun rows(db: QuranGardenDatabase, sql: String) = db.openHelper.readableDatabase.query(sql).use(::readRows)

    @Test fun migrationKeepsAllTwentyOneOldDefinitionsColumnsAndDataWithNoReaderSeed() {
        val db = open(); assertEquals(7, db.openHelper.readableDatabase.version)
        oldTables.forEach { table ->
            assertEquals(table, oldColumns.getValue(table), rows(db, "PRAGMA table_info($table)"))
            assertEquals(table, oldDefinitions.getValue(table), rows(db, "SELECT sql FROM sqlite_master WHERE type='table' AND name='$table'").single().single())
        }
        oldRows.forEach { (table, expected) -> assertEquals(table, expected, rows(db, "SELECT * FROM $table")) }
        assertTrue(rows(db, "SELECT * FROM child_audio_readers").isEmpty())
        assertEquals(12L, db.syncDao().identity().sequence)
        assertTrue(db.familyChallengeDao().get(family)!!.sharingDeferred)
    }

    @Test fun actualChoiceSurvivesRestartWhilePreviousSettingsLearningAndFamilyLedgerRemainUntouched() = runBlocking {
        var db = open(); val previous = db.familyChallengeDao().get(family)!!.ledger.copyOf()
        val saved = ChildAudioReaderRepository(db).save(child, AudioReader.SUDAIS, at.plusSeconds(1)) {}
        val sequence = db.syncDao().identity().sequence
        db.close(); database = null; db = open()
        assertEquals(saved, ChildAudioReaderRepository(db).selection(child))
        assertEquals(saved, QuranGardenRepository(db).getChildConfiguration(child)!!.audioReaderSelection)
        assertEquals("en", db.childProfilePlanDao().getSettings(child)!!.uiLanguageTag)
        assertEquals(1, db.dao().getProgress(child, 1, 1)!!.successfulRecallCount)
        assertEquals(1, db.parentRewardDao().grants(child).size)
        assertArrayEquals(previous, db.familyChallengeDao().get(family)!!.ledger)
        assertTrue(db.familyChallengeDao().get(family)!!.sharingDeferred)
        assertEquals(sequence, db.syncDao().identity().sequence)
    }

    @Test fun readerChildForeignKeyCascadesItsChoiceWhileFamilyOwnedChallengeIsPreserved() = runBlocking {
        val db = open(); val previous = db.familyChallengeDao().get(family)!!.ledger.copyOf()
        ChildAudioReaderRepository(db).save(child, AudioReader.SUDAIS, at.plusSeconds(1)) {}
        assertEquals(1, rows(db, "PRAGMA foreign_key_list(child_audio_readers)").size)
        db.dao().deleteChild(child)
        assertNull(db.childAudioReaderDao().selection(child))
        assertArrayEquals(previous, db.familyChallengeDao().get(family)!!.ledger)
        assertTrue(db.syncDao().revisions().single { it.kind == "CHILD_AUDIO_READER" && it.childId == child }.deleted)
    }
}

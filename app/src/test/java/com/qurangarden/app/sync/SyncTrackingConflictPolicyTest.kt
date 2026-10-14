package com.qurangarden.app.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.core.model.AgeBand
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SyncTrackingConflictPolicyTest {
    private lateinit var database: QuranGardenDatabase

    @Before fun setup() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            QuranGardenDatabase::class.java).addCallback(QuranGardenDatabase.CALLBACK)
            .allowMainThreadQueries().build()
    }

    @After fun teardown() { database.close() }

    @Test fun tombstonedOwnedRecordsCanBeRecreatedUnderEveryCallerConflictPolicy() = runBlocking {
        val sql = database.openHelper.writableDatabase
        for (policy in listOf("ABORT", "FAIL", "IGNORE", "REPLACE")) {
            val child = QuranGardenRepository(database).createChild("Synthetic $policy", AgeBand.AGES_7_TO_9)
            sql.execSQL("INSERT INTO child_settings VALUES(?, 'ar', NULL, 1)", arrayOf(child.id))
            sql.execSQL("DELETE FROM child_settings WHERE childId = ?", arrayOf(child.id))
            val before = database.syncDao().revisions().single {
                it.kind == "CHILD_SETTINGS" && it.childId == child.id }
            assertTrue(before.deleted)
            sql.execSQL("INSERT OR $policy INTO child_settings VALUES(?, 'en', NULL, 2)", arrayOf(child.id))
            val after = database.syncDao().revisions().single {
                it.kind == "CHILD_SETTINGS" && it.childId == child.id }
            assertFalse(after.deleted)
            assertEquals(before.counter + 1, after.counter)
            assertEquals(2L, after.updatedAtMillis)
            assertEquals(after.counter, database.syncDao().identity().sequence)
        }
    }

    @Test fun reopeningTrackingUpgradesLegacyTriggersWithoutChangingFamilyOrRevisionClock() = runBlocking {
        val child = QuranGardenRepository(database).createChild("Synthetic legacy", AgeBand.AGES_7_TO_9)
        val sql = database.openHelper.writableDatabase
        sql.execSQL("INSERT INTO child_settings VALUES(?, 'ar', NULL, 1)", arrayOf(child.id))
        sql.execSQL("DELETE FROM child_settings WHERE childId = ?", arrayOf(child.id))
        sql.execSQL("DROP TRIGGER qg_sync_child_settings_insert")
        sql.execSQL("""
            CREATE TRIGGER qg_sync_child_settings_insert AFTER INSERT ON child_settings
            BEGIN
              UPDATE sync_identity SET sequence = sequence + 1 WHERE id = 1;
              INSERT OR REPLACE INTO sync_revisions
              SELECT 'CHILD_SETTINGS', NEW.childId, NEW.childId, sequence, deviceId, NEW.updatedAtMillis, 0
              FROM sync_identity WHERE id = 1;
            END
        """.trimIndent())
        val before = database.syncDao().identity()
        SyncSchema.initialize(sql)
        val reopened = database.syncDao().identity()
        assertEquals(before.familyId, reopened.familyId)
        assertEquals(before.deviceId, reopened.deviceId)
        assertEquals(before.sequence, reopened.sequence)
        sql.execSQL("INSERT OR ABORT INTO child_settings VALUES(?, 'en', NULL, 2)", arrayOf(child.id))
        val revision = database.syncDao().revisions().single {
            it.kind == "CHILD_SETTINGS" && it.childId == child.id }
        assertFalse(revision.deleted)
        assertEquals(before.sequence + 1, revision.counter)
    }
}

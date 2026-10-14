package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ChildSettings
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

/** v2 fixtures use the immutable historical Room compiler export, not a recreated v3 schema. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ChildProfilePlanMigrationTest {
    private lateinit var context: Context
    private lateinit var name: String
    private var migrated: QuranGardenDatabase? = null
    private lateinit var before: Map<String, List<List<String?>>>
    private val childA = "12345678-abcd-4abc-8def-123456789abc"
    private val childB = "22345678-abcd-4abc-8def-123456789abc"
    private val family = "32345678-abcd-4abc-8def-123456789abc"
    private val device = "42345678-abcd-4abc-8def-123456789abc"
    private val habit = "52345678-abcd-4abc-8def-123456789abc"
    private val at = Instant.parse("2026-10-10T09:00:00Z").toEpochMilli()
    private val tables = listOf("child_profiles", "ayah_progress", "recall_attempts", "session_state",
        "garden_unlocks", "daily_journeys", "daily_journey_items", "habit_anchors", "companion_state",
        "sync_identity", "sync_revisions")

    @Before fun createRealVersionTwoFile() {
        context = ApplicationProvider.getApplicationContext()
        name = "migration-v2-${UUID.randomUUID()}.db"
        val bytes = checkNotNull(javaClass.getResourceAsStream("/database-v2.json")).use { it.readBytes() }
        assertEquals("cf17123c2ff3f4c11246afa5acfb8ae09bbed4564cb27088f76a9d375e920616",
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val schema = JSONObject(bytes.toString(Charsets.UTF_8)).getJSONObject("database")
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
            fun insert(table: String, vararg values: Any?) = legacy.execSQL(
                "INSERT INTO $table VALUES(${values.joinToString(",") { "?" }})", values)
            insert("child_profiles", childA, "بذرة", "AGES_7_TO_9", at - 100_000, at + 86_400_000, 2)
            insert("child_profiles", childB, "Other", "AGES_4_TO_6", at - 90_000, at, 5)
            insert("ayah_progress", childA, 114, 1, "STABLE", at - 86_400_000, at, at,
                3, 0, 0.0, at + 86_400_000, at, 1)
            insert("ayah_progress", childB, 114, 2, "NEW", null, null, null, 0, 0, 0.0, null, at, 1)
            insert("recall_attempts", "legacy-recall", childA, 114, 1, 1, 1, 1, at)
            insert("session_state", childA, 114, 2, 2, "RECALL", 2, 0, 0, 0, at - 60_000, null, 1)
            insert("garden_unlocks", childA, "verified-ayahs-1", "legacy-recall")
            insert("daily_journeys", childA, "2026-10-10", "MORNING", "Africa/Cairo", at, 0, 1, 1, null)
            insert("daily_journey_items", childA, "2026-10-10", "MORNING", 0, "OLD_REVIEW", "[[114,1]]",
                "PENDING", null, null, null, "[]")
            insert("habit_anchors", childA, habit, "AFTER_BREAKFAST", "بعد الفطور", "After breakfast", 480, 1, "MORNING")
            insert("companion_state", childA, "BEDTIME", "[[114,1],[114,2]]", 3, 1, 2)
            insert("sync_identity", 1, family, device, 42L, 0)
            val revisions = listOf(
                Triple("CHILD", childA, childA), Triple("CHILD", childB, childB),
                Triple("PROGRESS", childA, "$childA:114:1"), Triple("PROGRESS", childB, "$childB:114:2"),
                Triple("ATTEMPT", childA, "legacy-recall"), Triple("SESSION", childA, childA),
                Triple("UNLOCK", childA, "$childA:verified-ayahs-1"),
                Triple("JOURNEY", childA, "$childA:2026-10-10:MORNING"),
                Triple("JOURNEY_ITEM", childA, "$childA:2026-10-10:MORNING:0"),
                Triple("HABIT", childA, "$childA:$habit"), Triple("COMPANION", childA, childA))
            revisions.forEachIndexed { index, (kind, child, key) ->
                insert("sync_revisions", kind, child, key, index.toLong() + 1, device,
                    if (kind == "CHILD" && child == childA) at + 86_400_000 else at, 0)
            }
            legacy.version = 2
            before = tables.associateWith { table ->
                legacy.rawQuery("SELECT * FROM $table ORDER BY 1, 2", null).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add((0 until cursor.columnCount).map {
                            if (cursor.isNull(it)) null else cursor.getString(it)
                        })
                    }
                }
            }
        }
    }

    @After fun cleanup() { migrated?.close(); context.deleteDatabase(name) }

    @Test fun actualV2MigrationPreservesEveryHistoricalRowIdentityAndAbsentFallback() = runBlocking {
        val db = open()
        val repository = QuranGardenRepository(db)
        assertEquals(7, db.openHelper.readableDatabase.version)
        assertEquals(before, tables.associateWith { rows(db, it) })
        assertEquals(family, db.syncDao().identity().familyId)
        assertEquals(device, db.syncDao().identity().deviceId)
        assertEquals(42, db.syncDao().identity().sequence.toInt())
        assertFalse(db.syncDao().identity().suppressTracking)
        assertEquals("بذرة", repository.getChild(childA)?.name)
        assertEquals(2, repository.getChild(childA)?.dailyAyahs)
        assertEquals(5, repository.getChild(childB)?.dailyAyahs)
        for (child in listOf(childA, childB)) {
            val configuration = checkNotNull(repository.getChildConfiguration(child))
            assertNull(configuration.settings)
            assertNull(configuration.plan)
        }
        assertTrue(rows(db, "child_settings").isEmpty())
        assertTrue(rows(db, "memorization_plans").isEmpty())
        assertTrue(checkNotNull(repository.getSession(childA)).textRevealed)
    }

    @Test fun migratedConfigurationWritesAndChildDeletionRemainScopedWithoutErasingHistory() = runBlocking {
        val db = open()
        val repository = QuranGardenRepository(db)
        val otherBefore = listOf("child_profiles", "ayah_progress").associateWith {
            rows(db, it, if (it == "child_profiles") "id" else "childId", childB)
        }
        val learningBefore = tables.filter { it !in setOf("child_profiles", "sync_identity", "sync_revisions") }
            .associateWith { rows(db, it) }
        save(repository, childA)
        assertEquals(learningBefore, learningBefore.keys.associateWith { rows(db, it) })
        assertEquals(otherBefore, otherBefore.keys.associateWith {
            rows(db, it, if (it == "child_profiles") "id" else "childId", childB)
        })
        assertNotNull(repository.getChildConfiguration(childA)?.settings)
        assertNotNull(repository.getChildConfiguration(childA)?.plan)
        repository.deleteChild(childA)
        assertTrue(rows(db, "child_settings").isEmpty())
        assertTrue(rows(db, "memorization_plans").isEmpty())
        learningBefore.keys.forEach { assertTrue(rows(db, it, "childId", childA).isEmpty()) }
        assertEquals(otherBefore, otherBefore.keys.associateWith {
            rows(db, it, if (it == "child_profiles") "id" else "childId", childB)
        })
        assertTrue(db.syncDao().revisions().single { it.kind == "CHILD" && it.childId == childA }.deleted)
    }

    @Test fun migratedConfigurationAndTrackingReopenWithoutSeedingOrRerunningMigrations() = runBlocking {
        var db = open()
        val saved = save(QuranGardenRepository(db), childA)
        val expected = (tables + listOf("child_settings", "memorization_plans")).associateWith { rows(db, it) }
        db.close(); migrated = null
        db = open()
        assertEquals(saved, QuranGardenRepository(db).getChildConfiguration(childA))
        assertEquals(expected, expected.keys.associateWith { rows(db, it) })
        assertEquals(7, db.openHelper.readableDatabase.version)
    }

    @Test fun newOwnedTablesEnforceRealForeignKeysAfterMigration() = runBlocking {
        val db = open()
        val unknown = UUID.randomUUID().toString()
        try {
            db.childProfilePlanDao().upsertSettings(ChildSettingsEntity().also {
                it.childId = unknown; it.uiLanguageTag = "en"; it.avatarRef = "leaf"; it.updatedAtMillis = at
            })
            fail("Settings without an owning child must fail the SQLite FK.")
        } catch (_: android.database.sqlite.SQLiteConstraintException) { }
        try {
            db.childProfilePlanDao().upsertPlan(MemorizationPlanEntity().also {
                it.childId = unknown; it.surah = 114; it.startAyah = 1; it.endAyah = 6
                it.memorizationDaysMask = 127; it.reviewDaysMask = 127; it.planAlgorithmVersion = 1
                it.updatedAtMillis = at
            })
            fail("A plan without an owning child must fail the SQLite FK.")
        } catch (_: android.database.sqlite.SQLiteConstraintException) { }
        assertEquals(before, tables.associateWith { rows(db, it) })
        assertTrue(rows(db, "child_settings").isEmpty())
        assertTrue(rows(db, "memorization_plans").isEmpty())
    }

    private fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
        .addMigrations(QuranGardenDatabase.MIGRATION_1_2, QuranGardenDatabase.MIGRATION_2_3, QuranGardenDatabase.MIGRATION_3_4, QuranGardenDatabase.MIGRATION_4_5, QuranGardenDatabase.MIGRATION_5_6, QuranGardenDatabase.MIGRATION_6_7)
        .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build().also { migrated = it }

    private suspend fun save(repository: QuranGardenRepository, childId: String): ChildConfiguration {
        val catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        return repository.saveChildProfileAndPlan(childId, "Edited alias", AgeBand.AGES_10_TO_12, 4,
            ChildSettings(ChildId.parse(childId), AppLanguage.ENGLISH, "flower", Instant.EPOCH),
            MemorizationPlan(childId = ChildId.parse(childId), surah = 114, startAyah = 1, endAyah = 6,
                memorizationDaysMask = 127, reviewDaysMask = 127, weeklyTargetAyahs = 6, updatedAt = Instant.EPOCH),
            catalog) {}
    }

    private fun rows(db: QuranGardenDatabase, table: String, ownerColumn: String? = null,
        owner: String? = null): List<List<String?>> {
        val where = if (ownerColumn == null) "" else " WHERE $ownerColumn = ?"
        val args = if (owner == null) emptyArray() else arrayOf(owner)
        return db.openHelper.readableDatabase.query("SELECT * FROM $table$where ORDER BY 1, 2", args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add((0 until cursor.columnCount).filter {
                    cursor.getColumnName(it) != "passageRecallTargets"
                }.map { if (cursor.isNull(it)) null else cursor.getString(it) })
            }
        }
    }
}

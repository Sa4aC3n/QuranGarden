package com.qurangarden.app.sync

import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID

/** Additive sync metadata and SQL tracking of EVERY ordinary local owned-data mutation. */
object SyncSchema {
    fun createTables(database: SupportSQLiteDatabase) {
        database.execSQL("CREATE TABLE IF NOT EXISTS sync_identity (id INTEGER NOT NULL PRIMARY KEY, familyId TEXT NOT NULL, deviceId TEXT NOT NULL, sequence INTEGER NOT NULL, suppressTracking INTEGER NOT NULL)")
        database.execSQL("CREATE TABLE IF NOT EXISTS sync_revisions (kind TEXT NOT NULL, childId TEXT NOT NULL, recordKey TEXT NOT NULL, counter INTEGER NOT NULL, deviceId TEXT NOT NULL, updatedAtMillis INTEGER NOT NULL, deleted INTEGER NOT NULL, PRIMARY KEY(kind, childId, recordKey))")
    }

    fun initialize(database: SupportSQLiteDatabase) {
        database.execSQL("INSERT OR IGNORE INTO sync_identity(id, familyId, deviceId, sequence, suppressTracking) VALUES(1, ?, ?, 0, 0)",
            arrayOf(UUID.randomUUID().toString(), UUID.randomUUID().toString()))
        tracked.forEach { table ->
            // Migration 1->2 initializes tracking before migration 2->3 creates these
            // optional tables. Existing required tables retain their original checks.
            if (table.optionalSinceV3 && !tableExists(database, table.name)) return@forEach
            listOf("INSERT", "UPDATE", "DELETE").forEach { operation ->
                val row = if (operation == "DELETE") "OLD" else "NEW"
                val child = table.child.replace("@", row)
                val key = table.key.replace("@", row)
                val timestamp = if (table.name in setOf("ayah_progress", "child_profiles", "child_settings", "memorization_plans") && operation != "DELETE")
                    "$row.updatedAtMillis" else """
                    MAX(CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER),
                        COALESCE((SELECT updatedAtMillis FROM sync_revisions
                          WHERE kind = '${table.kind}' AND childId = $child AND recordKey = $key), 0))
                    """.trimIndent()
                val deleted = if (operation == "DELETE") 1 else 0
                database.execSQL("""
                    CREATE TRIGGER IF NOT EXISTS qg_sync_${table.name}_${operation.lowercase()}
                    AFTER $operation ON ${table.name}
                    WHEN (SELECT suppressTracking FROM sync_identity WHERE id = 1) = 0
                    BEGIN
                      UPDATE sync_identity SET sequence = sequence + 1 WHERE id = 1;
                      INSERT OR REPLACE INTO sync_revisions(kind, childId, recordKey, counter, deviceId, updatedAtMillis, deleted)
                      SELECT '${table.kind}', $child, $key, sequence, deviceId, $timestamp, $deleted
                      FROM sync_identity WHERE id = 1;
                    END
                """.trimIndent())
            }
            // Existing v1 rows gain deterministic revision zero without manufacturing an event.
            val child = table.child.replace("@", "source")
            val key = table.key.replace("@", "source")
            val timestamp = when (table.name) {
                "child_profiles" -> "MAX(source.createdAtMillis, source.updatedAtMillis)"
                "ayah_progress" -> "source.updatedAtMillis"
                "child_settings", "memorization_plans" -> "source.updatedAtMillis"
                "recall_attempts" -> "source.occurredAtMillis"
                "session_state" -> "COALESCE(source.completedAtMillis, source.startedAtMillis)"
                "daily_journeys" -> "COALESCE(source.completedAtMillis, source.generatedAtMillis)"
                "daily_journey_items" -> "COALESCE(source.completedAtMillis, 0)"
                else -> "0"
            }
            database.execSQL("""
                INSERT OR IGNORE INTO sync_revisions(kind,childId,recordKey,counter,deviceId,updatedAtMillis,deleted)
                SELECT '${table.kind}', $child, $key, 0,
                  (SELECT deviceId FROM sync_identity WHERE id = 1), $timestamp, 0 FROM ${table.name} AS source
            """.trimIndent())
        }
        database.execSQL("""
            CREATE TRIGGER IF NOT EXISTS qg_sync_prevent_deleted_child
            BEFORE INSERT ON child_profiles
            WHEN EXISTS(SELECT 1 FROM sync_revisions WHERE kind='CHILD' AND childId=NEW.id AND deleted=1)
            BEGIN SELECT RAISE(ABORT, 'Deleted child UUID cannot be reused'); END
        """.trimIndent())
    }

    private fun tableExists(database: SupportSQLiteDatabase, name: String): Boolean =
        database.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(name))
            .use { it.moveToFirst() }

    private data class Tracked(val name: String, val kind: String, val child: String, val key: String,
        val optionalSinceV3: Boolean = false)
    private val tracked = listOf(
        Tracked("child_profiles", "CHILD", "@.id", "@.id"),
        Tracked("ayah_progress", "PROGRESS", "@.childId", "@.childId || ':' || @.surah || ':' || @.ayah"),
        Tracked("recall_attempts", "ATTEMPT", "@.childId", "@.eventId"),
        Tracked("session_state", "SESSION", "@.childId", "@.childId"),
        Tracked("garden_unlocks", "UNLOCK", "@.childId", "@.childId || ':' || @.ruleId"),
        Tracked("daily_journeys", "JOURNEY", "@.childId", "@.childId || ':' || @.localDate || ':' || @.journeyType"),
        Tracked("daily_journey_items", "JOURNEY_ITEM", "@.childId", "@.childId || ':' || @.localDate || ':' || @.journeyType || ':' || @.stepIndex"),
        Tracked("habit_anchors", "HABIT", "@.childId", "@.childId || ':' || @.id"),
        Tracked("companion_state", "COMPANION", "@.childId", "@.childId"),
        Tracked("child_settings", "CHILD_SETTINGS", "@.childId", "@.childId", optionalSinceV3 = true),
        Tracked("memorization_plans", "MEMORIZATION_PLAN", "@.childId", "@.childId", optionalSinceV3 = true),
    )
}

package com.qurangarden.app.sync

import androidx.sqlite.db.SupportSQLiteDatabase
import com.qurangarden.app.data.ParentRewardSchema
import com.qurangarden.app.data.FamilyChallengeSchema
import com.qurangarden.core.sync.FamilySnapshot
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
            // Earlier migrations initialize tracking before later additive tables exist.
            // Existing required tables retain their original checks.
            if (table.optionalInEarlierVersions && !tableExists(database, table.name)) return@forEach
            listOf("INSERT", "UPDATE", "DELETE").forEach { operation ->
                // SQLite promotes an overflowing integer to REAL, which destroys revision
                // uniqueness. Abort before any owned-data change rather than clamp or wrap.
                database.execSQL("""
                    CREATE TRIGGER IF NOT EXISTS qg_sync_clock_guard_${table.name}_${operation.lowercase()}
                    BEFORE $operation ON ${table.name}
                    WHEN (SELECT suppressTracking FROM sync_identity WHERE id = 1) = 0
                      AND (SELECT sequence FROM sync_identity WHERE id = 1) >= ${FamilySnapshot.MAX_MUTATION_SEQUENCE}
                    BEGIN SELECT RAISE(ABORT, 'Family revision clock exhausted'); END
                """.trimIndent())
                val row = if (operation == "DELETE") "OLD" else "NEW"
                val child = table.child.replace("@", row)
                val key = table.key.replace("@", row)
                val timestamp = if (table.name in setOf("ayah_progress", "child_profiles", "child_settings", "memorization_plans", "parent_reward_definitions", "garden_customizations", "child_audio_readers") && operation != "DELETE")
                    "$row.updatedAtMillis" else """
                    MAX(CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER),
                        ${if (table.name in setOf("passage_attempts", "exercise_attempts", "parent_reward_grants", "parent_reward_decisions") && operation != "DELETE") "$row.occurredAtMillis," else if (table.name == "parent_reward_redemptions" && operation != "DELETE") "$row.requestedAtMillis," else ""}
                        COALESCE((SELECT updatedAtMillis FROM sync_revisions
                          WHERE kind = '${table.kind}' AND childId = $child AND recordKey = $key), 0))
                    """.trimIndent()
                val deleted = if (operation == "DELETE") 1 else 0
                // Replace the earlier trigger on reopen as well as on migration. A caller's
                // INSERT OR ABORT / IGNORE policy overrides a trigger's OR REPLACE policy;
                // use update-then-insert so replacing a journey never collides with its
                // existing revision. This also works on Android 8's pre-UPSERT SQLite.
                database.execSQL("DROP TRIGGER IF EXISTS qg_sync_${table.name}_${operation.lowercase()}")
                database.execSQL("""
                    CREATE TRIGGER qg_sync_${table.name}_${operation.lowercase()}
                    AFTER $operation ON ${table.name}
                    WHEN (SELECT suppressTracking FROM sync_identity WHERE id = 1) = 0
                    BEGIN
                      UPDATE sync_identity SET sequence = sequence + 1 WHERE id = 1;
                      UPDATE sync_revisions
                      SET counter = (SELECT sequence FROM sync_identity WHERE id = 1),
                          deviceId = (SELECT deviceId FROM sync_identity WHERE id = 1),
                          updatedAtMillis = $timestamp, deleted = $deleted
                      WHERE kind = '${table.kind}' AND childId = $child AND recordKey = $key;
                      INSERT INTO sync_revisions(kind, childId, recordKey, counter, deviceId, updatedAtMillis, deleted)
                      SELECT '${table.kind}', $child, $key, sequence, deviceId, $timestamp, $deleted
                      FROM sync_identity WHERE id = 1
                        AND NOT EXISTS(SELECT 1 FROM sync_revisions
                          WHERE kind = '${table.kind}' AND childId = $child AND recordKey = $key);
                    END
                """.trimIndent())
            }
            // Existing v1 rows gain deterministic revision zero without manufacturing an event.
            val child = table.child.replace("@", "source")
            val key = table.key.replace("@", "source")
            val timestamp = when (table.name) {
                "child_profiles" -> "MAX(source.createdAtMillis, source.updatedAtMillis)"
                "ayah_progress" -> "source.updatedAtMillis"
                "child_settings", "memorization_plans", "parent_reward_definitions", "garden_customizations", "child_audio_readers" -> "source.updatedAtMillis"
                "recall_attempts", "passage_attempts", "exercise_attempts", "parent_reward_grants", "parent_reward_decisions" -> "source.occurredAtMillis"
                "parent_reward_redemptions" -> "source.requestedAtMillis"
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
        if (tableExists(database, "parent_reward_definitions")) ParentRewardSchema.installGuards(database)
        FamilyChallengeSchema.initialize(database)
    }

    private fun tableExists(database: SupportSQLiteDatabase, name: String): Boolean =
        database.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(name))
            .use { it.moveToFirst() }

    private data class Tracked(val name: String, val kind: String, val child: String, val key: String,
        val optionalInEarlierVersions: Boolean = false)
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
        Tracked("child_settings", "CHILD_SETTINGS", "@.childId", "@.childId", optionalInEarlierVersions = true),
        Tracked("memorization_plans", "MEMORIZATION_PLAN", "@.childId", "@.childId", optionalInEarlierVersions = true),
        Tracked("passage_attempts", "PASSAGE_ATTEMPT", "@.childId", "@.eventId", optionalInEarlierVersions = true),
        Tracked("exercise_attempts", "EXERCISE_ATTEMPT", "@.childId", "@.exerciseId", optionalInEarlierVersions = true),
        Tracked("parent_reward_definitions", "REWARD_DEFINITION", "@.childId", "@.id", optionalInEarlierVersions = true),
        Tracked("parent_reward_grants", "REWARD_GRANT", "@.childId", "@.grantKey", optionalInEarlierVersions = true),
        Tracked("parent_reward_redemptions", "REWARD_REDEMPTION", "@.childId", "@.id", optionalInEarlierVersions = true),
        Tracked("parent_reward_decisions", "REWARD_DECISION", "@.childId", "@.id", optionalInEarlierVersions = true),
        Tracked("garden_customizations", "GARDEN_CUSTOMIZATION", "@.childId", "@.childId", optionalInEarlierVersions = true),
        Tracked("child_audio_readers", "CHILD_AUDIO_READER", "@.childId", "@.childId", optionalInEarlierVersions = true),
    )
}

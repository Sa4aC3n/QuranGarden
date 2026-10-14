package com.qurangarden.app.data

import androidx.sqlite.db.SupportSQLiteDatabase
import com.qurangarden.core.sync.FamilySnapshot

/** Additive family-owned table; ordinary writes participate in the existing family clock. */
object FamilyChallengeSchema {
    fun create(database: SupportSQLiteDatabase) {
        database.execSQL("CREATE TABLE IF NOT EXISTS family_challenge_ledgers (familyId TEXT NOT NULL PRIMARY KEY, ledger BLOB NOT NULL, sharingDeferred INTEGER NOT NULL DEFAULT 0)")
    }

    fun initialize(database: SupportSQLiteDatabase) {
        val exists = database.query("SELECT 1 FROM sqlite_master WHERE type='table' AND name='family_challenge_ledgers'")
            .use { it.moveToFirst() }
        if (!exists) return // Earlier migrations/callbacks initialize before this additive table.
        listOf("INSERT", "UPDATE", "DELETE").forEach { operation ->
            val row = if (operation == "DELETE") "OLD" else "NEW"
            database.execSQL("""
                CREATE TRIGGER IF NOT EXISTS qg_challenge_family_guard_${operation.lowercase()}
                BEFORE $operation ON family_challenge_ledgers
                WHEN $row.familyId != (SELECT familyId FROM sync_identity WHERE id=1)
                  AND (SELECT suppressTracking FROM sync_identity WHERE id=1)=0
                BEGIN SELECT RAISE(ABORT, 'Challenge belongs to another family'); END
            """.trimIndent())
            database.execSQL("""
                CREATE TRIGGER IF NOT EXISTS qg_challenge_clock_guard_${operation.lowercase()}
                BEFORE $operation ON family_challenge_ledgers
                WHEN (SELECT suppressTracking FROM sync_identity WHERE id=1)=0
                  AND (SELECT sequence FROM sync_identity WHERE id=1)>=${FamilySnapshot.MAX_MUTATION_SEQUENCE}
                BEGIN SELECT RAISE(ABORT, 'Family revision clock exhausted'); END
            """.trimIndent())
            database.execSQL("""
                CREATE TRIGGER IF NOT EXISTS qg_challenge_clock_${operation.lowercase()}
                AFTER $operation ON family_challenge_ledgers
                WHEN (SELECT suppressTracking FROM sync_identity WHERE id=1)=0
                BEGIN UPDATE sync_identity SET sequence=sequence+1 WHERE id=1; END
            """.trimIndent())
        }
    }
}

package com.qurangarden.app.data

import androidx.room.withTransaction
import com.qurangarden.core.learning.ParentLearningReport
import com.qurangarden.core.learning.ParentLearningReports
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ProgressKey
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One coherent child-scoped Room read; grants no authorization and changes no learning data. */
class ParentReportRepository(private val database: QuranGardenDatabase) {
    suspend fun report(childId: String, catalog: QuranCatalog, at: Instant,
        zoneId: ZoneId): ParentLearningReport = withContext(Dispatchers.IO) {
        val child = ChildId.parse(childId)
        database.withTransaction {
            checkNotNull(database.dao().getChild(childId)) { "Child no longer exists." }
            // Stay on Room's transaction dispatcher; a nested repository IO switch
            // inherits the transaction token on another thread and Room rejects it.
            val progress = database.dao().listProgress(childId).map { it.toRecord() }
            val attempts = database.dao().listAttempts(childId).map {
                val key = AyahKey(it.surah, it.ayah)
                require(catalog.verse(key) != null)
                RecallEvidence(it.eventId, ProgressKey(child, key), it.recalledWithoutText,
                    it.connectedRecall, it.parentConfirmed, Instant.ofEpochMilli(it.occurredAtMillis))
            }
            val passages = database.passageRecallDao().list(childId).map { it.toEvidence().validateAgainst(catalog) }
            ParentLearningReports.build(child, progress, attempts, passages, at, zoneId, catalog)
        }
    }
}

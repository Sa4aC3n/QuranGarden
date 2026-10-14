package com.qurangarden.app.data

import androidx.room.withTransaction
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.audio.ChildAudioReaderSelection
import com.qurangarden.core.model.ChildId
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Reader choice is an independent fresh-parent mutation, never inferred from profile changes. */
class ChildAudioReaderRepository(private val database: QuranGardenDatabase) {
    suspend fun selection(childId: String, commitGuard: () -> Unit = {}): ChildAudioReaderSelection? =
        withContext(Dispatchers.IO) {
            ChildId.parse(childId)
            database.withTransaction {
                checkGuard(commitGuard)
                checkNotNull(database.dao().getChild(childId)) { "Child no longer exists." }
                database.childAudioReaderDao().selection(childId)?.toAudioReaderSelection().also { checkGuard(commitGuard) }
            }
        }

    suspend fun save(childId: String, reader: AudioReader, updatedAt: Instant,
        commitGuard: () -> Unit): ChildAudioReaderSelection = withContext(Dispatchers.IO) {
        ChildId.parse(childId)
        require(updatedAt >= Instant.EPOCH && updatedAt <= Instant.ofEpochMilli(Long.MAX_VALUE))
        val requestedMillis = updatedAt.toEpochMilli()
        database.withTransaction {
            checkGuard(commitGuard)
            val child = checkNotNull(database.dao().getChild(childId)) { "Child no longer exists." }
            val dao = database.childAudioReaderDao()
            val existing = dao.selection(childId)
            existing?.toAudioReaderSelection() // A corrupt reference must not become a silent default.
            val saved = if (existing != null && existing.readerRef == reader.stableRef) existing.toAudioReaderSelection() else {
                val prior = maxOf(existing?.updatedAtMillis ?: 0L, child.createdAtMillis,
                    dao.revisionTimestamp(childId) ?: 0L)
                val timestamp = maxOf(requestedMillis, Math.addExact(prior, 1L))
                val row = ChildAudioReaderEntity().also {
                    it.childId = childId; it.readerRef = reader.stableRef; it.updatedAtMillis = timestamp
                }
                dao.upsert(row)
                row.toAudioReaderSelection()
            }
            checkGuard(commitGuard)
            saved
        }
    }

    private suspend fun checkGuard(guard: () -> Unit) {
        currentCoroutineContext().ensureActive(); guard(); currentCoroutineContext().ensureActive()
    }
}

fun ChildAudioReaderEntity.toAudioReaderSelection() = ChildAudioReaderSelection(ChildId.parse(childId),
    requireNotNull(AudioReader.fromRef(readerRef)) { "Unsupported stored audio reader." }, Instant.ofEpochMilli(updatedAtMillis))

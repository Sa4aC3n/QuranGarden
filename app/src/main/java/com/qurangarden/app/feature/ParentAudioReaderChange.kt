package com.qurangarden.app.feature

import android.database.sqlite.SQLiteException
import com.qurangarden.app.data.ChildAudioReaderRepository
import com.qurangarden.app.data.ParentOperationRejectedException
import com.qurangarden.core.audio.ChildAudioReaderSelection
import java.time.Instant
import kotlinx.coroutines.CancellationException

/**
 * The durable reader choice is separate from optional playback preparation.
 * A source/preparation failure after commit must not reclassify the family's
 * unrelated progress, plans, rewards, or sessions as damaged local storage.
 */
internal suspend fun commitParentAudioReaderChange(
    request: ParentAudioReaderRequest,
    readers: ChildAudioReaderRepository,
    updatedAt: Instant,
    commitGuard: () -> Unit,
    publish: (ChildAudioReaderSelection) -> Unit,
    prepareSource: suspend () -> Unit,
): Boolean {
    val saved = readers.save(request.childId.toString(), request.reader, updatedAt, commitGuard)
    publish(saved)
    return try {
        prepareSource()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (rejected: ParentOperationRejectedException) {
        throw rejected
    } catch (storage: SQLiteException) {
        throw storage
    } catch (_: Exception) {
        false
    }
}

/** Publish only the committed reader; preserve every existing owned-data snapshot. */
internal fun AppState.withSavedAudioReader(request: ParentAudioReaderRequest,
    saved: ChildAudioReaderSelection): AppState {
    require(saved.childId == request.childId && saved.reader == request.reader)
    val current = selectedConfiguration ?: return this
    if (securityEpoch != request.securityEpoch || selectedChildId != request.childId.toString()) return this
    return copy(childConfiguration = current.copy(audioReaderSelection = saved))
}

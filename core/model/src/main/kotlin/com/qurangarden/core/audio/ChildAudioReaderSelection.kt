package com.qurangarden.core.audio

import com.qurangarden.core.model.ChildId
import java.time.Instant

/** A separate optional parent choice; language/avatar edits never imply a reader reset. */
data class ChildAudioReaderSelection(val childId: ChildId, val reader: AudioReader, val updatedAt: Instant) {
    init {
        require(updatedAt >= Instant.EPOCH && updatedAt <= Instant.ofEpochMilli(Long.MAX_VALUE) &&
            updatedAt.nano % 1_000_000 == 0) { "Reader choice requires a portable millisecond timestamp." }
    }
}

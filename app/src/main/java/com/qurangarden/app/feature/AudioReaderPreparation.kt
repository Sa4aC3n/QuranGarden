package com.qurangarden.app.feature

import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.model.ChildId

/** Read-only source preparation has an owner/generation, never a playback or parent grant. */
internal class AudioReaderPreparation {
    class Request internal constructor(val childId: ChildId, val reader: AudioReader,
        internal val generation: Long, val firstApplication: Boolean)

    private var identity: Pair<ChildId, AudioReader>? = null
    private var generation = 0L

    fun begin(childId: ChildId, reader: AudioReader): Request? {
        val requested = childId to reader
        if (identity == requested) return null
        val firstApplication = identity == null
        identity = requested
        return Request(childId, reader, ++generation, firstApplication)
    }

    fun mayPublish(request: Request, childId: ChildId?, reader: AudioReader?): Boolean =
        request.generation == generation && identity == (request.childId to request.reader) && matches(childId, reader)

    fun matches(childId: ChildId?, reader: AudioReader?): Boolean = childId != null && reader != null &&
        identity == (childId to reader)

    /** An old continuation can never clear or stop a newer source owner. */
    fun clearIfCurrent(request: Request): Boolean {
        if (request.generation != generation || identity != (request.childId to request.reader)) return false
        identity = null
        return true
    }
}

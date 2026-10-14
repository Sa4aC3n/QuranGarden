package com.qurangarden.app.feature

import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.model.ChildId
import org.junit.Assert.*
import org.junit.Test

class AudioReaderPreparationTest {
    private val child = ChildId.parse("10000000-0000-0000-0000-000000000001")
    private data class LifecycleFrame(val childId: ChildId?, val reader: AudioReader?,
        val loading: Boolean, val foreground: Boolean, val securityEpoch: Int)

    @Test fun backgroundDuringInitialLoadingDoesNotStrandReadOnlySourcePreparation() {
        val preparation = AudioReaderPreparation()
        val request = checkNotNull(preparation.begin(child, AudioReader.DEFAULT))
        val initial = LifecycleFrame(child, AudioReader.DEFAULT, loading = true, foreground = true, securityEpoch = 0)
        val background = initial.copy(foreground = false, securityEpoch = 1)
        val completed = background.copy(loading = false)
        assertTrue(preparation.mayPublish(request, background.childId, background.reader))
        assertTrue(preparation.mayPublish(request, completed.childId, completed.reader))
        assertTrue(preparation.matches(completed.childId, completed.reader))
        assertNull(preparation.begin(child, AudioReader.DEFAULT))
        assertFalse(completed.foreground)
        assertNotEquals(initial.securityEpoch, completed.securityEpoch)
    }

    @Test fun changedChildOrReaderRejectsAStaleSourcePublication() {
        val preparation = AudioReaderPreparation()
        val request = checkNotNull(preparation.begin(child, AudioReader.DEFAULT))
        assertFalse(preparation.mayPublish(request, null, AudioReader.DEFAULT))
        assertFalse(preparation.mayPublish(request, child, null))
        assertFalse(preparation.mayPublish(request,
            ChildId.parse("10000000-0000-0000-0000-000000000002"), AudioReader.DEFAULT))
        assertFalse(preparation.mayPublish(request, child, AudioReader.SUDAIS))
    }

    @Test fun olderContinuationCannotClearTheNewerVerifiedReaderOwner() {
        val preparation = AudioReaderPreparation()
        val old = checkNotNull(preparation.begin(child, AudioReader.DEFAULT))
        val newer = checkNotNull(preparation.begin(child, AudioReader.SUDAIS))
        assertFalse(preparation.mayPublish(old, child, AudioReader.SUDAIS))
        assertFalse(preparation.clearIfCurrent(old))
        assertTrue(preparation.mayPublish(newer, child, AudioReader.SUDAIS))
        assertTrue(preparation.matches(child, AudioReader.SUDAIS))
    }

    @Test fun aRejectedCurrentOwnerCanBePreparedAgainWithoutInventingADefaultChoice() {
        val preparation = AudioReaderPreparation()
        val request = checkNotNull(preparation.begin(child, AudioReader.SUDAIS))
        assertTrue(preparation.clearIfCurrent(request))
        assertNotNull(preparation.begin(child, AudioReader.SUDAIS))
        assertFalse(preparation.mayPublish(request, child, AudioReader.DEFAULT))
    }
}

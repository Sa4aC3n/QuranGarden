package com.qurangarden.core.audio

import com.qurangarden.core.model.ChildId
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ChildAudioReaderSelectionTest {
    private val child = ChildId(UUID.fromString("00000000-0000-4000-8000-000000000003"))
    @Test fun parentChoiceRetainsExactChildReaderAndPortableTimestamp() {
        val choice = ChildAudioReaderSelection(child, AudioReader.SUDAIS, Instant.ofEpochMilli(100))
        assertEquals(child, choice.childId); assertEquals("sudais-54", choice.reader.stableRef)
        assertEquals(Instant.ofEpochMilli(100), choice.updatedAt)
    }
    @Test fun explicitOriginalReaderIsAChoiceDistinctFromAbsentInheritedDefault() {
        val choice = ChildAudioReaderSelection(child, AudioReader.DEFAULT, Instant.EPOCH)
        assertNotNull(choice); assertEquals(AudioReader.MISHARY, choice.reader)
        assertEquals("mishary-123", choice.reader.stableRef)
    }
    @Test fun negativeUnrepresentableAndSubmillisecondChoiceTimesAreRejected() {
        listOf(Instant.EPOCH.minusMillis(1), Instant.MAX, Instant.EPOCH.plusNanos(1)).forEach { at ->
            assertThrows(IllegalArgumentException::class.java) { ChildAudioReaderSelection(child, AudioReader.DEFAULT, at) }
        }
    }
}

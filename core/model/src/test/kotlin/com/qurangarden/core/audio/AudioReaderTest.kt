package com.qurangarden.core.audio

import org.junit.Assert.*
import org.junit.Test

class AudioReaderTest {
    @Test fun existingReaderRemainsDefaultAndSourceIdentityIsUnambiguous() {
        assertEquals(AudioReader.MISHARY, AudioReader.DEFAULT)
        assertEquals("audio", AudioReader.DEFAULT.assetRoot)
        assertEquals(AudioReader.entries.size, AudioReader.entries.map { it.stableRef }.toSet().size)
        assertEquals(AudioReader.entries.size, AudioReader.entries.map { it.readId }.toSet().size)
        AudioReader.entries.forEach { reader ->
            assertEquals(reader, AudioReader.fromRef(reader.stableRef))
            assertEquals(reader, AudioReader.fromReadId(reader.readId))
        }
    }

    @Test fun unacquiredRejectedOrArbitrarySourcesAreNeverAccepted() {
        listOf("", "sudais-054", "mishary", "https://example.test/audio", "read-1", "read-118").forEach {
            assertNull(AudioReader.fromRef(it))
        }
        listOf(0L, -1L, 1L, 112L, 118L, Long.MAX_VALUE).forEach { assertNull(AudioReader.fromReadId(it)) }
    }
}

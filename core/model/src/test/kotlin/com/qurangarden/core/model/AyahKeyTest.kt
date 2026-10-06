package com.qurangarden.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AyahKeyTest {
    @Test
    fun surahBoundsAreInclusive() {
        assertEquals(1, AyahKey(1, 1).surah)
        assertEquals(114, AyahKey(114, 1).surah)
    }

    @Test
    fun referencesOutsideStructuralBoundsAreRejected() {
        listOf(Int.MIN_VALUE, -1, 0, 115, Int.MAX_VALUE).forEach { invalidSurah ->
            assertThrows(IllegalArgumentException::class.java) { AyahKey(invalidSurah, 1) }
        }
        listOf(Int.MIN_VALUE, -1, 0).forEach { invalidAyah ->
            assertThrows(IllegalArgumentException::class.java) { AyahKey(1, invalidAyah) }
        }
    }

    @Test
    fun structuralKeyDoesNotGuessCanonicalAyahCounts() {
        // This proves only that dataset-specific validation remains a separate gate.
        // This deliberately large reference is not presented as an existing Quran ayah.
        assertEquals(Int.MAX_VALUE, AyahKey(1, Int.MAX_VALUE).ayah)
    }
}

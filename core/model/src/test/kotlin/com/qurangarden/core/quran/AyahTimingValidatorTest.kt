package com.qurangarden.core.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AyahTimingValidatorTest {
    // Synthetic millisecond intervals only; never recorded scripture or publisher timing evidence.
    private val canonical = listOf(AyahTiming(1, 1_000, 2_000), AyahTiming(2, 2_500, 3_500))

    @Test
    fun sourcedBoundsArePreservedAndIntroIsExcludedFromCanonicalCoverage() {
        assertEquals(canonical, AyahTimingValidator.validate(2, listOf(AyahTiming(0, 0, 900)) + canonical))
        assertEquals(canonical, AyahTimingValidator.validate(2, canonical))
    }

    @Test
    fun missingDuplicateAndOutOfOrderKeysAreRejected() {
        listOf(canonical.dropLast(1), listOf(canonical[0], canonical[0]), canonical.reversed()).forEach {
            assertThrows(IllegalArgumentException::class.java) { AyahTimingValidator.validate(2, it) }
        }
    }

    @Test
    fun negativeZeroLengthAndOverlappingCanonicalBoundsAreRejected() {
        listOf(
            listOf(AyahTiming(1, -1, 2_000), canonical[1]),
            listOf(AyahTiming(1, 1_000, 1_000), canonical[1]),
            listOf(canonical[0], AyahTiming(2, 1_999, 3_500)),
        ).forEach { assertThrows(IllegalArgumentException::class.java) { AyahTimingValidator.validate(2, it) } }
    }

    @Test
    fun introIsNeverUsedToSatisfyMissingCanonicalCoverage() {
        assertThrows(IllegalArgumentException::class.java) {
            AyahTimingValidator.validate(2, listOf(AyahTiming(0, 0, 900), canonical[0]))
        }
    }

    @Test
    fun multipleOrMisplacedIntroductionRowsAreRejected() {
        listOf(
            listOf(AyahTiming(0, 0, 0), AyahTiming(0, 0, 900)) + canonical,
            canonical + AyahTiming(0, 0, 900),
            listOf(AyahTiming(-1, 0, 900)) + canonical,
        ).forEach { assertThrows(IllegalArgumentException::class.java) { AyahTimingValidator.validate(2, it) } }
    }
}

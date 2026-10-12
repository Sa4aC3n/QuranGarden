package com.qurangarden.core.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AyahProgressTest {
    private val childA = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val childB = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
    private val ayah = AyahKey(1, 1)
    private val progress = AyahProgress(
        childId = childA,
        ayah = ayah,
        status = MemorizationStatus.NEW,
        firstLearnedAt = null,
        lastRecallAt = null,
        lastReviewedAt = null,
        successfulRecallCount = 0,
        recentFailureCount = 0,
        difficultyScore = 0.0,
        nextReviewAt = null,
        updatedAt = Instant.parse("2026-10-06T00:00:00Z"),
    )

    @Test
    fun progressIdentityDoesNotCollideBetweenChildrenForTheSameReference() {
        val otherChildProgress = progress.copy(childId = childB)

        assertNotEquals(progress.key, otherChildProgress.key)
        assertEquals(ProgressKey(childA, ayah), progress.key)
        assertEquals(2, setOf(progress.key, otherChildProgress.key).size)
    }

    @Test
    fun progressIdentityDistinguishesReferencesForTheSameChild() {
        assertNotEquals(progress.key, progress.copy(ayah = AyahKey(1, 2)).key)
        assertNotEquals(progress.key, progress.copy(ayah = AyahKey(2, 1)).key)
    }

    @Test
    fun negativeRecallAndFailureCountersAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            progress.copy(successfulRecallCount = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            progress.copy(recentFailureCount = -1)
        }
    }

    @Test
    fun difficultyScoreMustBeFiniteAndNonnegative() {
        listOf(-0.1, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY).forEach {
            invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                progress.copy(difficultyScore = invalid)
            }
        }
    }
}

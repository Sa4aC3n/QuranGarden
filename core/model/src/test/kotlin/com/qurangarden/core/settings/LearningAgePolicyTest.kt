package com.qurangarden.core.settings

import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.learning.LearningExerciseKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningAgePolicyTest {
    @Test fun simpleChoicePresentationKeepsEveryExerciseReachableThroughExpansion() {
        for (band in AgeBand.entries) {
            val full = LearningAgePolicy.practiceChoices(band, expanded = true)
            assertEquals(LearningExerciseKind.entries.toList(), full)
            val initial = LearningAgePolicy.practiceChoices(band, expanded = false)
            assertTrue(initial.isNotEmpty() && full.containsAll(initial))
            if (LearningAgePolicy.forAge(band).useSimpleChoices) {
                assertEquals(listOf(LearningExerciseKind.PROGRESSIVE_HIDE, LearningExerciseKind.AUDIO_MATCH), initial)
                assertTrue(initial.size < full.size)
            } else assertEquals(full, initial)
        }
    }

    @Test fun detailedPlaybackSettingsStartCollapsedOnlyForSimpleBands() {
        assertTrue(LearningAgePolicy.initiallyExpandPlaybackSettings(null))
        for (band in AgeBand.entries) {
            assertEquals(!LearningAgePolicy.forAge(band).useSimpleChoices,
                LearningAgePolicy.initiallyExpandPlaybackSettings(band))
        }
    }

    @Test fun youngerBandsKeepShorterSuggestionsAndFewerInitialChoices() {
        val policies = AgeBand.entries.map(LearningAgePolicy::forAge)
        assertTrue(policies.zipWithNext().all { (a, b) ->
            a.suggestedSessionMinutes < b.suggestedSessionMinutes &&
                a.suggestedNewAyahs < b.suggestedNewAyahs && a.visibleReviewCount < b.visibleReviewCount
        })
        assertTrue(policies.all { it.suggestedSessionMinutes in 1..20 &&
            it.suggestedNewAyahs in 1..5 && it.visibleReviewCount in 1..10 })
        assertTrue(LearningAgePolicy.forAge(AgeBand.AGES_4_TO_6).useSimpleChoices)
        assertFalse(LearningAgePolicy.forAge(AgeBand.AGES_13_AND_UP).useSimpleChoices)
    }
}

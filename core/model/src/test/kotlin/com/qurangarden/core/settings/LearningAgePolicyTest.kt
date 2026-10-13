package com.qurangarden.core.settings

import com.qurangarden.core.model.AgeBand
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningAgePolicyTest {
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

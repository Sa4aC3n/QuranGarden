package com.qurangarden.core.settings

import com.qurangarden.core.model.AgeBand

/** Gentle defaults for presentation. Parent plans and canonical Quran text remain authoritative. */
data class AgeLearningPolicy(
    val suggestedSessionMinutes: Int,
    val suggestedNewAyahs: Int,
    val visibleReviewCount: Int,
    val useSimpleChoices: Boolean,
)

object LearningAgePolicy {
    fun forAge(ageBand: AgeBand): AgeLearningPolicy = when (ageBand) {
        AgeBand.AGES_4_TO_6 -> AgeLearningPolicy(5, 1, 3, true)
        AgeBand.AGES_7_TO_9 -> AgeLearningPolicy(8, 2, 5, true)
        AgeBand.AGES_10_TO_12 -> AgeLearningPolicy(12, 3, 7, false)
        AgeBand.AGES_13_AND_UP -> AgeLearningPolicy(15, 5, 10, false)
    }
}

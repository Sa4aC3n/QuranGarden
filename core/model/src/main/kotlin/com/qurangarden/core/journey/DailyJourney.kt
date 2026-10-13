package com.qurangarden.core.journey

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import java.time.Instant
import java.time.LocalDate

enum class JourneyType { MORNING, EVENING }

enum class JourneyStepKind {
    WHY_CARD, OLD_REVIEW, LISTEN, NEW_MEMORIZATION, REVIEW_CARE, REPEAT, RECALL,
    LINK, VERIFY, CELEBRATE, SMART_REVIEW, MEANING, CONNECTED_RECITATION, CLOSING_CARD;

    /** Completing these blocks requires an existing, parent-verified recall event. */
    val requiresVerifiedRecall: Boolean get() = this in setOf(OLD_REVIEW, NEW_MEMORIZATION,
        REVIEW_CARE, RECALL, LINK, VERIFY, SMART_REVIEW, CONNECTED_RECITATION)
}

enum class JourneyItemStatus { PENDING, COMPLETED, UNAVAILABLE }
enum class JourneyUnavailableReason { SOURCE_UNAVAILABLE, NO_TARGETS }

data class JourneyKey(val childId: ChildId, val localDate: LocalDate, val type: JourneyType)

data class JourneyItem(
    val index: Int,
    val kind: JourneyStepKind,
    val targetAyahs: List<AyahKey>,
    val status: JourneyItemStatus = JourneyItemStatus.PENDING,
    val unavailableReason: JourneyUnavailableReason? = null,
    val contentId: String? = null,
    val completedAt: Instant? = null,
    val evidenceEventIds: Set<String> = emptySet(),
    /** Exact directed care requirements; empty preserves historical generated passage behavior. */
    val passageRecallTargets: List<PassageRecallTarget> = emptyList(),
) {
    init {
        require(index >= 0)
        require(targetAyahs.distinct().size == targetAyahs.size) { "Journey targets must be unique." }
        require((status == JourneyItemStatus.UNAVAILABLE) == (unavailableReason != null))
        require((status == JourneyItemStatus.COMPLETED) == (completedAt != null))
        require(contentId == null || contentId.isNotBlank())
        require(evidenceEventIds.all { it.isNotBlank() })
        require(status == JourneyItemStatus.COMPLETED || evidenceEventIds.isEmpty())
        require(passageRecallTargets.size <= MAX_PASSAGE_TARGETS)
        require(passageRecallTargets.distinct().size == passageRecallTargets.size)
        if (passageRecallTargets.isNotEmpty()) {
            require(kind == JourneyStepKind.LINK || kind == JourneyStepKind.CONNECTED_RECITATION)
            require(passageRecallTargets.all {
                (it.kind == PassageRecallKind.CONTINUOUS) == (kind == JourneyStepKind.CONNECTED_RECITATION)
            }) { "A passage requirement must match the activity's linking direction." }
            require(passageRecallTargets.flatMap { it.ayahs }.distinct() == targetAyahs) {
                "Explicit passage requirements must cover exactly the presented range."
            }
        }
    }

    companion object { const val MAX_PASSAGE_TARGETS = 20 }
}

data class DailyJourney(
    val key: JourneyKey,
    val zoneId: String,
    val generatedAt: Instant,
    val reviewOnly: Boolean,
    val items: List<JourneyItem>,
    val generationAlgorithmVersion: Int = JourneyGenerator.ALGORITHM_VERSION,
    val reviewAlgorithmVersion: Int = JourneyGenerator.REVIEW_ALGORITHM_VERSION,
    val completedAt: Instant? = null,
) {
    init {
        require(items.isNotEmpty())
        require(items.map { it.index } == items.indices.toList()) { "Journey step order must be contiguous." }
        require(generationAlgorithmVersion > 0 && reviewAlgorithmVersion > 0)
        require(generationAlgorithmVersion != 1 || items.all { it.passageRecallTargets.isEmpty() }) {
            "Historical generation-one journeys cannot acquire new directed care requirements."
        }
        require(completedAt == null || items.none { it.status == JourneyItemStatus.PENDING })
    }

    val currentItem: JourneyItem? get() = items.firstOrNull { it.status == JourneyItemStatus.PENDING }
    val completedCount: Int get() = items.count { it.status == JourneyItemStatus.COMPLETED }
    val unavailableCount: Int get() = items.count { it.status == JourneyItemStatus.UNAVAILABLE }
}

/** IDs must refer to separately verified source records. This model contains no religious copy. */
data class JourneyContentAvailability(
    val whyCardId: String? = null,
    val closingCardId: String? = null,
    val verifiedMeaningAyahs: Set<AyahKey> = emptySet(),
) {
    init {
        require(whyCardId == null || whyCardId.isNotBlank())
        require(closingCardId == null || closingCardId.isNotBlank())
    }
}

package com.qurangarden.core.journey

import com.qurangarden.core.learning.ReviewEngine
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.MemorizationStatus
import java.time.Instant
import java.time.ZoneId

/** Pure generation; persisting the first result under JourneyKey makes daily generation idempotent. */
object JourneyGenerator {
    const val ALGORITHM_VERSION = 1
    const val REVIEW_ALGORITHM_VERSION = ReviewEngine.ALGORITHM_VERSION
    const val DEFAULT_BACKLOG_THRESHOLD = 10

    fun generate(
        key: JourneyKey,
        now: Instant,
        zoneId: ZoneId,
        progress: List<AyahProgress>,
        proposedNewAyahs: List<AyahKey>,
        dailyQuantity: Int,
        content: JourneyContentAvailability = JourneyContentAvailability(),
        backlogThreshold: Int = DEFAULT_BACKLOG_THRESHOLD,
    ): DailyJourney {
        require(now.atZone(zoneId).toLocalDate() == key.localDate) { "Journey date must match the selected local day." }
        require(dailyQuantity in 1..10)
        require(backlogThreshold > 0)
        require(progress.all { it.childId == key.childId }) { "Journey progress belongs to another child." }
        require(progress.map { it.ayah }.distinct().size == progress.size) { "Progress snapshots must be unique." }
        require(proposedNewAyahs.distinct().size == proposedNewAyahs.size) { "Proposed passage must not repeat ayahs." }

        val queue = reviewQueue(progress, now)
        val reviewOnly = queue.size > backlogThreshold
        val reviews = queue.take(dailyQuantity).map { it.ayah }
        val prior = progress.associateBy { it.ayah }
        val newAyahs = if (reviewOnly || key.type == JourneyType.EVENING) emptyList() else
            proposedNewAyahs.filter { ayah -> prior[ayah]?.let {
                it.successfulRecallCount == 0 && it.status in setOf(MemorizationStatus.NEW, MemorizationStatus.LEARNING)
            } ?: true }.take(dailyQuantity)
        val todayLearned = progress.filter { it.firstLearnedAt?.atZone(zoneId)?.toLocalDate() == key.localDate }
            .sortedWith(compareByDescending<AyahProgress> { it.lastRecallAt ?: it.updatedAt }
                .thenBy { it.ayah.surah }.thenBy { it.ayah.ayah })
            .map { it.ayah }
        val eveningTargets = (todayLearned + reviews).distinct().take(dailyQuantity)
            .ifEmpty { progress.filter { it.successfulRecallCount > 0 }
                .sortedWith(compareByDescending<AyahProgress> { it.lastRecallAt ?: it.updatedAt }
                    .thenBy { it.ayah.surah }.thenBy { it.ayah.ayah })
                .take(dailyQuantity).map { it.ayah } }
        val focus = if (newAyahs.isNotEmpty()) newAyahs else reviews
        val blocks = if (key.type == JourneyType.MORNING) listOf(
            block(JourneyStepKind.WHY_CARD, emptyList(), content.whyCardId,
                sourceAvailable = content.whyCardId != null),
            block(JourneyStepKind.OLD_REVIEW, reviews),
            block(JourneyStepKind.LISTEN, focus),
            block(if (newAyahs.isNotEmpty()) JourneyStepKind.NEW_MEMORIZATION else JourneyStepKind.REVIEW_CARE, focus),
            block(JourneyStepKind.REPEAT, focus),
            block(JourneyStepKind.RECALL, focus),
            block(JourneyStepKind.LINK, focus),
            block(JourneyStepKind.VERIFY, focus),
            block(JourneyStepKind.CELEBRATE, emptyList()),
        ) else listOf(
            block(JourneyStepKind.RECALL, eveningTargets),
            block(JourneyStepKind.SMART_REVIEW, reviews),
            block(JourneyStepKind.VERIFY, eveningTargets),
            block(JourneyStepKind.MEANING, eveningTargets, sourceAvailable =
                eveningTargets.isNotEmpty() && eveningTargets.all { it in content.verifiedMeaningAyahs }),
            block(JourneyStepKind.CONNECTED_RECITATION, eveningTargets),
            block(JourneyStepKind.CLOSING_CARD, emptyList(), content.closingCardId,
                sourceAvailable = content.closingCardId != null),
        )
        val items = blocks.mapIndexed { index, item -> item.copy(index = index) }
        return DailyJourney(key, zoneId.id, now, reviewOnly, items,
            completedAt = if (items.none { it.status == JourneyItemStatus.PENDING }) now else null)
    }

    /** Stable ties ensure a shuffled database read never changes the chosen care passage. */
    fun reviewQueue(progress: List<AyahProgress>, now: Instant): List<AyahProgress> =
        progress.filter { item ->
            item.status == MemorizationStatus.NEEDS_REVIEW || item.recentFailureCount > 0 ||
                item.nextReviewAt?.let { !it.isAfter(now) } == true
        }.sortedWith(compareBy<AyahProgress> { priority(it, now) }
            .thenBy { it.nextReviewAt ?: it.updatedAt }
            .thenByDescending { it.recentFailureCount }
            .thenByDescending { it.difficultyScore }
            .thenBy { it.successfulRecallCount }
            .thenBy { it.ayah.surah }.thenBy { it.ayah.ayah })

    private fun priority(item: AyahProgress, now: Instant): Int = when {
        (item.status == MemorizationStatus.NEEDS_REVIEW || item.recentFailureCount > 0 || item.difficultyScore > 0) &&
            item.nextReviewAt?.let { !it.isAfter(now) } == true -> 0
        item.recentFailureCount > 0 || item.status == MemorizationStatus.NEEDS_REVIEW -> 1
        item.nextReviewAt?.let { !it.isAfter(now) } == true -> 2
        else -> 3
    }

    private fun block(kind: JourneyStepKind, targets: List<AyahKey>, contentId: String? = null,
        sourceAvailable: Boolean = true): JourneyItem {
        val requiresTargets = kind !in setOf(JourneyStepKind.WHY_CARD, JourneyStepKind.CLOSING_CARD,
            JourneyStepKind.CELEBRATE)
        val reason = when {
            !sourceAvailable -> JourneyUnavailableReason.SOURCE_UNAVAILABLE
            requiresTargets && targets.isEmpty() -> JourneyUnavailableReason.NO_TARGETS
            else -> null
        }
        return JourneyItem(0, kind, targets,
            status = if (reason == null) JourneyItemStatus.PENDING else JourneyItemStatus.UNAVAILABLE,
            unavailableReason = reason, contentId = contentId)
    }
}

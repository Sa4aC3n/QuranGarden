package com.qurangarden.core.journey

import com.qurangarden.core.learning.ReviewEngine
import com.qurangarden.core.learning.ReviewQueue
import com.qurangarden.core.learning.PassageCareReason
import com.qurangarden.core.learning.PassageCareRecommendation
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import java.time.ZoneId

/** Pure generation; persisting the first result under JourneyKey makes daily generation idempotent. */
object JourneyGenerator {
    const val ALGORITHM_VERSION = 2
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
        passageCare: List<PassageCareRecommendation> = emptyList(),
        catalog: QuranCatalog? = null,
    ): DailyJourney {
        require(now.atZone(zoneId).toLocalDate() == key.localDate) { "Journey date must match the selected local day." }
        require(dailyQuantity in 1..10)
        require(backlogThreshold > 0)
        require(progress.all { it.childId == key.childId }) { "Journey progress belongs to another child." }
        require(progress.map { it.ayah }.distinct().size == progress.size) { "Progress snapshots must be unique." }
        require(proposedNewAyahs.distinct().size == proposedNewAyahs.size) { "Proposed passage must not repeat ayahs." }

        require(passageCare.all { it.childId == key.childId }) { "Passage care belongs to another child." }
        passageCare.forEach { care ->
            require(care.eventId.isNotBlank() && care.eventId.length <= PassageRecallEvidence.MAX_EVENT_ID_LENGTH &&
                care.eventId.none { it.isISOControl() }) { "Passage care must identify a bounded immutable event." }
            require(care.occurredAt >= Instant.EPOCH && care.occurredAt <= now) {
                "Future passage events cannot change today's plan."
            }
            require((care.reason == PassageCareReason.CONTINUOUS_NEEDS_PRACTICE) ==
                (care.target.kind == PassageRecallKind.CONTINUOUS)) { "Passage care reason must match its target." }
            care.target.validateAgainst(checkNotNull(catalog) { "Passage care requires the canonical Quran catalog." })
        }
        passageCare.groupBy { it.eventId }.values.forEach { events ->
            require(events.all { it == events.first() }) { "Passage care events must retain their immutable identity." }
        }
        val careQueue = passageCare.distinctBy { it.eventId }
            .sortedWith(compareBy<PassageCareRecommendation> { it.occurredAt }
                .thenBy { it.target.surah }.thenBy { it.target.startAyah }.thenBy { it.target.endAyah }
                .thenBy { it.target.kind.ordinal }.thenBy { it.target.anchorAyah }.thenBy { it.eventId })
            .distinctBy { it.target }
        val care = careQueue.firstOrNull()

        val queue = reviewQueue(progress, now)
        // A connected target stays whole. It is not split into ayah confirmations or mastery.
        val proposedQuantity = (dailyQuantity - (care?.target?.ayahs?.size ?: 0)).coerceAtLeast(0)
        val reviewOnly = queue.size.toLong() + careQueue.size > backlogThreshold ||
            (care != null && proposedQuantity == 0)
        val reviews = queue.take(proposedQuantity).map { it.ayah }
        val prior = progress.associateBy { it.ayah }
        val newAyahs = if (reviewOnly || key.type == JourneyType.EVENING) emptyList() else
            proposedNewAyahs.filter { ayah -> prior[ayah]?.let {
                it.successfulRecallCount == 0 && it.status in setOf(MemorizationStatus.NEW, MemorizationStatus.LEARNING)
            } ?: true }.take(proposedQuantity)
        val todayLearned = progress.filter { it.firstLearnedAt?.atZone(zoneId)?.toLocalDate() == key.localDate }
            .sortedWith(compareByDescending<AyahProgress> { it.lastRecallAt ?: it.updatedAt }
                .thenBy { it.ayah.surah }.thenBy { it.ayah.ayah })
            .map { it.ayah }
        val eveningTargets = (todayLearned + reviews).distinct().take(proposedQuantity)
            .ifEmpty { progress.filter { it.successfulRecallCount > 0 }
                .sortedWith(compareByDescending<AyahProgress> { it.lastRecallAt ?: it.updatedAt }
                    .thenBy { it.ayah.surah }.thenBy { it.ayah.ayah })
                .take(proposedQuantity).map { it.ayah } }
        val focus = if (newAyahs.isNotEmpty()) newAyahs else reviews
        val regularBlocks = if (key.type == JourneyType.MORNING) listOf(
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
        val careBlock = care?.let {
            val kind = if (it.target.kind == PassageRecallKind.CONTINUOUS)
                JourneyStepKind.CONNECTED_RECITATION else JourneyStepKind.LINK
            block(kind, it.target.ayahs).copy(passageRecallTargets = listOf(it.target))
        }
        val blocks = if (careBlock == null) regularBlocks else if (key.type == JourneyType.MORNING)
            regularBlocks.take(1) + careBlock + regularBlocks.drop(1)
        else listOf(careBlock) + regularBlocks
        val items = blocks.mapIndexed { index, item -> item.copy(index = index) }
        return DailyJourney(key, zoneId.id, now, reviewOnly, items,
            completedAt = if (items.none { it.status == JourneyItemStatus.PENDING }) now else null)
    }

    /** Stable ties ensure a shuffled database read never changes the chosen care passage. */
    fun reviewQueue(progress: List<AyahProgress>, now: Instant): List<AyahProgress> =
        ReviewQueue.recommendations(progress, now).map { it.progress }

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

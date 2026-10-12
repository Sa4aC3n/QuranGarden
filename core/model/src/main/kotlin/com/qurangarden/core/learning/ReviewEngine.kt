package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.model.ProgressKey
import java.time.Instant
import java.time.temporal.ChronoUnit

data class RecallEvidence(
    val eventId: String,
    val key: ProgressKey,
    val recalledWithoutText: Boolean,
    val connectedRecall: Boolean,
    val parentConfirmed: Boolean,
    val occurredAt: Instant,
) {
    init { require(eventId.isNotBlank()) { "Recall event identity is required." } }
    val successful: Boolean get() = recalledWithoutText && connectedRecall && parentConfirmed
}

data class ReviewResult(
    val eventId: String,
    val progress: AyahProgress,
    val creditedRecall: Boolean,
    val reviewAlgorithmVersion: Int = ReviewEngine.ALGORITHM_VERSION,
)

/** The repository must deduplicate scoped event IDs atomically before invoking this engine. */
object ReviewEngine {
    const val ALGORITHM_VERSION = 1
    private val intervalDays = listOf(0L, 1L, 3L, 7L, 14L, 30L)

    fun apply(progress: AyahProgress, evidence: RecallEvidence): ReviewResult {
        require(progress.key == evidence.key) { "Recall ownership/reference must match progress." }
        require(!evidence.occurredAt.isBefore(progress.updatedAt)) { "Recall cannot precede current progress." }
        if (!evidence.recalledWithoutText || !evidence.connectedRecall) {
            return ReviewResult(evidence.eventId, progress.copy(
                status = MemorizationStatus.NEEDS_REVIEW,
                recentFailureCount = increment(progress.recentFailureCount),
                difficultyScore = (progress.difficultyScore + 1.0).coerceAtMost(Double.MAX_VALUE),
                lastReviewedAt = evidence.occurredAt,
                nextReviewAt = evidence.occurredAt,
                updatedAt = evidence.occurredAt,
            ), creditedRecall = false)
        }
        if (!evidence.parentConfirmed) {
            return ReviewResult(evidence.eventId, progress.copy(
                status = if (progress.status == MemorizationStatus.NEW) MemorizationStatus.LEARNING else progress.status,
                updatedAt = evidence.occurredAt,
            ), creditedRecall = false)
        }
        if (progress.nextReviewAt?.isAfter(evidence.occurredAt) == true) {
            return ReviewResult(evidence.eventId, progress, creditedRecall = false)
        }
        val count = increment(progress.successfulRecallCount)
        val status = when {
            count >= 6 -> MemorizationStatus.MASTERED
            count >= 3 -> MemorizationStatus.STABLE
            else -> MemorizationStatus.MEMORIZED
        }
        val days = intervalDays[(count - 1).coerceIn(0, intervalDays.lastIndex)]
        return ReviewResult(evidence.eventId, progress.copy(
            status = status,
            firstLearnedAt = progress.firstLearnedAt ?: evidence.occurredAt,
            lastRecallAt = evidence.occurredAt,
            lastReviewedAt = evidence.occurredAt,
            successfulRecallCount = count,
            recentFailureCount = 0,
            difficultyScore = (progress.difficultyScore - 1.0).coerceAtLeast(0.0),
            nextReviewAt = evidence.occurredAt.plus(days, ChronoUnit.DAYS),
            updatedAt = evidence.occurredAt,
        ), creditedRecall = true)
    }

    /** Listening starts learning but cannot credit recall, schedule mastery or change earned progress. */
    fun listened(progress: AyahProgress, at: Instant): AyahProgress {
        require(!at.isBefore(progress.updatedAt))
        return progress.copy(
            status = if (progress.status == MemorizationStatus.NEW) MemorizationStatus.LEARNING else progress.status,
            updatedAt = at,
        )
    }

    private fun increment(value: Int): Int = if (value == Int.MAX_VALUE) value else value + 1
}

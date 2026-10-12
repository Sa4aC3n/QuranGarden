package com.qurangarden.core.model

import java.time.Instant

enum class MemorizationStatus {
    NEW,
    LEARNING,
    MEMORIZED,
    NEEDS_REVIEW,
    STABLE,
    MASTERED,
}

/**
 * A child-scoped progress snapshot. This record does not calculate mastery or advance state;
 * evidence-driven state transitions and scheduling belong to subsequent domain phases.
 */
data class AyahProgress(
    val childId: ChildId,
    val ayah: AyahKey,
    val status: MemorizationStatus,
    val firstLearnedAt: Instant?,
    val lastRecallAt: Instant?,
    val lastReviewedAt: Instant?,
    val successfulRecallCount: Int,
    val recentFailureCount: Int,
    val difficultyScore: Double,
    val nextReviewAt: Instant?,
    val updatedAt: Instant,
) {
    init {
        require(successfulRecallCount >= 0) { "Successful recall count must be nonnegative." }
        require(recentFailureCount >= 0) { "Failure count must be nonnegative." }
        require(difficultyScore.isFinite() && difficultyScore >= 0.0) {
            "Difficulty score must be finite and nonnegative."
        }
    }

    val key: ProgressKey
        get() = ProgressKey(childId, ayah)
}

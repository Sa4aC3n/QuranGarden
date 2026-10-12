package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.MemorizationStatus
import java.time.Instant

/** Reasons for immediate review, not new recall evidence or a clinical assessment. */
enum class ReviewPriority { DUE_EXTRA_CARE, EXTRA_CARE, SCHEDULED_DUE }

/** A scheduled review exactly at the comparison time is due now, rather than overdue. */
enum class ReviewTiming { OVERDUE, DUE_NOW, FUTURE, UNSCHEDULED }

data class ReviewRecommendation(
    val progress: AyahProgress,
    val priority: ReviewPriority,
    val timing: ReviewTiming,
)

/**
 * One immediate care queue for journeys and review presentation. Eligibility and tie breaks
 * preserve JourneyGenerator v1; reading the queue never changes schedules or credits recall.
 */
object ReviewQueue {
    fun recommendations(progress: List<AyahProgress>, now: Instant): List<ReviewRecommendation> {
        val owner = progress.firstOrNull()?.childId
        require(progress.all { it.childId == owner }) { "Review progress belongs to more than one child." }
        require(progress.map { it.key }.distinct().size == progress.size) { "Review progress snapshots must be unique." }

        return progress.filter { item ->
            item.status == MemorizationStatus.NEEDS_REVIEW || item.recentFailureCount > 0 ||
                item.nextReviewAt?.let { !it.isAfter(now) } == true
        }.map { item ->
            val timing = when {
                item.nextReviewAt == null -> ReviewTiming.UNSCHEDULED
                item.nextReviewAt.isBefore(now) -> ReviewTiming.OVERDUE
                item.nextReviewAt == now -> ReviewTiming.DUE_NOW
                else -> ReviewTiming.FUTURE
            }
            val due = timing == ReviewTiming.OVERDUE || timing == ReviewTiming.DUE_NOW
            val priority = when {
                (item.status == MemorizationStatus.NEEDS_REVIEW || item.recentFailureCount > 0 ||
                    item.difficultyScore > 0) && due -> ReviewPriority.DUE_EXTRA_CARE
                item.recentFailureCount > 0 || item.status == MemorizationStatus.NEEDS_REVIEW -> ReviewPriority.EXTRA_CARE
                else -> ReviewPriority.SCHEDULED_DUE
            }
            ReviewRecommendation(item, priority, timing)
        }.sortedWith(compareBy<ReviewRecommendation> { priorityOrder(it.priority) }
            .thenBy { it.progress.nextReviewAt ?: it.progress.updatedAt }
            .thenByDescending { it.progress.recentFailureCount }
            .thenByDescending { it.progress.difficultyScore }
            .thenBy { it.progress.successfulRecallCount }
            .thenBy { it.progress.ayah.surah }.thenBy { it.progress.ayah.ayah })
    }

    private fun priorityOrder(priority: ReviewPriority): Int = when (priority) {
        ReviewPriority.DUE_EXTRA_CARE -> 0
        ReviewPriority.EXTRA_CARE -> 1
        ReviewPriority.SCHEDULED_DUE -> 2
    }
}

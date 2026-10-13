package com.qurangarden.app.feature

import com.qurangarden.core.learning.ReviewQueue
import com.qurangarden.core.learning.ReviewRecommendation
import com.qurangarden.core.learning.PassageCareQueue
import com.qurangarden.core.learning.PassageCareRecommendation
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import java.util.Collections

/** Transient selected-child presentation; it never advances a schedule or learning record. */
class ReviewPanelModel private constructor(
    val childId: ChildId?,
    val recommendations: List<ReviewRecommendation>,
    val nextScheduledAt: Instant?,
    val parentPreview: List<ReviewRecommendation>,
    val passageCare: List<PassageCareRecommendation>,
    val passageHistory: List<PassageRecallEvidence>,
) {
    fun belongsTo(selectedChildId: String?): Boolean = childId != null && selectedChildId != null &&
        childId == runCatching { ChildId.parse(selectedChildId) }.getOrNull()

    companion object {
        const val PARENT_PREVIEW_LIMIT = 5

        fun empty(): ReviewPanelModel = ReviewPanelModel(null, emptyList(), null, emptyList(), emptyList(), emptyList())

        fun prepare(selectedChildId: String?, progress: List<AyahProgress>, now: Instant,
            passages: List<PassageRecallEvidence> = emptyList(), catalog: QuranCatalog? = null): ReviewPanelModel {
            if (selectedChildId == null) {
                require(progress.isEmpty() && passages.isEmpty()) { "Review evidence requires a selected child." }
                return empty()
            }
            val childId = ChildId.parse(selectedChildId)
            require(progress.all { it.childId == childId }) { "Review progress belongs to another child." }
            require(progress.map { it.ayah }.distinct().size == progress.size) { "Review progress must be unique." }
            require(passages.all { it.childId == childId }) { "Passage history belongs to another child." }
            val care = if (passages.isEmpty()) emptyList() else PassageCareQueue.recommendations(childId,
                passages, requireNotNull(catalog) { "Passage care requires the checked canonical catalog." }, now)
            val recommendations = ReviewQueue.recommendations(progress, now)
            val immediateAyahs = recommendations.map { it.progress.ayah }.toSet()
            val nextScheduledAt = progress.asSequence()
                .filter { it.ayah !in immediateAyahs }
                .mapNotNull { it.nextReviewAt }
                .filter { it.isAfter(now) }
                .minOrNull()
            return ReviewPanelModel(childId, Collections.unmodifiableList(recommendations.toList()), nextScheduledAt,
                Collections.unmodifiableList(recommendations.take(PARENT_PREVIEW_LIMIT)),
                Collections.unmodifiableList(care.toList()), Collections.unmodifiableList(passages.toList()))
        }
    }
}

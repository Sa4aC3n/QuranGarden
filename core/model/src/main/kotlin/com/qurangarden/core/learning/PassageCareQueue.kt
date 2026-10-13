package com.qurangarden.core.learning

import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant

enum class PassageCareReason { LINKING_NEEDS_PRACTICE, CONTINUOUS_NEEDS_PRACTICE }

data class PassageCareRecommendation(
    val childId: ChildId,
    val target: PassageRecallTarget,
    val reason: PassageCareReason,
    val eventId: String,
    val occurredAt: Instant,
)

/**
 * Parent-observed practice needs, separate from the individual-ayah spaced-review algorithm.
 * Reading this queue never changes an interval, credits mastery or grants a garden reward.
 */
object PassageCareQueue {
    fun recommendations(
        childId: ChildId,
        evidence: List<PassageRecallEvidence>,
        catalog: QuranCatalog,
        now: Instant,
    ): List<PassageCareRecommendation> {
        require(now >= Instant.EPOCH) { "Passage care comparison time cannot precede the epoch." }
        require(evidence.all { it.childId == childId }) { "Passage care evidence must belong to one child." }
        evidence.forEach { it.validateAgainst(catalog) }
        evidence.groupBy { it.eventId }.values.forEach { events ->
            require(events.all { it == events.first() }) { "A passage event ID cannot identify different evidence." }
        }
        val eligible = evidence.distinctBy { it.eventId }.filter { it.parentConfirmed && it.occurredAt <= now }
            .sortedWith(compareByDescending<PassageRecallEvidence> { it.occurredAt }
                // Millisecond timestamps carry no order between different immutable events.
                // Preserve practice needs when a success and failure have an ambiguous tie.
                .thenBy { it.verifiedSuccess }.thenBy { it.eventId })
        val latest = eligible.distinctBy { it.target }
        val needs = latest.filter { !it.verifiedSuccess }
        val coveringTimes = continuousCoveringTimes(needs, eligible.filter { it.verifiedSuccess })
        return needs.filter { attempt ->
            // Exact-target ordering was resolved above. A covering range needs a later
            // observation; a same-millisecond tie does not silently erase prior care.
            coveringTimes.getOrDefault(attempt.target, -1L) <= attempt.occurredAt.toEpochMilli()
        }.map { attempt ->
            PassageCareRecommendation(childId, attempt.target,
                if (attempt.target.kind == PassageRecallKind.CONTINUOUS) PassageCareReason.CONTINUOUS_NEEDS_PRACTICE
                else PassageCareReason.LINKING_NEEDS_PRACTICE,
                attempt.eventId, attempt.occurredAt)
        }.sortedWith(compareBy<PassageCareRecommendation> { it.occurredAt }
            .thenBy { it.target.surah }.thenBy { it.target.startAyah }.thenBy { it.target.endAyah }
            .thenBy { it.target.kind.ordinal }.thenBy { it.target.anchorAyah }.thenBy { it.eventId })
    }

    /** Range containment index avoids rescanning an entire long-lived event history per target. */
    private fun continuousCoveringTimes(
        needs: List<PassageRecallEvidence>,
        successes: List<PassageRecallEvidence>,
    ): Map<PassageRecallTarget, Long> {
        val successfulBySurah = successes.filter { it.target.kind == PassageRecallKind.CONTINUOUS }
            .groupBy { it.target.surah }
        val result = mutableMapOf<PassageRecallTarget, Long>()
        needs.filter { it.target.kind == PassageRecallKind.CONTINUOUS }.groupBy { it.target.surah }.forEach { (surah, requests) ->
            val proofs = successfulBySurah[surah].orEmpty().sortedBy { it.target.startAyah }
            if (proofs.isEmpty()) return@forEach
            // Endpoints are compressed from actual records, so untrusted source counts do not
            // determine allocation size. Descending endpoints turn end >= requiredEnd into a
            // prefix-maximum query; the sweep includes only start <= requiredStart.
            val endpoints = (requests.map { it.target.endAyah } + proofs.map { it.target.endAyah }).distinct().sortedDescending()
            val indexes = endpoints.withIndex().associate { it.value to it.index + 1 }
            val tree = LongArray(endpoints.size + 1) { -1L }
            var cursor = 0
            requests.sortedBy { it.target.startAyah }.forEach { request ->
                while (cursor < proofs.size && proofs[cursor].target.startAyah <= request.target.startAyah) {
                    val proof = proofs[cursor++]
                    var index = indexes.getValue(proof.target.endAyah)
                    while (index < tree.size) {
                        tree[index] = maxOf(tree[index], proof.occurredAt.toEpochMilli())
                        index += index and -index
                    }
                }
                var index = indexes.getValue(request.target.endAyah)
                var latestTime = -1L
                while (index > 0) {
                    latestTime = maxOf(latestTime, tree[index])
                    index -= index and -index
                }
                result[request.target] = latestTime
            }
        }
        return result
    }
}

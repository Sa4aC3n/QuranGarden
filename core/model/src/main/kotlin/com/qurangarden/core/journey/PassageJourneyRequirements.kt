package com.qurangarden.core.journey

import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant

/** Shared by journey storage, the practice UI and backup validation. */
object PassageJourneyRequirements {
    /**
     * Every generated requirement contains two or more canonical adjacent ayahs. LINK identifies
     * the direction explicitly. CONNECTED_RECITATION groups only consecutive ayahs in one surah;
     * gaps and surah boundaries never become an invented continuous passage.
     */
    fun targets(kind: JourneyStepKind, ayahs: List<AyahKey>, catalog: QuranCatalog): List<PassageRecallTarget> {
        require(kind == JourneyStepKind.LINK || kind == JourneyStepKind.CONNECTED_RECITATION) {
            "Only linking and connected-recitation blocks have passage requirements."
        }
        require(ayahs.distinct().size == ayahs.size) { "Journey ayahs must be unique." }
        ayahs.forEach { require(catalog.verse(it) != null) { "Journey ayah is unavailable in the catalog." } }
        val ordered = ayahs.sortedWith(compareBy<AyahKey> { it.surah }.thenBy { it.ayah })
        return when (kind) {
            JourneyStepKind.LINK -> ordered.map { ayah ->
                if (ayah.ayah > 1) PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT,
                    ayah.surah, ayah.ayah - 1, ayah.ayah, ayah.ayah)
                else PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, ayah.surah, 1, 2, 1)
            }
            else -> contiguousGroups(ordered).map { group ->
                val first = group.first()
                val last = group.last()
                val end = if (group.size == 1 && last.ayah < checkNotNull(catalog.surah(last.surah)).ayahCount) {
                    last.ayah + 1
                } else last.ayah
                val start = if (group.size == 1 && end == last.ayah) first.ayah - 1 else first.ayah
                PassageRecallTarget(PassageRecallKind.CONTINUOUS, first.surah, start, end, end)
            }
        }.onEach { it.validateAgainst(catalog) }.distinct()
    }

    /** Continuous proofs may cover a larger range; linking proofs must preserve exact direction. */
    fun isSatisfied(requirement: PassageRecallTarget, evidence: PassageRecallEvidence): Boolean {
        if (!evidence.verifiedSuccess) return false
        val proof = evidence.target
        return if (requirement.kind == PassageRecallKind.CONTINUOUS) {
            proof.kind == PassageRecallKind.CONTINUOUS && proof.surah == requirement.surah &&
                proof.startAyah <= requirement.startAyah && proof.endAyah >= requirement.endAyah
        } else proof == requirement
    }

    /**
     * Returns the available proofs, possibly fewer than the requirements. Completion callers
     * must separately require nonempty requirements and [missingRequirements] to be empty.
     */
    fun verifiedEvidence(
        requirements: List<PassageRecallTarget>,
        evidence: List<PassageRecallEvidence>,
        childId: ChildId,
        generatedAt: Instant,
        now: Instant,
    ): List<PassageRecallEvidence> {
        val candidates = candidates(evidence, childId, generatedAt, now)
        return requirements.mapNotNull { required -> candidates.firstOrNull { isSatisfied(required, it) } }
            .distinctBy { it.eventId }
    }

    fun missingRequirements(
        requirements: List<PassageRecallTarget>,
        evidence: List<PassageRecallEvidence>,
        childId: ChildId,
        generatedAt: Instant,
        now: Instant,
    ): List<PassageRecallTarget> {
        val candidates = candidates(evidence, childId, generatedAt, now)
        return requirements.filter { required -> candidates.none { isSatisfied(required, it) } }
    }

    /**
     * Catalog-independent coverage check for bounded backup decoding. Canonical validation must
     * additionally call [targets] with the trusted catalog: structural coverage alone cannot
     * establish that a supplied ayah exists. Unlike target generation, this does not guess a
     * singleton's next ayah before the publisher's surah boundary is available.
     */
    fun hasVerifiedCoverage(
        kind: JourneyStepKind,
        ayahs: List<AyahKey>,
        evidence: List<PassageRecallEvidence>,
        childId: ChildId,
        generatedAt: Instant,
        now: Instant,
    ): Boolean {
        require(kind == JourneyStepKind.LINK || kind == JourneyStepKind.CONNECTED_RECITATION) {
            "Only linking and connected-recitation blocks have passage requirements."
        }
        require(ayahs.distinct().size == ayahs.size) { "Journey ayahs must be unique." }
        val candidates = candidates(evidence, childId, generatedAt, now)
        if (ayahs.isEmpty()) return false
        val ordered = ayahs.sortedWith(compareBy<AyahKey> { it.surah }.thenBy { it.ayah })
        return if (kind == JourneyStepKind.LINK) {
            ordered.all { ayah ->
                val required = if (ayah.ayah > 1) PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT,
                    ayah.surah, ayah.ayah - 1, ayah.ayah, ayah.ayah)
                else PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, ayah.surah, 1, 2, 1)
                candidates.any { isSatisfied(required, it) }
            }
        } else contiguousGroups(ordered).all { group ->
            candidates.any { proof ->
                proof.target.kind == PassageRecallKind.CONTINUOUS &&
                    proof.target.surah == group.first().surah &&
                    proof.target.startAyah <= group.first().ayah && proof.target.endAyah >= group.last().ayah
            }
        }
    }

    private fun candidates(
        evidence: List<PassageRecallEvidence>,
        childId: ChildId,
        generatedAt: Instant,
        now: Instant,
    ): List<PassageRecallEvidence> {
        require(generatedAt >= Instant.EPOCH && now >= generatedAt) { "Passage evidence window is invalid." }
        evidence.groupBy { it.eventId }.values.forEach { values ->
            require(values.all { it == values.first() }) { "A passage event ID cannot identify different evidence." }
        }
        return evidence.distinctBy { it.eventId }.filter {
            it.childId == childId && it.verifiedSuccess && it.occurredAt >= generatedAt && it.occurredAt <= now
        }.sortedWith(compareByDescending<PassageRecallEvidence> { it.occurredAt }.thenBy { it.eventId })
    }

    private fun contiguousGroups(ordered: List<AyahKey>): List<List<AyahKey>> {
        val groups = mutableListOf<MutableList<AyahKey>>()
        ordered.forEach { ayah ->
            val previous = groups.lastOrNull()?.last()
            if (previous != null && previous.surah == ayah.surah && previous.ayah.toLong() + 1 == ayah.ayah.toLong()) {
                groups.last().add(ayah)
            } else groups.add(mutableListOf(ayah))
        }
        return groups
    }
}

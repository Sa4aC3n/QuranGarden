package com.qurangarden.core.learning

import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.ZoneOffset
import java.util.Collections

enum class GardenMilestoneEventKind { SURAH_COMPLETED, JUZ_COMPLETED, REVIEW_MILESTONE, CONSISTENCY_MILESTONE }

/** A presentation identity, never a new star, cosmetic unlock or memorization assessment. */
data class GardenMilestoneEvent internal constructor(
    val childId: ChildId,
    val kind: GardenMilestoneEventKind,
    val instance: Int,
) {
    val key: String get() = "$childId:${kind.name}:$instance"
}

class GardenMilestoneCollection internal constructor(val childId: ChildId, events: List<GardenMilestoneEvent>) {
    val events: List<GardenMilestoneEvent> = Collections.unmodifiableList(ArrayList(events))
    init {
        require(events.size <= GardenMilestoneEvents.MAX_EVENTS && events.all { it.childId == childId })
        require(events.distinctBy { it.key }.size == events.size)
    }
}

/**
 * Durable grant events remain the truth after spending, absence, failure, restart or sync.
 * Displaying this collection never inserts another event or evaluates current mastery counts.
 */
object GardenMilestoneEvents {
    private val reviewThresholds = listOf(5, 25, 100)
    private val activityThresholds = listOf(3, 10, 30)
    const val MAX_EVENTS = 114 + 30 + 3 + 3

    fun project(wallet: ParentRewardWallet, catalog: QuranCatalog,
        sections: GardenSourceSections? = null): GardenMilestoneCollection {
        sections?.validateAgainst(catalog)
        require(wallet.grants.all { catalog.verse(it.ayah) != null &&
            it.reviewAlgorithmVersion == ReviewEngine.ALGORITHM_VERSION }) {
            "Garden milestone evidence must use owned, supported canonical review credits."
        }
        val child = wallet.childId
        val learned = wallet.grants.mapTo(mutableSetOf()) { it.ayah }
        val events = mutableListOf<GardenMilestoneEvent>()
        fun earned(kind: GardenMilestoneEventKind, instance: Int) {
            events += GardenMilestoneEvent(child, kind, instance)
        }
        catalog.surahs.forEach { surah ->
            if (catalog.verses(surah.number).isNotEmpty() &&
                catalog.verses(surah.number).all { it.key in learned }) {
                earned(GardenMilestoneEventKind.SURAH_COMPLETED, surah.number)
            }
        }
        if (sections != null && learned.isNotEmpty()) {
            val ordered = catalog.surahs.flatMap { catalog.verses(it.number).map { verse -> verse.key } }
            val offsets = ordered.withIndex().associate { it.value to it.index }
            sections.juzStarts.forEachIndexed { index, start ->
                val first = offsets.getValue(start.ayah)
                val end = sections.juzStarts.getOrNull(index + 1)?.let { offsets.getValue(it.ayah) } ?: ordered.size
                if (ordered.subList(first, end).all { it in learned }) {
                    earned(GardenMilestoneEventKind.JUZ_COMPLETED, start.index)
                }
            }
        }
        val reviews = wallet.grants.asSequence().filter { it.creditedRecallCount >= 2 }
            .map { it.creditSlot }.distinct().take(reviewThresholds.last()).count()
        reviewThresholds.filter { reviews >= it }.forEach {
            earned(GardenMilestoneEventKind.REVIEW_MILESTONE, it)
        }
        val activityDays = supportedActivityDays(wallet.grants)
        activityThresholds.filter { activityDays >= it }.forEach {
            earned(GardenMilestoneEventKind.CONSISTENCY_MILESTONE, it)
        }
        return GardenMilestoneCollection(child, events)
    }

    /**
     * Match different recorded UTC dates to different credit slots, capped at the last badge.
     * Keeping all actual alternative events makes this monotone under union; taking only each
     * slot's earliest event could remove an earned day when an older offline event arrives.
     */
    private fun supportedActivityDays(grants: List<EarnedStarGrant>): Int {
        val dates = grants.groupBy { it.occurredAt.atOffset(ZoneOffset.UTC).toLocalDate() }.toSortedMap()
        val choices = dates.values.map { day -> day.mapTo(linkedSetOf()) { it.creditSlot } }
        val slotOwners = mutableMapOf<ParentRewardCreditSlot, Int>()
        fun assign(day: Int, visited: MutableSet<Int>): Boolean {
            if (!visited.add(day)) return false
            for (slot in choices[day]) {
                val owner = slotOwners[slot]
                if (owner == null || assign(owner, visited)) {
                    slotOwners[slot] = day
                    return true
                }
            }
            return false
        }
        for (day in choices.indices) {
            assign(day, mutableSetOf())
            if (slotOwners.size >= activityThresholds.last()) break
        }
        return slotOwners.size
    }
}

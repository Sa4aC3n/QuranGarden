package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus

data class GardenMilestone(val childId: ChildId, val ruleId: String, val verifiedAyahThreshold: Int)

/** Durable adapters retain earned unlocks and deduplicate rewards; absent days never remove them. */
object GardenAchievements {
    private val thresholds = listOf(1, 3, 5, 10, 25)

    fun earned(childId: ChildId, progress: Collection<AyahProgress>): List<GardenMilestone> {
        require(progress.all { it.childId == childId }) { "Garden input must belong to one child." }
        require(progress.map { it.key }.distinct().size == progress.size) { "Duplicate progress cannot earn rewards." }
        val count = progress.count {
            it.status in setOf(MemorizationStatus.STABLE, MemorizationStatus.MASTERED) && it.successfulRecallCount >= 3
        }
        return thresholds.filter { count >= it }.map { GardenMilestone(childId, "verified-ayahs-$it", it) }
    }
}

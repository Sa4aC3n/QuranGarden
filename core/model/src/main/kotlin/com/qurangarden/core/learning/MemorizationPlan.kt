package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.quran.QuranCatalog
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Collections

/**
 * A parent's single-surah routine. Daily quantity stays in the child's existing profile.
 * Review days describe the routine; they never hide the daily due/care queue or grant credit.
 */
data class MemorizationPlan(
    val childId: ChildId,
    val surah: Int,
    val startAyah: Int,
    val endAyah: Int,
    val memorizationDaysMask: Int,
    val reviewDaysMask: Int,
    val weeklyTargetAyahs: Int?,
    val updatedAt: Instant,
    val planAlgorithmVersion: Int = ALGORITHM_VERSION,
) {
    init {
        AyahKey(surah, startAyah)
        AyahKey(surah, endAyah)
        require(endAyah >= startAyah) { "Plan end must not precede its start." }
        require(memorizationDaysMask in 0..ALL_DAYS_MASK && reviewDaysMask in 0..ALL_DAYS_MASK) {
            "Weekday masks must use only the seven ISO weekday bits."
        }
        require(weeklyTargetAyahs == null || weeklyTargetAyahs in 1..MAX_WEEKLY_TARGET_AYAHS) {
            "Weekly target must be between 1 and 70 ayahs."
        }
        require(!updatedAt.isBefore(Instant.EPOCH)) { "Plan time must be nonnegative." }
        require(planAlgorithmVersion == ALGORITHM_VERSION) { "Unsupported plan algorithm version." }
    }

    /** Structural references are not Quran-count evidence; validate using the original catalog. */
    fun validateCanonicalAyahs(catalog: QuranCatalog): MemorizationPlan {
        require(catalog.verse(AyahKey(surah, startAyah)) != null &&
            catalog.verse(AyahKey(surah, endAyah)) != null) { "Plan bounds must exist in the Quran catalog." }
        return this
    }

    fun isMemorizationDay(localDate: LocalDate): Boolean = includes(memorizationDaysMask, localDate)

    fun isReviewDay(localDate: LocalDate): Boolean = includes(reviewDaysMask, localDate)

    /**
     * Only unsaved journeys use this proposal. Listening-only NEW/LEARNING rows remain eligible;
     * verified ayahs and care material belong to review, never a second new-learning award.
     */
    fun proposedNewAyahs(
        catalog: QuranCatalog,
        progress: List<AyahProgress>,
        localDate: LocalDate,
        dailyQuantity: Int,
    ): List<AyahKey> {
        validateProgress(progress)
        require(dailyQuantity in 1..10) { "Daily quantity must be between 1 and 10." }
        validateCanonicalAyahs(catalog)
        if (!isMemorizationDay(localDate)) return emptyList()
        val prior = progress.associateBy { it.ayah }
        // Iterate the bounded source catalog, never an untrusted start..end integer range.
        val candidates = catalog.verses(surah).asSequence()
            .filter { it.key.ayah in startAyah..endAyah }
            .filter { verse -> prior[verse.key]?.let {
                it.successfulRecallCount == 0 &&
                    it.status in setOf(MemorizationStatus.NEW, MemorizationStatus.LEARNING)
            } ?: true }
            .take(dailyQuantity).map { it.key }.toList()
        return Collections.unmodifiableList(candidates)
    }

    /**
     * Count first credited learning once per owned ayah in the current local Monday-based week.
     * The total is independent of the current range, repeated recalls, listening and rewards.
     */
    fun weeklyProgress(
        progress: List<AyahProgress>,
        now: Instant,
        zoneId: ZoneId,
    ): WeeklyMemorizationProgress {
        validateProgress(progress)
        val weekStart = now.atZone(zoneId).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = weekStart.plusDays(7)
        val count = progress.count { current ->
            current.successfulRecallCount > 0 && current.firstLearnedAt?.let { learned ->
                val day = learned.atZone(zoneId).toLocalDate()
                !learned.isAfter(now) && !day.isBefore(weekStart) && day.isBefore(weekEnd)
            } == true
        }
        return WeeklyMemorizationProgress(childId, weekStart, weekEnd, count, weeklyTargetAyahs)
    }

    private fun validateProgress(progress: List<AyahProgress>) {
        require(progress.all { it.childId == childId }) { "Plan progress belongs to another child." }
        require(progress.map { it.key }.distinct().size == progress.size) { "Plan progress must be unique." }
    }

    private fun includes(mask: Int, localDate: LocalDate): Boolean =
        (mask and (1 shl (localDate.dayOfWeek.value - 1))) != 0

    companion object {
        const val ALGORITHM_VERSION = 1
        const val ALL_DAYS_MASK = 127
        const val MAX_WEEKLY_TARGET_AYAHS = 70
    }
}

/** A factual, optional parent goal; reaching it never changes mastery, schedules or rewards. */
data class WeeklyMemorizationProgress(
    val childId: ChildId,
    val weekStart: LocalDate,
    val weekEndExclusive: LocalDate,
    val verifiedAyahCount: Int,
    val targetAyahs: Int?,
) {
    init {
        require(weekStart.dayOfWeek == DayOfWeek.MONDAY && weekEndExclusive == weekStart.plusDays(7))
        require(verifiedAyahCount >= 0)
        require(targetAyahs == null || targetAyahs in 1..MemorizationPlan.MAX_WEEKLY_TARGET_AYAHS)
    }

    val targetReached: Boolean get() = targetAyahs?.let { verifiedAyahCount >= it } ?: false
    val remainingAyahs: Int? get() = targetAyahs?.let { (it - verifiedAyahCount).coerceAtLeast(0) }
}

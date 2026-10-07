package com.qurangarden.core.journey

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import java.time.LocalTime
import java.util.UUID

enum class HabitAnchorType {
    AFTER_FAJR, AFTER_BREAKFAST, AFTER_SCHOOL, AFTER_MAGHRIB, AFTER_BRUSHING_TEETH, CUSTOM
}

/** Parent preference only. A clock time does not opt a family into notifications. */
data class HabitAnchor(
    val id: UUID,
    val childId: ChildId,
    val type: HabitAnchorType,
    val labelAr: String,
    val labelEn: String,
    val optionalClockTime: LocalTime? = null,
    val enabled: Boolean = true,
    val journeyType: JourneyType,
) {
    init {
        require(labelAr.isNotBlank() && labelAr.length <= 80)
        require(labelEn.isNotBlank() && labelEn.length <= 80)
        require(optionalClockTime == null || (optionalClockTime.second == 0 && optionalClockTime.nano == 0)) {
            "Habit clock preference has minute precision."
        }
    }
}

enum class CompanionMode { DAY_COMPANION, BEDTIME }

/** Passive family listening never carries a recall event or changes memorization progress. */
data class CompanionSession(
    val childId: ChildId,
    val mode: CompanionMode,
    val ayahs: List<AyahKey>,
    val repeatCount: Int = 1,
) {
    init {
        require(ayahs.isNotEmpty() && ayahs.size <= 20)
        require(ayahs.distinct().size == ayahs.size)
        require(repeatCount in 1..10)
    }

    val audioFirst: Boolean get() = true
    val lowStimulation: Boolean get() = mode == CompanionMode.BEDTIME
    val grantsMastery: Boolean get() = false
    val showCelebration: Boolean get() = false
}

/** Restoring this cursor offers an explicit resume action, never background autoplay. */
data class CompanionState(
    val session: CompanionSession,
    val currentAyahIndex: Int = 0,
    val currentRepeatIndex: Int = 0,
) {
    init {
        require(currentAyahIndex in session.ayahs.indices)
        require(currentRepeatIndex in 0 until session.repeatCount)
    }

    val currentAyah: AyahKey get() = session.ayahs[currentAyahIndex]
    val autoPlayOnRestore: Boolean get() = false

    fun next(): CompanionState? = when {
        currentRepeatIndex + 1 < session.repeatCount -> copy(currentRepeatIndex = currentRepeatIndex + 1)
        currentAyahIndex + 1 < session.ayahs.size -> copy(currentAyahIndex = currentAyahIndex + 1,
            currentRepeatIndex = 0)
        else -> null
    }
}

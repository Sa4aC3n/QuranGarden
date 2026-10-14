package com.qurangarden.core.audio

import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.journey.CompanionState
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import java.util.Collections
import java.util.UUID

/** Explicit, finite passive listening. There are no recall, progress or reward operations here. */
class PassiveListeningPlan(state: CompanionState, val timerMinutes: Int,
    val reader: AudioReader = AudioReader.DEFAULT) {
    val childId: ChildId = state.session.childId
    val mode: CompanionMode = state.session.mode
    val sequence: List<AyahKey>

    init {
        require(timerMinutes in 1..60)
        // Copy before flattening: a caller changing its mutable list cannot change an authorized plan.
        val ayahs = state.session.ayahs.toList()
        sequence = Collections.unmodifiableList(buildList {
            for (index in state.currentAyahIndex until ayahs.size) {
                val alreadyPlayed = if (index == state.currentAyahIndex) state.currentRepeatIndex else 0
                repeat(state.session.repeatCount - alreadyPlayed) { add(ayahs[index]) }
            }
        })
        require(sequence.isNotEmpty() && sequence.size <= 200)
    }
}

/** The app supplies the real current screen/child scope at the explicit tap and again after IO. */
data class PassiveListeningEligibility(
    val selectedChildId: ChildId?,
    val foreground: Boolean,
    val learningActive: Boolean,
    val parentOpen: Boolean,
    val gateOpen: Boolean,
    val childExists: Boolean = true,
    val securityEpoch: Int = 0,
    val reader: AudioReader = AudioReader.DEFAULT,
) {
    init { require(securityEpoch >= 0) }
    fun mayStart(plan: PassiveListeningPlan): Boolean = foreground && childExists &&
        selectedChildId == plan.childId && reader == plan.reader && !learningActive && !parentOpen && !gateOpen
}

/** Monotonic time deliberately cannot survive process death, reboot or an imported backup. */
data class PassiveListeningLease(
    val requestId: UUID,
    val childId: ChildId,
    val startedAtElapsedMillis: Long,
    val expiresAtElapsedMillis: Long,
    val reader: AudioReader = AudioReader.DEFAULT,
) {
    init {
        require(startedAtElapsedMillis >= 0)
        require(expiresAtElapsedMillis > startedAtElapsedMillis)
        require(expiresAtElapsedMillis - startedAtElapsedMillis <= 60 * 60_000L)
    }

    fun mayContinue(nowElapsedMillis: Long, childStillExists: Boolean): Boolean = childStillExists &&
        nowElapsedMillis >= startedAtElapsedMillis && nowElapsedMillis < expiresAtElapsedMillis
}

object PassiveListeningPolicy {
    const val PENDING_START_TIMEOUT_MILLIS = 30_000L

    fun pendingStartAllowed(plan: PassiveListeningPlan, eligibility: PassiveListeningEligibility,
        requestedAtElapsedMillis: Long, nowElapsedMillis: Long): Boolean =
        requestedAtElapsedMillis >= 0 && nowElapsedMillis >= requestedAtElapsedMillis &&
            nowElapsedMillis - requestedAtElapsedMillis < PENDING_START_TIMEOUT_MILLIS && eligibility.mayStart(plan)

    fun startLease(plan: PassiveListeningPlan, requestId: UUID, nowElapsedMillis: Long): PassiveListeningLease {
        require(nowElapsedMillis >= 0 && nowElapsedMillis <= Long.MAX_VALUE - plan.timerMinutes * 60_000L)
        return PassiveListeningLease(requestId, plan.childId, nowElapsedMillis,
            nowElapsedMillis + plan.timerMinutes * 60_000L, plan.reader)
    }
}

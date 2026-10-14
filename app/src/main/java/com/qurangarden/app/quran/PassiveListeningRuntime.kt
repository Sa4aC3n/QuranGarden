package com.qurangarden.app.quran

import com.qurangarden.core.audio.PassiveListeningEligibility
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.audio.PassiveListeningLease
import com.qurangarden.core.audio.PassiveListeningPlan
import com.qurangarden.core.audio.PassiveListeningPolicy
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PassiveListeningPhase { STOPPED, PREPARING, PLAYING, PAUSED, COMPLETE, TIMER_FINISHED, ERROR }
enum class PassiveListeningError { SOURCE_UNAVAILABLE, NETWORK_REQUIRED, PLAYBACK_FAILED, START_REJECTED }

/** App-only state. Notification metadata never contains a child identity or learning history. */
data class PassiveListeningState(
    val phase: PassiveListeningPhase = PassiveListeningPhase.STOPPED,
    val childId: ChildId? = null,
    val mode: CompanionMode? = null,
    val currentAyah: AyahKey? = null,
    val expiresAtElapsedMillis: Long? = null,
    val error: PassiveListeningError? = null,
    val reader: AudioReader? = null,
)

internal class PendingPassiveListening(
    val requestId: UUID,
    val plan: PassiveListeningPlan,
    val requestedAtElapsedMillis: Long,
    val eligibility: () -> PassiveListeningEligibility,
) {
    var claimed = false
    private val securityEpoch = eligibility().securityEpoch
    fun mayStart(nowElapsedMillis: Long): Boolean {
        val current = eligibility()
        return current.securityEpoch == securityEpoch && PassiveListeningPolicy.pendingStartAllowed(
            plan, current, requestedAtElapsedMillis, nowElapsedMillis)
    }
}

internal data class PassiveServiceInstance(val id: UUID, val terminating: Boolean = false,
    val destroyed: Boolean = false)

/** Process-only authorization: backups, restored cursors, intents and reboot cannot mint a lease. */
internal object PassiveListeningRuntime {
    private val mutableState = MutableStateFlow(PassiveListeningState())
    val state: StateFlow<PassiveListeningState> = mutableState.asStateFlow()
    private var pending: PendingPassiveListening? = null
    private val mutableServiceInstance = MutableStateFlow<PassiveServiceInstance?>(null)
    val serviceInstance: StateFlow<PassiveServiceInstance?> = mutableServiceInstance.asStateFlow()
    var lease: PassiveListeningLease? = null
        private set
    var stopService: (() -> Unit)? = null
    var pauseService: (() -> Unit)? = null
    var resetService: (() -> Unit)? = null

    fun issue(plan: PassiveListeningPlan, now: Long, eligibility: () -> PassiveListeningEligibility): PendingPassiveListening {
        // Replacing an explicit plan must not tear down/rebind the service asynchronously.
        finish()
        resetService?.invoke()
        check(eligibility().mayStart(plan)) { "An explicit foreground listening action is required." }
        return PendingPassiveListening(UUID.randomUUID(), plan, now, eligibility).also {
            pending = it
            mutableState.value = PassiveListeningState(PassiveListeningPhase.PREPARING, plan.childId, plan.mode,
                reader = plan.reader)
        }
    }

    fun claim(requestId: String, now: Long): PendingPassiveListening? {
        val request = pending ?: return null
        if (request.claimed || request.requestId.toString() != requestId || !request.mayStart(now)) return null
        request.claimed = true
        return request
    }

    fun claimForService(requestId: String, now: Long, serviceId: UUID): PendingPassiveListening? {
        val current = mutableServiceInstance.value
        if (current?.id != serviceId || current.terminating) return null
        return claim(requestId, now)
    }

    fun mayCommit(request: PendingPassiveListening, now: Long) = pending === request && request.mayStart(now)

    fun start(request: PendingPassiveListening, now: Long): PassiveListeningLease? {
        if (!request.claimed || !mayCommit(request, now)) return null
        return PassiveListeningPolicy.startLease(request.plan, request.requestId, now).also {
            pending = null
            lease = it
            mutableState.value = PassiveListeningState(PassiveListeningPhase.PAUSED, request.plan.childId,
                request.plan.mode, request.plan.sequence.first(), it.expiresAtElapsedMillis, reader = request.plan.reader)
        }
    }

    fun publish(activeLease: PassiveListeningLease, phase: PassiveListeningPhase, ayah: AyahKey?) {
        if (lease !== activeLease) return
        mutableState.value = mutableState.value.copy(phase = phase, currentAyah = ayah, error = null)
    }

    fun finish(phase: PassiveListeningPhase = PassiveListeningPhase.STOPPED, error: PassiveListeningError? = null) {
        pending = null
        lease = null
        mutableState.value = PassiveListeningState(phase = phase, error = error)
    }

    /** An older service teardown cannot erase a newly issued foreground request. */
    fun finishOwned(requestId: UUID?, phase: PassiveListeningPhase = PassiveListeningPhase.STOPPED,
        error: PassiveListeningError? = null): Boolean {
        if (requestId == null || (pending?.requestId != requestId && lease?.requestId != requestId)) return false
        finish(phase, error)
        return true
    }

    fun serviceCreated(id: UUID) { mutableServiceInstance.value = PassiveServiceInstance(id) }

    fun serviceTerminating(id: UUID) {
        if (mutableServiceInstance.value?.id == id) mutableServiceInstance.value = PassiveServiceInstance(id, true)
    }

    fun serviceDestroyed(id: UUID) {
        // Retain the retired generation marker until a new instance registers. A controller
        // failure can be delivered after onDestroy; it still needs to recognize that race.
        if (mutableServiceInstance.value?.id == id) mutableServiceInstance.value = PassiveServiceInstance(id, true, true)
    }

    fun revoke() {
        finish()
        stopService?.invoke()
    }

    fun revokeChild(childId: ChildId) {
        if (pending?.plan?.childId == childId || lease?.childId == childId) revoke()
    }

    fun cancelPendingOnBackground() {
        if (pending != null) revoke()
    }
}

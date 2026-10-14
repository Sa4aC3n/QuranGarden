package com.qurangarden.app.quran

import com.qurangarden.core.audio.PassiveListeningEligibility
import com.qurangarden.core.audio.PassiveListeningPlan
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.journey.CompanionSession
import com.qurangarden.core.journey.CompanionState
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class PassiveListeningRuntimeTest {
    private val child = ChildId.parse("11111111-1111-4111-8111-111111111111")
    private val other = ChildId.parse("22222222-2222-4222-8222-222222222222")
    private val key = AyahKey(114, 1)
    private val plan = PassiveListeningPlan(CompanionState(CompanionSession(child,
        CompanionMode.BEDTIME, listOf(key))), 1)
    private var eligibility = PassiveListeningEligibility(child, true, false, false, false)

    @Before @After fun reset() {
        PassiveListeningRuntime.stopService = null
        PassiveListeningRuntime.pauseService = null
        PassiveListeningRuntime.resetService = null
        PassiveListeningRuntime.serviceInstance.value?.let { PassiveListeningRuntime.serviceDestroyed(it.id) }
        PassiveListeningRuntime.finish()
    }

    private fun issue() = PassiveListeningRuntime.issue(plan, 100) { eligibility }
    private fun start(request: PendingPassiveListening, now: Long) = run {
        PassiveListeningRuntime.claim(request.requestId.toString(), now)
        PassiveListeningRuntime.start(request, now)
    }

    @Test fun aForegroundRequestIsSingleUseAndCannotBeClaimedWithAnotherToken() {
        val request = issue()
        assertNull(PassiveListeningRuntime.claim("not-a-request", 101))
        assertSame(request, PassiveListeningRuntime.claim(request.requestId.toString(), 101))
        assertNull(PassiveListeningRuntime.claim(request.requestId.toString(), 101))
    }

    @Test fun backgroundDuringSourcePreparationRevokesItsClaimedRequest() {
        val request = issue()
        assertSame(request, PassiveListeningRuntime.claim(request.requestId.toString(), 101))
        eligibility = eligibility.copy(foreground = false)
        PassiveListeningRuntime.cancelPendingOnBackground()
        assertFalse(PassiveListeningRuntime.mayCommit(request, 102))
        assertNull(PassiveListeningRuntime.start(request, 102))
        assertEquals(PassiveListeningPhase.STOPPED, PassiveListeningRuntime.state.value.phase)
    }

    @Test fun foregroundChildScopeAndLearningAreRecheckedAfterSlowIO() {
        for (blocked in listOf(eligibility.copy(selectedChildId = other),
            eligibility.copy(childExists = false), eligibility.copy(learningActive = true),
            eligibility.copy(parentOpen = true), eligibility.copy(gateOpen = true))) {
            val request = issue()
            eligibility = blocked
            assertNull(PassiveListeningRuntime.start(request, 102))
            eligibility = PassiveListeningEligibility(child, true, false, false, false)
        }
    }

    @Test fun anExpiredPendingTapCannotBecomeALiveLease() {
        val request = issue()
        assertNull(PassiveListeningRuntime.claim(request.requestId.toString(), 30_100))
        assertNull(PassiveListeningRuntime.start(request, 30_100))
    }

    @Test fun explicitStopCancelsBothPendingAndActivePlayback() {
        var stops = 0
        val request = issue()
        PassiveListeningRuntime.stopService = { stops++ }
        PassiveListeningRuntime.revoke()
        assertEquals(1, stops)
        assertNull(PassiveListeningRuntime.start(request, 102))
        val next = issue()
        assertNotNull(start(next, 102))
        PassiveListeningRuntime.revoke()
        assertNull(PassiveListeningRuntime.lease)
        assertEquals(PassiveListeningState(), PassiveListeningRuntime.state.value)
    }

    @Test fun aNewRequestRevokesTheOldPreparationAndStalePlayEvents() {
        val old = issue()
        val oldLease = start(old, 101)!!
        val next = issue()
        assertNull(PassiveListeningRuntime.start(old, 102))
        PassiveListeningRuntime.publish(oldLease, PassiveListeningPhase.PLAYING, key)
        assertEquals(PassiveListeningPhase.PREPARING, PassiveListeningRuntime.state.value.phase)
        assertEquals(next.plan.childId, PassiveListeningRuntime.state.value.childId)
    }

    @Test fun backgroundCanDetachAnAlreadyExplicitlyStartedLeaseWithoutAutoplay() {
        val request = issue()
        val lease = start(request, 101)!!
        PassiveListeningRuntime.publish(lease, PassiveListeningPhase.PLAYING, key)
        eligibility = eligibility.copy(foreground = false)
        PassiveListeningRuntime.cancelPendingOnBackground()
        assertSame(lease, PassiveListeningRuntime.lease)
        assertEquals(PassiveListeningPhase.PLAYING, PassiveListeningRuntime.state.value.phase)
    }

    @Test fun pausedListeningDoesNotExtendTheFiniteDeadline() {
        val lease = start(issue(), 101)!!
        PassiveListeningRuntime.publish(lease, PassiveListeningPhase.PAUSED, key)
        assertEquals(60_101L, PassiveListeningRuntime.state.value.expiresAtElapsedMillis)
        assertFalse(lease.mayContinue(60_101, true))
        PassiveListeningRuntime.finish(PassiveListeningPhase.TIMER_FINISHED)
        assertNull(PassiveListeningRuntime.lease)
        PassiveListeningRuntime.publish(lease, PassiveListeningPhase.PLAYING, key)
        assertEquals(PassiveListeningPhase.TIMER_FINISHED, PassiveListeningRuntime.state.value.phase)
    }

    @Test fun deletingTheActiveChildRevokesAudioButAnotherChildDeletionDoesNot() {
        val lease = start(issue(), 101)!!
        PassiveListeningRuntime.revokeChild(other)
        assertSame(lease, PassiveListeningRuntime.lease)
        PassiveListeningRuntime.revokeChild(child)
        assertNull(PassiveListeningRuntime.lease)
        assertEquals(PassiveListeningPhase.STOPPED, PassiveListeningRuntime.state.value.phase)
    }

    @Test fun processDeathOrRestoreCannotRecreateAPlaybackLeaseFromACompanionCursor() {
        val request = issue()
        assertNotNull(start(request, 101))
        PassiveListeningRuntime.finish()
        assertNull(PassiveListeningRuntime.lease)
        assertNull(PassiveListeningRuntime.claim(request.requestId.toString(), 102))
        assertNull(PassiveListeningRuntime.start(request, 102))
    }

    @Test fun serviceFinishRemovesChildIdentityAndCurrentAyahFromPublicState() {
        val lease = start(issue(), 101)!!
        PassiveListeningRuntime.publish(lease, PassiveListeningPhase.PLAYING, key)
        PassiveListeningRuntime.finish(PassiveListeningPhase.ERROR, PassiveListeningError.PLAYBACK_FAILED)
        assertNull(PassiveListeningRuntime.state.value.childId)
        assertNull(PassiveListeningRuntime.state.value.currentAyah)
        assertNull(PassiveListeningRuntime.state.value.expiresAtElapsedMillis)
        assertEquals(PassiveListeningError.PLAYBACK_FAILED, PassiveListeningRuntime.state.value.error)
    }

    @Test fun unclaimedRequestCannotStartEvenWithAValidLiveScope() {
        val request = issue()
        assertNull(PassiveListeningRuntime.start(request, 101))
        assertNotNull(start(request, 101))
        assertNull(PassiveListeningRuntime.start(request, 102))
    }

    @Test fun olderServiceDestructionCannotEraseANewPendingRequest() {
        val old = issue()
        assertNotNull(start(old, 101))
        val next = issue()
        assertFalse(PassiveListeningRuntime.finishOwned(old.requestId))
        assertEquals(PassiveListeningPhase.PREPARING, PassiveListeningRuntime.state.value.phase)
        assertNotNull(start(next, 102))
        assertFalse(PassiveListeningRuntime.finishOwned(old.requestId))
        assertTrue(PassiveListeningRuntime.finishOwned(next.requestId, PassiveListeningPhase.COMPLETE))
        assertEquals(PassiveListeningPhase.COMPLETE, PassiveListeningRuntime.state.value.phase)
    }

    @Test fun replacingAPlanResetsPlaybackWithoutTerminatingALiveService() {
        val service = java.util.UUID.randomUUID()
        PassiveListeningRuntime.serviceCreated(service)
        val first = issue()
        assertSame(first, PassiveListeningRuntime.claimForService(first.requestId.toString(), 101, service))
        assertNotNull(PassiveListeningRuntime.start(first, 101))
        var stops = 0
        var resets = 0
        PassiveListeningRuntime.stopService = { stops++ }
        PassiveListeningRuntime.resetService = { resets++ }
        val replacement = issue()
        assertEquals(0, stops)
        assertEquals(1, resets)
        assertFalse(PassiveListeningRuntime.serviceInstance.value!!.terminating)
        assertSame(replacement, PassiveListeningRuntime.claimForService(replacement.requestId.toString(), 102, service))
        assertNotNull(PassiveListeningRuntime.start(replacement, 102))
    }

    @Test fun retiringInstanceCannotClaimTheNewTokenEvenBeforeOnDestroy() {
        val retired = java.util.UUID.randomUUID()
        PassiveListeningRuntime.serviceCreated(retired)
        PassiveListeningRuntime.serviceTerminating(retired)
        val request = issue()
        assertNull(PassiveListeningRuntime.claimForService(request.requestId.toString(), 101, retired))
        assertFalse(request.claimed)
        assertTrue(PassiveListeningRuntime.mayCommit(request, 101))
        PassiveListeningRuntime.serviceDestroyed(retired)
        val next = java.util.UUID.randomUUID()
        PassiveListeningRuntime.serviceCreated(next)
        assertSame(request, PassiveListeningRuntime.claimForService(request.requestId.toString(), 102, next))
        assertNotNull(PassiveListeningRuntime.start(request, 102))
    }

    @Test fun olderInstanceCannotClaimAfterNewServiceCreationOrEraseItsGeneration() {
        val old = java.util.UUID.randomUUID()
        val current = java.util.UUID.randomUUID()
        PassiveListeningRuntime.serviceCreated(old)
        val request = issue()
        PassiveListeningRuntime.serviceCreated(current)
        assertNull(PassiveListeningRuntime.claimForService(request.requestId.toString(), 101, old))
        PassiveListeningRuntime.serviceTerminating(old)
        PassiveListeningRuntime.serviceDestroyed(old)
        assertEquals(current, PassiveListeningRuntime.serviceInstance.value!!.id)
        assertFalse(PassiveListeningRuntime.serviceInstance.value!!.terminating)
        assertSame(request, PassiveListeningRuntime.claimForService(request.requestId.toString(), 102, current))
    }

    @Test fun retirementWaitCannotBypassForegroundRevocationOrPendingTimeout() {
        val service = java.util.UUID.randomUUID()
        PassiveListeningRuntime.serviceCreated(service)
        val backgrounded = issue()
        eligibility = eligibility.copy(foreground = false)
        assertNull(PassiveListeningRuntime.claimForService(backgrounded.requestId.toString(), 101, service))
        eligibility = eligibility.copy(foreground = true)
        val expired = issue()
        assertNull(PassiveListeningRuntime.claimForService(expired.requestId.toString(), 30_100, service))
        assertNull(PassiveListeningRuntime.lease)
    }

    @Test fun aNewSecurityEpochRevokesSlowPreparationEvenForTheSameVisibleChild() {
        val request = issue()
        eligibility = eligibility.copy(securityEpoch = 1)
        assertNull(PassiveListeningRuntime.claim(request.requestId.toString(), 101))
        assertNull(PassiveListeningRuntime.start(request, 102))
        assertFalse(PassiveListeningRuntime.mayCommit(request, 102))
    }

    @Test fun serviceStateAndFiniteLeaseKeepTheExactSelectedReader() {
        val selected = PassiveListeningPlan(CompanionState(CompanionSession(child,
            CompanionMode.BEDTIME, listOf(key))), 15, AudioReader.SUDAIS)
        eligibility = eligibility.copy(reader = AudioReader.SUDAIS)
        val request = PassiveListeningRuntime.issue(selected, 100) { eligibility }
        assertEquals(AudioReader.SUDAIS, PassiveListeningRuntime.state.value.reader)
        val lease = start(request, 101)!!
        assertEquals(AudioReader.SUDAIS, lease.reader)
        assertEquals(AudioReader.SUDAIS, PassiveListeningRuntime.state.value.reader)
        PassiveListeningRuntime.finish()
        assertNull(PassiveListeningRuntime.state.value.reader)
    }

    @Test fun changedReaderRevokesPendingVerificationWithoutStartingAnotherReader() {
        val selected = PassiveListeningPlan(CompanionState(CompanionSession(child,
            CompanionMode.BEDTIME, listOf(key))), 15, AudioReader.SUDAIS)
        eligibility = eligibility.copy(reader = AudioReader.SUDAIS)
        val request = PassiveListeningRuntime.issue(selected, 100) { eligibility }
        eligibility = eligibility.copy(reader = AudioReader.MISHARY)
        assertNull(PassiveListeningRuntime.claim(request.requestId.toString(), 101))
        assertNull(PassiveListeningRuntime.start(request, 101))
        assertNull(PassiveListeningRuntime.lease)
    }
}

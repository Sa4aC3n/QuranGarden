package com.qurangarden.core.audio

import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.journey.CompanionSession
import com.qurangarden.core.journey.CompanionState
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PassiveListeningPolicyTest {
    private val child = ChildId.parse("11111111-1111-4111-8111-111111111111")
    private val other = ChildId.parse("22222222-2222-4222-8222-222222222222")
    private val keys = listOf(AyahKey(114, 1), AyahKey(114, 2), AyahKey(114, 3))
    private fun plan(mode: CompanionMode = CompanionMode.DAY_COMPANION, minutes: Int = 15) =
        PassiveListeningPlan(CompanionState(CompanionSession(child, mode, keys, 2)), minutes)
    private val allowed = PassiveListeningEligibility(child, true, false, false, false)

    @Test fun selectedChildAndExplicitForegroundTapAreRequired() {
        assertTrue(allowed.mayStart(plan()))
        assertFalse(allowed.copy(selectedChildId = other).mayStart(plan()))
        assertFalse(allowed.copy(selectedChildId = null).mayStart(plan()))
        assertFalse(allowed.copy(foreground = false).mayStart(plan()))
        assertFalse(allowed.copy(childExists = false).mayStart(plan()))
    }

    @Test fun recallTeacherPracticeParentAndPinScreensCannotStartPassiveAudio() {
        for (blocked in listOf(allowed.copy(learningActive = true), allowed.copy(parentOpen = true),
            allowed.copy(gateOpen = true))) assertFalse(blocked.mayStart(plan()))
    }

    @Test fun backgroundingBeforePreparationFinishesRevokesThePendingTap() {
        assertTrue(PassiveListeningPolicy.pendingStartAllowed(plan(), allowed, 100, 101))
        assertFalse(PassiveListeningPolicy.pendingStartAllowed(plan(), allowed.copy(foreground = false), 100, 101))
        assertFalse(PassiveListeningPolicy.pendingStartAllowed(plan(), allowed.copy(learningActive = true), 100, 101))
    }

    @Test fun pendingTapHasFiniteMonotonicTimeout() {
        assertTrue(PassiveListeningPolicy.pendingStartAllowed(plan(), allowed, 100, 30_099))
        assertFalse(PassiveListeningPolicy.pendingStartAllowed(plan(), allowed, 100, 30_100))
        assertFalse(PassiveListeningPolicy.pendingStartAllowed(plan(), allowed, 100, 99))
        assertFalse(PassiveListeningPolicy.pendingStartAllowed(plan(), allowed, -1, 0))
    }

    @Test fun onlyPassiveCompanionAndBedtimePlansAreAvailable() {
        assertEquals(CompanionMode.DAY_COMPANION, plan().mode)
        assertEquals(CompanionMode.BEDTIME, plan(CompanionMode.BEDTIME).mode)
        assertEquals(keys.flatMap { listOf(it, it) }, plan().sequence)
    }

    @Test fun persistedCursorResumesTheRemainingSequenceOnlyAfterAnExplicitTap() {
        val state = CompanionState(CompanionSession(child, CompanionMode.BEDTIME, keys, 3), 1, 2)
        assertFalse(state.autoPlayOnRestore)
        assertEquals(listOf(keys[1], keys[2], keys[2], keys[2]), PassiveListeningPlan(state, 10).sequence)
    }

    @Test fun sequenceIsDefensivelyCopiedAndCannotBeMutated() {
        val mutable = keys.toMutableList()
        val plan = PassiveListeningPlan(CompanionState(CompanionSession(child, CompanionMode.BEDTIME, mutable)), 5)
        mutable.clear()
        assertEquals(keys, plan.sequence)
        assertThrows(UnsupportedOperationException::class.java) { (plan.sequence as MutableList).clear() }
    }

    @Test fun finiteTimerBoundsApplyToEveryPassiveMode() {
        for (mode in CompanionMode.entries) {
            assertEquals(1, plan(mode, 1).timerMinutes)
            assertEquals(60, plan(mode, 60).timerMinutes)
            assertThrows(IllegalArgumentException::class.java) { plan(mode, 0) }
            assertThrows(IllegalArgumentException::class.java) { plan(mode, 61) }
        }
    }

    @Test fun activeLeaseCanContinueWithScreenOffButExpiresAtExactDeadline() {
        val id = UUID.randomUUID()
        val lease = PassiveListeningPolicy.startLease(plan(minutes = 1), id, 100)
        assertEquals(id, lease.requestId)
        assertEquals(child, lease.childId)
        assertTrue(lease.mayContinue(60_099, true))
        assertFalse(lease.mayContinue(60_100, true))
    }

    @Test fun childDeletionAndMonotonicClockResetInvalidateAnActiveLease() {
        val lease = PassiveListeningPolicy.startLease(plan(), UUID.randomUUID(), 100)
        assertFalse(lease.mayContinue(100, false))
        assertFalse(lease.mayContinue(99, true))
        assertFalse(lease.mayContinue(-1, true))
    }

    @Test fun malformedOrExcessiveLeaseCannotBeImportedAsPermissionToPlay() {
        val id = UUID.randomUUID()
        assertThrows(IllegalArgumentException::class.java) { PassiveListeningLease(id, child, -1, 100) }
        assertThrows(IllegalArgumentException::class.java) { PassiveListeningLease(id, child, 100, 100) }
        assertThrows(IllegalArgumentException::class.java) { PassiveListeningLease(id, child, 0, 3_600_001) }
        assertThrows(IllegalArgumentException::class.java) {
            PassiveListeningPolicy.startLease(plan(), id, Long.MAX_VALUE)
        }
    }

    @Test fun largestAuthorizedSequenceRemainsBounded() {
        val state = CompanionState(CompanionSession(child, CompanionMode.DAY_COMPANION,
            (1..20).map { AyahKey(2, it) }, 10))
        assertEquals(200, PassiveListeningPlan(state, 60).sequence.size)
        assertFalse(state.session.grantsMastery)
        assertFalse(state.session.showCelebration)
    }

    @Test fun passivePlanAndLeaseCaptureTheExplicitReaderWithoutFallback() {
        val state = CompanionState(CompanionSession(child, CompanionMode.BEDTIME, keys))
        val selected = PassiveListeningPlan(state, 15, AudioReader.SUDAIS)
        assertEquals(AudioReader.SUDAIS, selected.reader)
        assertFalse(allowed.mayStart(selected))
        assertTrue(allowed.copy(reader = AudioReader.SUDAIS).mayStart(selected))
        assertEquals(AudioReader.SUDAIS,
            PassiveListeningPolicy.startLease(selected, UUID.randomUUID(), 100).reader)
    }

    @Test fun readerChangeDuringPendingSourceVerificationInvalidatesTheTap() {
        val state = CompanionState(CompanionSession(child, CompanionMode.DAY_COMPANION, keys))
        val selected = PassiveListeningPlan(state, 15, AudioReader.SUDAIS)
        assertTrue(PassiveListeningPolicy.pendingStartAllowed(selected,
            allowed.copy(reader = AudioReader.SUDAIS), 100, 101))
        assertFalse(PassiveListeningPolicy.pendingStartAllowed(selected, allowed, 100, 101))
    }
}

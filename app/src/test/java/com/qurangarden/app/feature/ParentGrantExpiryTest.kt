package com.qurangarden.app.feature

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ParentGrantExpiryTest {
    @Test fun cancellingAnUnrelatedGateDoesNotKeepTheParentZoneOpenPastItsGrant() = runTest {
        var parentOpen = true
        var gateOpen = true
        var operationEpoch = 7
        val deadline = 100L
        launch { awaitParentGrantExpiry(deadline, { deadline }, { testScheduler.currentTime }) { parentOpen = false } }
        runCurrent()
        advanceTimeBy(50)
        gateOpen = false; operationEpoch++
        assertFalse(gateOpen)
        assertEquals(8, operationEpoch)
        assertTrue(parentOpen)
        advanceTimeBy(50); runCurrent()
        assertFalse(parentOpen)
    }

    @Test fun anEarlierTimerCannotExpireAFreshParentGrant() = runTest {
        var deadline = 100L
        var expirations = 0
        launch { awaitParentGrantExpiry(100, { deadline }, { testScheduler.currentTime }) { expirations++ } }
        runCurrent(); advanceTimeBy(50)
        deadline = 200
        launch { awaitParentGrantExpiry(200, { deadline }, { testScheduler.currentTime }) { expirations++ } }
        runCurrent(); advanceTimeBy(50); runCurrent()
        assertEquals(0, expirations)
        advanceTimeBy(100); runCurrent()
        assertEquals(1, expirations)
    }

    @Test fun aRevokedGrantDoesNotReceiveAnObsoleteTimerCallback() = runTest {
        var deadline = 100L
        var expirations = 0
        launch { awaitParentGrantExpiry(100, { deadline }, { testScheduler.currentTime }) { expirations++ } }
        runCurrent(); advanceTimeBy(50); deadline = 0
        advanceTimeBy(50); runCurrent()
        assertEquals(0, expirations)
    }

    @Test fun aDelayedMainDispatcherClosesAnAlreadyExpiredParentZoneImmediately() = runTest {
        var expired = false
        advanceTimeBy(150)
        launch { awaitParentGrantExpiry(100, { 100 }, { testScheduler.currentTime }) { expired = true } }
        runCurrent()
        assertTrue(expired)
    }
}

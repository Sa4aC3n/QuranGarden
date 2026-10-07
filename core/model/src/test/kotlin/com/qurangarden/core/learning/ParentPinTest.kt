package com.qurangarden.core.learning

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class ParentPinTest {
    private val hasher = ParentPinHasher()
    private val at = Instant.parse("2026-10-07T00:00:00Z")
    private fun clock(time: Instant = at) = Clock.fixed(time, ZoneOffset.UTC)

    @Test fun correctPinVerifiesWrongPinAndTamperedHashesDoNot() {
        val credential = hasher.hash("246810".toCharArray())
        assertTrue(hasher.verify("246810".toCharArray(), credential))
        assertFalse(hasher.verify("246811".toCharArray(), credential))
        assertFalse(hasher.verify("246810".toCharArray(), credential.copy(
            hashBase64 = Base64.getEncoder().encodeToString(ByteArray(32)))))
        assertEquals(120_000, credential.iterations)
        assertEquals(16, Base64.getDecoder().decode(credential.saltBase64).size)
        assertNotEquals(credential.saltBase64, hasher.hash("246810".toCharArray()).saltBase64)
    }

    @Test fun onlySixAsciiDigitsAreAcceptedAndMalformedCredentialsAreRejected() {
        listOf("", "12345", "1234567", "abcdef", "١٢٣٤٥٦").forEach {
            assertThrows(IllegalArgumentException::class.java) { hasher.hash(it.toCharArray()) }
        }
        val salt = Base64.getEncoder().encodeToString(ByteArray(16))
        val hash = Base64.getEncoder().encodeToString(ByteArray(32))
        assertThrows(IllegalArgumentException::class.java) { PinCredential(salt, hash, 119_999) }
        assertThrows(IllegalArgumentException::class.java) { PinCredential(salt, hash, 1_000_001) }
        assertThrows(IllegalArgumentException::class.java) { PinCredential("invalid!", hash, 120_000) }
        assertThrows(IllegalArgumentException::class.java) {
            PinCredential(Base64.getEncoder().encodeToString(ByteArray(15)), hash, 120_000)
        }
    }

    @Test fun durableThrottleLocksOnFifthAttemptAndReopensAtTheExactBoundary() {
        var state = PinThrottleState()
        repeat(4) { state = PinThrottle.failed(state, clock()); assertTrue(PinThrottle.canAttempt(state, clock())) }
        state = PinThrottle.failed(state, clock())
        assertFalse(PinThrottle.canAttempt(state, clock(at.plusSeconds(299))))
        assertEquals(state, PinThrottle.failed(state, clock(at.plusSeconds(299))))
        assertEquals(5, state.failedAttempts)
        assertEquals(at.plusSeconds(300), state.lockedUntil)
        val restored = PinThrottleState(state.failedAttempts, state.lockedUntil)
        assertTrue(PinThrottle.canAttempt(restored, clock(at.plusSeconds(300))))
        assertEquals(1, PinThrottle.failed(restored, clock(at.plusSeconds(300))).failedAttempts)
    }

    @Test fun correctPinCannotBypassAnActiveLockAndGateClearsCallerBuffer() {
        val credential = hasher.hash("246810".toCharArray())
        val locked = PinThrottleState(5, at.plusSeconds(300))
        val pin = "246810".toCharArray()
        val denied = ParentPinGate(hasher).attempt(pin, credential, locked, clock())
        assertFalse(denied.authenticated)
        assertEquals(locked, denied.throttle)
        assertArrayEquals(CharArray(6), pin)
        val accepted = ParentPinGate(hasher).attempt("246810".toCharArray(), credential, locked, clock(at.plusSeconds(300)))
        assertTrue(accepted.authenticated)
        assertEquals(PinThrottleState(), accepted.throttle)
    }
}

package com.qurangarden.core.learning

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class PinCredential(val saltBase64: String, val hashBase64: String, val iterations: Int) {
    init {
        require(iterations in ParentPinHasher.MIN_ITERATIONS..ParentPinHasher.MAX_ITERATIONS)
        require(Base64.getDecoder().decode(saltBase64).size == ParentPinHasher.SALT_BYTES)
        require(Base64.getDecoder().decode(hashBase64).size == ParentPinHasher.HASH_BYTES)
    }
}

class ParentPinHasher(private val random: SecureRandom = SecureRandom()) {
    companion object {
        const val PIN_LENGTH = 6
        const val MIN_ITERATIONS = 120_000
        const val MAX_ITERATIONS = 1_000_000
        const val SALT_BYTES = 16
        const val HASH_BYTES = 32
    }

    fun hash(pin: CharArray): PinCredential {
        require(valid(pin)) { "PIN must contain six ASCII digits." }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        return PinCredential(Base64.getEncoder().encodeToString(salt),
            Base64.getEncoder().encodeToString(derive(pin, salt, MIN_ITERATIONS)), MIN_ITERATIONS)
    }

    fun verify(pin: CharArray, credential: PinCredential): Boolean {
        if (!valid(pin)) return false
        val actual = derive(pin, Base64.getDecoder().decode(credential.saltBase64), credential.iterations)
        return try { MessageDigest.isEqual(Base64.getDecoder().decode(credential.hashBase64), actual) }
        finally { actual.fill(0) }
    }

    private fun valid(pin: CharArray): Boolean = pin.size == PIN_LENGTH && pin.all { it in '0'..'9' }

    private fun derive(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, HASH_BYTES * 8)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
}

/** Persist this state alongside the credential; process recreation must not reset attempt limits. */
data class PinThrottleState(val failedAttempts: Int = 0, val lockedUntil: Instant? = null) {
    init {
        require(failedAttempts in 0..PinThrottle.MAX_ATTEMPTS)
        require(failedAttempts < PinThrottle.MAX_ATTEMPTS || lockedUntil != null)
    }
}

object PinThrottle {
    const val MAX_ATTEMPTS = 5
    val LOCK_DURATION: Duration = Duration.ofMinutes(5)

    fun canAttempt(state: PinThrottleState, clock: Clock): Boolean =
        state.lockedUntil?.let { !clock.instant().isBefore(it) } ?: true

    fun failed(state: PinThrottleState, clock: Clock): PinThrottleState {
        if (!canAttempt(state, clock)) return state
        val count = (if (state.lockedUntil != null) 0 else state.failedAttempts) + 1
        return PinThrottleState(count, if (count == MAX_ATTEMPTS) clock.instant().plus(LOCK_DURATION) else null)
    }
}

data class PinAttemptResult(val authenticated: Boolean, val throttle: PinThrottleState)

class ParentPinGate(private val hasher: ParentPinHasher = ParentPinHasher()) {
    fun attempt(pin: CharArray, credential: PinCredential, throttle: PinThrottleState, clock: Clock): PinAttemptResult {
        return try {
            if (!PinThrottle.canAttempt(throttle, clock)) PinAttemptResult(false, throttle)
            else if (hasher.verify(pin, credential)) PinAttemptResult(true, PinThrottleState())
            else PinAttemptResult(false, PinThrottle.failed(throttle, clock))
        } finally { pin.fill('\u0000') }
    }
}

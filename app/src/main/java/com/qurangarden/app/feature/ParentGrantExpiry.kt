package com.qurangarden.app.feature

import kotlinx.coroutines.delay

/** A gate cancellation can revoke a pending operation without extending its parent session. */
internal suspend fun awaitParentGrantExpiry(deadline: Long, currentDeadline: () -> Long,
    elapsedMillis: () -> Long, onExpired: () -> Unit) {
    require(deadline >= 0)
    delay((deadline - elapsedMillis()).coerceAtLeast(0))
    if (currentDeadline() == deadline && elapsedMillis() >= deadline) onExpired()
}

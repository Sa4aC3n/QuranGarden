package com.qurangarden.app.quran

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionError
import com.google.common.util.concurrent.ListenableFuture
import com.qurangarden.core.audio.PassiveListeningEligibility
import com.qurangarden.core.audio.PassiveListeningPlan
import com.qurangarden.core.model.ChildId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Separate from learning audio. An explicit visible companion/bedtime tap can start it.
 * Background only detaches transport; navigation, profile changes, deletion, logout and restore
 * must call stop(). There is deliberately no persistent "background enabled" preference.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PassiveListeningController(context: Context,
    private val eligibility: () -> PassiveListeningEligibility,
) {
    private val context = context.applicationContext
    val state = PassiveListeningRuntime.state
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var connectionGeneration = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var reconnect: Job? = null

    fun start(plan: PassiveListeningPlan) {
        requireMainThread()
        if (!eligibility().mayStart(plan)) { stop(); return }
        val request = PassiveListeningRuntime.issue(plan, SystemClock.elapsedRealtime(), eligibility)
        connect(request = request) { connected -> sendStart(connected, request, 0) }
    }

    fun pause() {
        requireMainThread()
        PassiveListeningRuntime.pauseService?.invoke()
    }

    /** This is a fresh user action, not restoration or automatic resume. */
    fun resume() {
        requireMainThread()
        val current = PassiveListeningRuntime.lease ?: return
        if (!eligibility().mayControl(current)) { stop(); return }
        connect {
            // Connection is asynchronous: a different owner/reader can become active meanwhile.
            if (PassiveListeningRuntime.lease === current && eligibility().mayControl(current)) it.play()
            else stop()
        }
    }

    fun stop() {
        requireMainThread()
        PassiveListeningRuntime.revoke()
        detach()
    }

    fun stopChild(childId: ChildId) {
        requireMainThread()
        PassiveListeningRuntime.revokeChild(childId)
        if (PassiveListeningRuntime.lease == null) detach()
    }

    /** Pending preparation cannot turn a backgrounded tap into a foreground-service start. */
    fun onBackground() {
        requireMainThread()
        PassiveListeningRuntime.cancelPendingOnBackground()
        detach()
    }

    fun onForeground() {
        requireMainThread()
        val active = PassiveListeningRuntime.lease ?: return
        if (!eligibility().mayControl(active)) { stop(); return }
        // Reconnect for transport/state only. Never call play here.
        connect {}
    }

    /** VM disposal can detach a playing service. Call stop() for explicit exit/revocation. */
    fun detach() {
        requireMainThread()
        connectionGeneration++
        reconnect?.cancel()
        reconnect = null
        controllerFuture?.let(MediaController::releaseFuture)
        controllerFuture = null
        controller = null
    }

    private fun connect(request: PendingPassiveListening? = null, attempt: Int = 0,
        action: (MediaController) -> Unit) {
        controller?.takeIf { it.isConnected }?.let { action(it); return }
        detach()
        val expected = connectionGeneration
        val future = MediaController.Builder(context, SessionToken(context,
            ComponentName(context, PassiveListeningService::class.java)))
            .setApplicationLooper(Looper.getMainLooper()).buildAsync()
        controllerFuture = future
        future.addListener({
            if (expected != connectionGeneration || controllerFuture !== future) return@addListener
            try {
                val connected = future.get()
                controller = connected
                action(connected)
            } catch (_: Exception) {
                val retired = PassiveListeningRuntime.serviceInstance.value?.takeIf { it.terminating }
                if (request != null && retired != null &&
                    PassiveListeningRuntime.mayCommit(request, SystemClock.elapsedRealtime())) {
                    retryFreshInstance(request, retired, attempt)
                } else rejectRequest(request)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun retryFreshInstance(request: PendingPassiveListening, retired: PassiveServiceInstance, attempt: Int) {
        detach()
        if (attempt >= 2 || !PassiveListeningRuntime.mayCommit(request, SystemClock.elapsedRealtime())) {
            rejectRequest(request)
            return
        }
        reconnect = scope.launch {
            try {
                // No sleep/autoplay loop: wait for the exact retired instance to leave before
                // redeeming the same unclaimed, still-visible, finite foreground consent token.
                withTimeout(5_000L) {
                    PassiveListeningRuntime.serviceInstance.first { it == null || it.destroyed || it.id != retired.id }
                }
                if (!PassiveListeningRuntime.mayCommit(request, SystemClock.elapsedRealtime())) return@launch
                reconnect = null
                connect(request, attempt + 1) { connected -> sendStart(connected, request, attempt + 1) }
            } catch (_: TimeoutCancellationException) { rejectRequest(request) }
            catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { rejectRequest(request) }
        }
    }

    private fun sendStart(connected: MediaController, request: PendingPassiveListening, attempt: Int) {
        if (!PassiveListeningRuntime.mayCommit(request, SystemClock.elapsedRealtime())) return
        val args = Bundle().apply { putString(PassiveListeningService.REQUEST_ID, request.requestId.toString()) }
        val result = connected.sendCustomCommand(SessionCommand(PassiveListeningService.START_COMMAND, Bundle.EMPTY), args)
        result.addListener({
            val code = try { result.get().resultCode } catch (_: Exception) { SessionError.ERROR_UNKNOWN }
            val retired = PassiveListeningRuntime.serviceInstance.value?.takeIf { it.terminating }
            if (code == SessionError.ERROR_INVALID_STATE && retired != null &&
                PassiveListeningRuntime.mayCommit(request, SystemClock.elapsedRealtime())) {
                retryFreshInstance(request, retired, attempt)
            } else if (code != SessionResult.RESULT_SUCCESS) rejectRequest(request)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun rejectRequest(request: PendingPassiveListening?) {
        if (request == null) PassiveListeningRuntime.revoke()
        else {
            if (!PassiveListeningRuntime.finishOwned(request.requestId,
                PassiveListeningPhase.ERROR, PassiveListeningError.START_REJECTED)) return
            PassiveListeningRuntime.stopService?.invoke()
        }
        detach()
    }

    private fun requireMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "Passive listening controls require the main thread." }
    }
}

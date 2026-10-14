package com.qurangarden.app.quran

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.qurangarden.app.MainActivity
import com.qurangarden.app.R
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.downloads.VerifiedAudioFiles
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.audio.PassiveListeningLease
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.model.AyahKey
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Finite passive audio only. This service never opens a learning session or writes evidence.
 * Media3 supplies the foreground media notification and lock-screen pause/stop controls.
 * A process-only, foreground user request selects a canonical, verified clipped playlist.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PassiveListeningService : MediaSessionService() {
    private val instanceId = UUID.randomUUID()
    private var terminating = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private var preparation: Job? = null
    private var monitor: Job? = null
    private var activeLease: PassiveListeningLease? = null
    private var ownedRequestId: UUID? = null
    private val databaseMutex = Mutex()
    private var database: QuranGardenDatabase? = null
    @Volatile private var databaseClosed = false
    private var keys: List<AyahKey> = emptyList()
    private var sources: List<Boolean> = emptyList()
    private var audioCatalog: MappedAudioCatalog? = null
    private val localFiles by lazy { VerifiedAudioFiles(this) }
    private val stopCallback: () -> Unit = { finish() }
    private val pauseCallback: () -> Unit = { player?.pause() }
    private val resetCallback: () -> Unit = { if (!terminating) clearPlayback() }

    override fun onCreate() {
        super.onCreate()
        setShowNotificationForIdlePlayer(SHOW_NOTIFICATION_FOR_IDLE_PLAYER_NEVER)
        setListener(object : Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                finish(PassiveListeningPhase.ERROR, PassiveListeningError.START_REJECTED)
            }
        })
        val exo = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    val lease = activeLease ?: return
                    PassiveListeningRuntime.publish(lease,
                        if (isPlaying) PassiveListeningPhase.PLAYING else PassiveListeningPhase.PAUSED, currentAyah())
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    activeLease?.let { PassiveListeningRuntime.publish(it,
                        if (isPlaying) PassiveListeningPhase.PLAYING else PassiveListeningPhase.PAUSED, currentAyah()) }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED && activeLease != null) finish(PassiveListeningPhase.COMPLETE)
                }

                override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                    // A focus interruption requires a fresh transport tap; focus gain cannot autoplay.
                    if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) pause()
                }

                override fun onPlayerError(error: PlaybackException) {
                    val key = currentAyah()
                    val catalog = audioCatalog
                    val localFailed = sources.getOrNull(currentMediaItemIndex) == true
                    if (localFailed && key != null && catalog != null) scope.launch {
                        try { localFiles.invalidate(catalog, key.surah) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: IOException) { /* Retry must still pass the original verified source boundary. */ }
                    }
                    finish(PassiveListeningPhase.ERROR, PassiveListeningError.PLAYBACK_FAILED)
                }
            })
        }
        player = exo
        // Even notification/Bluetooth play cannot revive an expired, stopped or restored request.
        val guardedPlayer = object : ForwardingPlayer(exo) {
            override fun play() { if (transportMayPlay()) super.play() }
            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (!playWhenReady || transportMayPlay()) super.setPlayWhenReady(playWhenReady)
            }
            override fun stop() { finish() }
        }
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, guardedPlayer).setSessionActivity(activity)
            .setCallback(PassiveSessionCallback()).build().also(::addSession)
        PassiveListeningRuntime.stopService = stopCallback
        PassiveListeningRuntime.pauseService = pauseCallback
        PassiveListeningRuntime.resetService = resetCallback
        PassiveListeningRuntime.serviceCreated(instanceId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session?.takeIf { !terminating && (controllerInfo.uid == Process.myUid() || controllerInfo.isTrusted) }

    /** No sticky restart, boot receiver or persisted playback-resumption playlist. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Dismissing the app is an explicit exit. Screen-off/background alone remains supported.
        finish()
    }

    override fun onDestroy() {
        preparation?.cancel()
        monitor?.cancel()
        scope.cancel()
        databaseClosed = true
        // Cancel readers first, then wait for any already-running scoped query before closing
        // this service's connection. Do not block the main service lifecycle on database IO.
        CoroutineScope(Dispatchers.IO).launch {
            databaseMutex.withLock { database?.close(); database = null }
        }
        if (PassiveListeningRuntime.stopService === stopCallback) {
            PassiveListeningRuntime.stopService = null
            PassiveListeningRuntime.pauseService = null
            PassiveListeningRuntime.resetService = null
            PassiveListeningRuntime.finishOwned(ownedRequestId)
        }
        PassiveListeningRuntime.serviceDestroyed(instanceId)
        session?.release()
        session = null
        player?.release()
        player = null
        super.onDestroy()
    }

    private inner class PassiveSessionCallback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (controller.uid != Process.myUid() && !controller.isTrusted) return MediaSession.ConnectionResult.reject()
            val commands = SessionCommands.Builder().apply {
                // Only the app can redeem an in-memory foreground consent token.
                if (controller.uid == Process.myUid()) add(SessionCommand(START_COMMAND, Bundle.EMPTY))
            }.build()
            val transport = Player.Commands.Builder().addAll(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands).setAvailablePlayerCommands(transport).build()
        }

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            // A stopping instance must never claim a new token that its onDestroy would revoke.
            if (terminating) return Futures.immediateFuture(SessionResult(SessionError.ERROR_INVALID_STATE))
            if (controller.uid != Process.myUid() || customCommand.customAction != START_COMMAND) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            }
            val token = args.getString(REQUEST_ID) ?: return rejected()
            val request = PassiveListeningRuntime.claimForService(token, SystemClock.elapsedRealtime(), instanceId)
                ?: return rejected()
            ownedRequestId = request.requestId
            val result = SettableFuture.create<SessionResult>()
            preparation?.cancel()
            preparation = scope.launch {
                try {
                    prepareRequest(request)
                    result.set(SessionResult(SessionResult.RESULT_SUCCESS))
                } catch (cancelled: CancellationException) {
                    result.set(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                    throw cancelled
                } catch (unavailable: PassiveSourceUnavailable) {
                    finish(PassiveListeningPhase.ERROR, unavailable.reason)
                    result.set(SessionResult(SessionError.ERROR_IO))
                } catch (_: Exception) {
                    finish(PassiveListeningPhase.ERROR, PassiveListeningError.START_REJECTED)
                    result.set(SessionResult(SessionError.ERROR_UNKNOWN))
                }
            }
            return result
        }

        // Controllers can never submit arbitrary URI/media items into this service.
        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> =
            Futures.immediateFailedFuture(SecurityException("Passive source selection is app-only."))

        override fun onPlaybackResumption(mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            Futures.immediateFailedFuture(UnsupportedOperationException("Explicit foreground consent is required."))
    }

    private suspend fun prepareRequest(request: PendingPassiveListening) {
        val quran = withContext(Dispatchers.IO) {
            (AndroidQuranProvider(assets).load() as? QuranLoadResult.Available)?.catalog
        }
            ?: throw PassiveSourceUnavailable(PassiveListeningError.SOURCE_UNAVAILABLE)
        val catalog = withContext(Dispatchers.IO) { AndroidAudioCatalogLoader(assets).load(quran, request.plan.reader) }
        if (!ownerMatches(request.plan.childId.toString(), request.plan.reader)) {
            throw PassiveSourceUnavailable(PassiveListeningError.START_REJECTED)
        }
        val verifiedChapters = mutableMapOf<Int, File?>()
        val sourceKinds = mutableListOf<Boolean>()
        val items = request.plan.sequence.mapIndexed { index, key ->
            val clip = catalog.clip(key) ?: throw PassiveSourceUnavailable(PassiveListeningError.SOURCE_UNAVAILABLE)
            if (!verifiedChapters.containsKey(key.surah)) verifiedChapters[key.surah] = localFiles.resolve(catalog, key.surah)
            val local = verifiedChapters[key.surah]
            if (local == null && !isOnline()) throw PassiveSourceUnavailable(PassiveListeningError.NETWORK_REQUIRED)
            sourceKinds += local != null
            MediaItem.Builder().setUri(local?.let(Uri::fromFile) ?: clip.url.toUri())
                .setMediaId("${request.requestId}:$index:${key.surah}:${key.ayah}")
                .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.startMs).setEndPositionMs(clip.endMs).build())
                .setMediaMetadata(MediaMetadata.Builder()
                    .setTitle(getString(if (request.plan.mode == CompanionMode.BEDTIME)
                        R.string.passive_listening_bedtime_title else R.string.passive_listening_day_title))
                    .setArtist(catalog.reciterName)
                    .setSubtitle(getString(R.string.passive_listening_ayah_reference, key.surah, key.ayah)).build())
                .build()
        }
        // Recheck the actual live UI/owner/foreground after every potentially slow source lookup.
        if (!ownerMatches(request.plan.childId.toString(), request.plan.reader)) {
            throw PassiveSourceUnavailable(PassiveListeningError.START_REJECTED)
        }
        val lease = PassiveListeningRuntime.start(request, SystemClock.elapsedRealtime())
            ?: throw PassiveSourceUnavailable(PassiveListeningError.START_REJECTED)
        activeLease = lease
        keys = request.plan.sequence
        sources = sourceKinds
        audioCatalog = catalog
        val active = player ?: throw PassiveSourceUnavailable(PassiveListeningError.START_REJECTED)
        active.setMediaItems(items)
        active.prepare()
        monitorLease(lease)
        active.play()
    }

    private fun monitorLease(lease: PassiveListeningLease) {
        monitor?.cancel()
        monitor = scope.launch {
            while (activeLease === lease && PassiveListeningRuntime.lease === lease) {
                val now = SystemClock.elapsedRealtime()
                if (!lease.mayContinue(now, true)) { finish(PassiveListeningPhase.TIMER_FINISHED); return@launch }
                val exists = try { ownerMatches(lease.childId.toString(), lease.reader) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { false }
                if (!exists) { finish(); return@launch }
                // Elapsed time keeps running while paused and across device wall-clock changes.
                delay(minOf(5_000L, lease.expiresAtElapsedMillis - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
            }
        }
    }

    private fun transportMayPlay(): Boolean {
        val lease = activeLease ?: return false
        if (PassiveListeningRuntime.lease !== lease) return false
        if (!lease.mayContinue(SystemClock.elapsedRealtime(), true)) {
            finish(PassiveListeningPhase.TIMER_FINISHED)
            return false
        }
        return true
    }

    private fun currentAyah(): AyahKey? = keys.getOrNull(player?.currentMediaItemIndex ?: -1)

    private fun finish(phase: PassiveListeningPhase = PassiveListeningPhase.STOPPED,
        error: PassiveListeningError? = null) {
        terminating = true
        PassiveListeningRuntime.serviceTerminating(instanceId)
        clearPlayback(phase, error)
        // Disconnect bound controllers before stopSelf, so a fresh foreground retry can bind a
        // new instance rather than waiting on a retired session held by an old controller.
        session?.release()
        session = null
        pauseAllPlayersAndStopSelf()
    }

    private fun clearPlayback(phase: PassiveListeningPhase = PassiveListeningPhase.STOPPED,
        error: PassiveListeningError? = null) {
        preparation?.cancel(); preparation = null
        monitor?.cancel(); monitor = null
        activeLease = null
        keys = emptyList()
        sources = emptyList()
        audioCatalog = null
        player?.stop()
        player?.clearMediaItems()
        PassiveListeningRuntime.finishOwned(ownedRequestId, phase, error)
        ownedRequestId = null
    }

    private suspend fun ownerMatches(childId: String, reader: AudioReader): Boolean = withContext(Dispatchers.IO) {
        databaseMutex.withLock {
            if (databaseClosed) return@withLock false
            val active = database ?: QuranGardenDatabase.open(this@PassiveListeningService).also { database = it }
            active.dao().getChild(childId) != null &&
                storedPassiveReaderMatches(active.childAudioReaderDao().selection(childId)?.readerRef, reader)
        }
    }

    private fun isOnline(): Boolean = try {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } catch (_: SecurityException) { false }

    private fun rejected(): ListenableFuture<SessionResult> =
        Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))

    private class PassiveSourceUnavailable(val reason: PassiveListeningError) : Exception()

    companion object {
        internal const val START_COMMAND = "com.ajilika.qurangarden.PASSIVE_LISTENING_START"
        internal const val REQUEST_ID = "foreground-request-id"
    }
}

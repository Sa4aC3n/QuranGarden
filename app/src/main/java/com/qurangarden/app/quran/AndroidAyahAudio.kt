package com.qurangarden.app.quran

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Looper
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.app.downloads.VerifiedAudioFiles
import com.qurangarden.core.quran.QuranCatalog
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Foreground-only player. Owners must stop it on background, profile changes and hidden session steps. */
@androidx.annotation.OptIn(UnstableApi::class)
class AndroidAyahAudio internal constructor(context: Context,
    private val loadCatalog: suspend (QuranCatalog, AudioReader) -> MappedAudioCatalog,
) {
    constructor(context: Context) : this(context, { quran, reader ->
        AndroidAudioCatalogLoader(context.applicationContext.assets).load(quran, reader)
    })
    private val appContext = context.applicationContext
    private val initializeMutex = Mutex()
    private val localFiles = VerifiedAudioFiles(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var playbackRequest: Job? = null
    private var generation = 0L
    private var catalogGeneration = 0L
    private val mutableState = MutableStateFlow(AyahAudioState())
    val state: StateFlow<AyahAudioState> = mutableState.asStateFlow()
    private var catalog: MappedAudioCatalog? = null
    private var player: ExoPlayer? = null
    private var released = false

    suspend fun initialize(quran: QuranCatalog, reader: AudioReader = AudioReader.DEFAULT) {
        val expectedGeneration = withContext(Dispatchers.Main.immediate) {
            if (released) return@withContext null
            // Revoke both current playback and old catalog before source IO. A previous reader
            // cannot play while a different, explicitly selected reader is being checked.
            stop()
            catalog = null
            mutableState.value = AyahAudioState(reader = reader, connection = connection(), requestId = generation)
            ++catalogGeneration
        } ?: return
        val result: Result<MappedAudioCatalog> = initializeMutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val loaded = loadCatalog(quran, reader)
                    if (loaded.reader != reader || loaded.readId != reader.readId || loaded.reciterId != reader.reciterId) {
                        throw AudioSourceException(AudioPlaybackError.INVALID_MANIFEST)
                    }
                    Result.success(loaded)
                }
                catch (exception: AudioSourceException) { Result.failure(exception) }
            }
        }
        withContext(Dispatchers.Main.immediate) {
            if (released || expectedGeneration != catalogGeneration) return@withContext
            result.fold(
                onSuccess = { loaded ->
                    catalog = loaded
                    mutableState.value = AyahAudioState(
                        availability = AudioAvailability.AVAILABLE,
                        reciterName = loaded.reciterName,
                        rewaya = loaded.rewaya,
                        sourceUrl = loaded.sourceUrl,
                        connection = connection(),
                        requestId = generation,
                        reader = reader,
                    )
                },
                onFailure = { exception ->
                    catalog = null
                    mutableState.value = AyahAudioState(
                        availability = AudioAvailability.UNAVAILABLE,
                        connection = connection(),
                        error = (exception as AudioSourceException).reason,
                        requestId = generation,
                        reader = reader,
                    )
                },
            )
        }
    }

    fun isAvailable(key: AyahKey): Boolean = !released && catalog?.clip(key) != null

    /** Reuse checked immutable metadata without reparsing a second full timing library. */
    internal fun preparedCatalog(reader: AudioReader): MappedAudioCatalog? {
        requireMainThread()
        return catalog?.takeIf { !released && it.reader == reader }
    }

    fun play(key: AyahKey, playbackRate: Float = 1f) {
        requireMainThread()
        require(playbackRate.isFinite() && playbackRate in 0.75f..1f)
        if (released) return
        playbackRequest?.cancel()
        val requestGeneration = ++generation
        player?.stop()
        player?.clearMediaItems()
        val clip = catalog?.clip(key)
        if (clip == null) {
            mutableState.value = mutableState.value.copy(requestId = requestGeneration)
            playbackFailure(AudioPlaybackError.UNMAPPED_AYAH, key)
            return
        }
        val loaded = catalog ?: return
        mutableState.value = mutableState.value.copy(
            phase = AudioPlaybackPhase.BUFFERING, key = key, connection = connection(), error = null,
            requestId = requestGeneration, playbackRate = playbackRate,
        )
        playbackRequest = scope.launch {
            val local = try { localFiles.resolve(loaded, key.surah) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: IOException) { null }
            if (released || generation != requestGeneration) return@launch
            val connectivity = connection()
            if (local == null && connectivity != AudioConnection.ONLINE) {
                playbackFailure(AudioPlaybackError.NETWORK_REQUIRED, key, connectivity)
                return@launch
            }
            val downloaded = try { localFiles.availableSurahs(loaded) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: IOException) { emptySet() }
            if (released || generation != requestGeneration) return@launch
            mutableState.value = mutableState.value.copy(
                connection = connectivity, requiresNetwork = local == null,
                playbackSource = if (local == null) AudioPlaybackSource.STREAM else AudioPlaybackSource.DOWNLOADED,
                downloadedSurahs = downloaded,
            )
            if (released || generation != requestGeneration) return@launch
            beginPlayback(clip, local?.let(Uri::fromFile) ?: clip.url.toUri(), requestGeneration)
        }
    }

    private fun beginPlayback(clip: AyahAudioClip, uri: Uri, requestGeneration: Long) {
        if (released || generation != requestGeneration) return
        val active = player ?: createPlayer().also { player = it }
        val item = MediaItem.Builder()
            .setUri(uri)
            .setMediaId("$requestGeneration:${clip.key.surah}:${clip.key.ayah}")
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(clip.startMs).setEndPositionMs(clip.endMs).build())
            .build()
        active.setMediaItem(item)
        active.playbackParameters = PlaybackParameters(mutableState.value.playbackRate, 1f)
        active.prepare()
        active.play()
    }

    fun pause() {
        requireMainThread()
        if (released) return
        generation++
        playbackRequest?.cancel()
        player?.pause()
        if (mutableState.value.key != null && mutableState.value.phase != AudioPlaybackPhase.ERROR) {
            mutableState.value = mutableState.value.copy(phase = AudioPlaybackPhase.PAUSED)
        }
    }

    fun stop() {
        requireMainThread()
        if (released) return
        generation++
        playbackRequest?.cancel()
        player?.stop()
        player?.clearMediaItems()
        mutableState.value = mutableState.value.copy(phase = AudioPlaybackPhase.STOPPED, key = null, error = null,
            requestId = generation)
    }

    fun release() {
        requireMainThread()
        if (released) return
        released = true
        catalogGeneration++
        generation++
        scope.cancel()
        player?.release()
        player = null
        catalog = null
        mutableState.value = mutableState.value.copy(
            availability = AudioAvailability.UNAVAILABLE, phase = AudioPlaybackPhase.STOPPED,
            key = null, error = AudioPlaybackError.RELEASED,
        )
    }

    private fun createPlayer(): ExoPlayer = ExoPlayer.Builder(appContext).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        setHandleAudioBecomingNoisy(true)
        addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!isCurrentPlayback() || playbackState != this@apply.playbackState) return
                val phase = when (playbackState) {
                    Player.STATE_BUFFERING -> AudioPlaybackPhase.BUFFERING
                    Player.STATE_ENDED -> AudioPlaybackPhase.ENDED
                    Player.STATE_READY -> if (this@apply.isPlaying) AudioPlaybackPhase.PLAYING else AudioPlaybackPhase.PAUSED
                    else -> AudioPlaybackPhase.STOPPED
                }
                mutableState.value = mutableState.value.copy(phase = phase)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isCurrentPlayback() || isPlaying != this@apply.isPlaying) return
                if (isPlaying) mutableState.value = mutableState.value.copy(phase = AudioPlaybackPhase.PLAYING)
                else if (this@apply.playbackState == Player.STATE_READY) {
                    mutableState.value = mutableState.value.copy(phase = AudioPlaybackPhase.PAUSED)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (released || !isCurrentPlayback() || this@apply.playerError != error) return
                val key = mutableState.value.key
                val loaded = catalog
                val localFailed = mutableState.value.playbackSource == AudioPlaybackSource.DOWNLOADED
                val failedGeneration = generation
                if (localFailed && key != null && loaded != null) {
                    mutableState.value = mutableState.value.copy(phase = AudioPlaybackPhase.BUFFERING)
                    playbackRequest = scope.launch {
                        try { localFiles.invalidate(loaded, key.surah) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: IOException) { /* A metadata failure does not grant a new download. */ }
                        if (released || generation != failedGeneration) return@launch
                        if (connection() != AudioConnection.ONLINE) {
                            playbackFailure(AudioPlaybackError.NETWORK_REQUIRED, key, connection()); return@launch
                        }
                        val clip = loaded.clip(key) ?: run {
                            playbackFailure(AudioPlaybackError.UNMAPPED_AYAH, key); return@launch
                        }
                        mutableState.value = mutableState.value.copy(phase = AudioPlaybackPhase.BUFFERING,
                            error = null, requiresNetwork = true, playbackSource = AudioPlaybackSource.STREAM,
                            connection = AudioConnection.ONLINE, downloadedSurahs = mutableState.value.downloadedSurahs - key.surah)
                        beginPlayback(clip, clip.url.toUri(), failedGeneration)
                    }
                } else playbackFailure(AudioPlaybackError.PLAYBACK_ERROR, key, connection())
            }

            private fun isCurrentPlayback(): Boolean {
                val state = mutableState.value
                val key = state.key ?: return false
                return !released && state.error == null && state.requestId == generation &&
                    this@apply.currentMediaItem?.mediaId == "$generation:${key.surah}:${key.ayah}"
            }
        })
    }

    private fun playbackFailure(
        error: AudioPlaybackError,
        key: AyahKey?,
        connection: AudioConnection = mutableState.value.connection,
    ) {
        player?.stop()
        mutableState.value = mutableState.value.copy(
            phase = AudioPlaybackPhase.ERROR, key = key, connection = connection, error = error,
        )
    }

    private fun connection(): AudioConnection = try {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        if (capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) AudioConnection.ONLINE
        else AudioConnection.OFFLINE
    } catch (_: SecurityException) { AudioConnection.OFFLINE }

    private fun requireMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "Audio controls must run on the main thread." }
    }
}

package com.qurangarden.app.quran

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.quran.QuranCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Foreground-only player. Owners must stop it on background, profile changes and hidden session steps. */
@androidx.annotation.OptIn(UnstableApi::class)
class AndroidAyahAudio(context: Context) {
    private val appContext = context.applicationContext
    private val loader = AndroidAudioCatalogLoader(appContext.assets)
    private val initializeMutex = Mutex()
    private val mutableState = MutableStateFlow(AyahAudioState())
    val state: StateFlow<AyahAudioState> = mutableState.asStateFlow()
    private var catalog: MappedAudioCatalog? = null
    private var player: ExoPlayer? = null
    private var released = false

    suspend fun initialize(quran: QuranCatalog) = initializeMutex.withLock {
        val result: Result<MappedAudioCatalog> = withContext(Dispatchers.IO) {
            try { Result.success(loader.load(quran)) } catch (exception: AudioSourceException) { Result.failure(exception) }
        }
        withContext(Dispatchers.Main.immediate) {
            if (released) return@withContext
            result.fold(
                onSuccess = { loaded ->
                    catalog = loaded
                    mutableState.value = AyahAudioState(
                        availability = AudioAvailability.AVAILABLE,
                        reciterName = loaded.reciterName,
                        rewaya = loaded.rewaya,
                        sourceUrl = loaded.sourceUrl,
                        connection = connection(),
                    )
                },
                onFailure = { exception ->
                    catalog = null
                    mutableState.value = AyahAudioState(
                        availability = AudioAvailability.UNAVAILABLE,
                        connection = connection(),
                        error = (exception as AudioSourceException).reason,
                    )
                },
            )
        }
    }

    fun isAvailable(key: AyahKey): Boolean = !released && catalog?.clip(key) != null

    fun play(key: AyahKey) {
        requireMainThread()
        if (released) return
        val clip = catalog?.clip(key)
        if (clip == null) {
            playbackFailure(AudioPlaybackError.UNMAPPED_AYAH, key)
            return
        }
        val connectivity = connection()
        if (connectivity != AudioConnection.ONLINE) {
            playbackFailure(AudioPlaybackError.NETWORK_REQUIRED, key, connectivity)
            return
        }
        val active = player ?: createPlayer().also { player = it }
        mutableState.value = mutableState.value.copy(
            phase = AudioPlaybackPhase.BUFFERING, key = key, connection = connectivity, error = null,
        )
        val item = MediaItem.Builder()
            .setUri(clip.url)
            .setMediaId("${key.surah}:${key.ayah}")
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(clip.startMs).setEndPositionMs(clip.endMs).build())
            .build()
        active.setMediaItem(item)
        active.prepare()
        active.play()
    }

    fun pause() {
        requireMainThread()
        if (released) return
        player?.pause()
        if (mutableState.value.key != null && mutableState.value.phase != AudioPlaybackPhase.ERROR) {
            mutableState.value = mutableState.value.copy(phase = AudioPlaybackPhase.PAUSED)
        }
    }

    fun stop() {
        requireMainThread()
        if (released) return
        player?.stop()
        player?.clearMediaItems()
        mutableState.value = mutableState.value.copy(phase = AudioPlaybackPhase.STOPPED, key = null, error = null)
    }

    fun release() {
        requireMainThread()
        if (released) return
        released = true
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
                if (released || mutableState.value.key == null || mutableState.value.error != null) return
                val phase = when (playbackState) {
                    Player.STATE_BUFFERING -> AudioPlaybackPhase.BUFFERING
                    Player.STATE_ENDED -> AudioPlaybackPhase.ENDED
                    Player.STATE_READY -> if (this@apply.isPlaying) AudioPlaybackPhase.PLAYING else AudioPlaybackPhase.PAUSED
                    else -> AudioPlaybackPhase.STOPPED
                }
                mutableState.value = mutableState.value.copy(phase = phase)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (released || mutableState.value.key == null || mutableState.value.error != null) return
                if (isPlaying) mutableState.value = mutableState.value.copy(phase = AudioPlaybackPhase.PLAYING)
                else if (this@apply.playbackState == Player.STATE_READY) {
                    mutableState.value = mutableState.value.copy(phase = AudioPlaybackPhase.PAUSED)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!released) playbackFailure(AudioPlaybackError.PLAYBACK_ERROR, mutableState.value.key, connection())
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

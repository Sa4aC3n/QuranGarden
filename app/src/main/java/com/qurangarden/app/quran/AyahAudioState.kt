package com.qurangarden.app.quran

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.audio.AudioReader

enum class AudioAvailability { LOADING, AVAILABLE, UNAVAILABLE }
enum class AudioPlaybackPhase { STOPPED, BUFFERING, PLAYING, PAUSED, ENDED, ERROR }
enum class AudioConnection { UNKNOWN, ONLINE, OFFLINE }
enum class AudioPlaybackSource { STREAM, DOWNLOADED }
enum class AudioPlaybackError {
    MISSING_ASSET,
    INVALID_MANIFEST,
    CHECKSUM_MISMATCH,
    INVALID_TIMINGS,
    IO_ERROR,
    UNMAPPED_AYAH,
    NETWORK_REQUIRED,
    PLAYBACK_ERROR,
    RELEASED,
}

/** Playback never establishes recall, recitation accuracy or mastery. No child identity is stored. */
data class AyahAudioState(
    val availability: AudioAvailability = AudioAvailability.LOADING,
    val phase: AudioPlaybackPhase = AudioPlaybackPhase.STOPPED,
    val key: AyahKey? = null,
    val reciterName: String? = null,
    val rewaya: String? = null,
    val sourceUrl: String = "https://www.mp3quran.net",
    val requiresNetwork: Boolean = true,
    val playbackSource: AudioPlaybackSource = AudioPlaybackSource.STREAM,
    val downloadedSurahs: Set<Int> = emptySet(),
    val connection: AudioConnection = AudioConnection.UNKNOWN,
    val error: AudioPlaybackError? = null,
    /** Each explicit play receives a fresh ID; owners reject completion from older requests. */
    val requestId: Long = 0,
    val playbackRate: Float = 1f,
    val reader: AudioReader = AudioReader.DEFAULT,
)

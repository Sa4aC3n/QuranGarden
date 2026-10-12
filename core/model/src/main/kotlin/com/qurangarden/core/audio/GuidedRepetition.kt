package com.qurangarden.core.audio

import com.qurangarden.core.model.AyahKey

enum class RepetitionMode { SINGLE_AYAH, RANGE, CONTINUOUS, VERSE_BY_VERSE, TEACHER, IMMERSION, CONSOLIDATION }
enum class GuidedPlaybackPhase { STOPPED, PLAYING, INTERVAL, WAITING_FOR_CHILD, PAUSED, COMPLETE, ERROR }

/** A finite listening exercise. Listening is never evidence of recall or memorization. */
data class RepetitionSettings(
    val targets: List<AyahKey>,
    val mode: RepetitionMode = RepetitionMode.SINGLE_AYAH,
    val repeatCount: Int = 3,
    val pauseMillis: Long = 2_000,
    val playbackRate: Float = 1f,
) {
    init {
        require(targets.isNotEmpty() && targets.size <= 286)
        require(targets.all { it.surah == targets.first().surah })
        require(targets.zipWithNext().all { (first, next) -> next.ayah == first.ayah + 1 })
        require(mode != RepetitionMode.SINGLE_AYAH || targets.size == 1)
        require(repeatCount in 1..10)
        require(pauseMillis in 0..15_000)
        // Media3 preserves pitch; faster-than-original playback is deliberately excluded.
        require(playbackRate.isFinite() && playbackRate in 0.75f..1f)
    }
    val repeatsEachAyah: Boolean get() = mode in setOf(
        RepetitionMode.SINGLE_AYAH, RepetitionMode.VERSE_BY_VERSE, RepetitionMode.TEACHER,
    )
    val maximumClips: Int get() = targets.size * repeatCount
}

data class GuidedPlaybackState(
    val settings: RepetitionSettings,
    val ayahIndex: Int = 0,
    val repetitionIndex: Int = 0,
    val phase: GuidedPlaybackPhase = GuidedPlaybackPhase.STOPPED,
    val completedClips: Int = 0,
    val pausedPhase: GuidedPlaybackPhase? = null,
) {
    init {
        require(ayahIndex in settings.targets.indices)
        require(repetitionIndex in 0 until settings.repeatCount)
        require(completedClips in 0..settings.maximumClips)
        require((phase == GuidedPlaybackPhase.PAUSED) == (pausedPhase != null))
        require(pausedPhase == null || pausedPhase in setOf(
            GuidedPlaybackPhase.PLAYING, GuidedPlaybackPhase.INTERVAL, GuidedPlaybackPhase.WAITING_FOR_CHILD,
        ))
    }
    val currentAyah: AyahKey get() = settings.targets[ayahIndex]
}

/** Pure transitions; the owner binds audio completion and timer callbacks to a live request epoch. */
object GuidedRepetition {
    fun play(state: GuidedPlaybackState): GuidedPlaybackState = when (state.phase) {
        GuidedPlaybackPhase.PAUSED -> state.copy(phase = checkNotNull(state.pausedPhase), pausedPhase = null)
        GuidedPlaybackPhase.STOPPED, GuidedPlaybackPhase.ERROR -> state.copy(phase = GuidedPlaybackPhase.PLAYING)
        GuidedPlaybackPhase.COMPLETE -> GuidedPlaybackState(state.settings, phase = GuidedPlaybackPhase.PLAYING)
        else -> state
    }

    fun audioEnded(state: GuidedPlaybackState, key: AyahKey): GuidedPlaybackState {
        if (state.phase != GuidedPlaybackPhase.PLAYING || key != state.currentAyah) return state
        if (state.settings.mode == RepetitionMode.TEACHER) {
            return state.copy(phase = if (state.settings.pauseMillis > 0) GuidedPlaybackPhase.INTERVAL
                else GuidedPlaybackPhase.WAITING_FOR_CHILD)
        }
        return advance(state)
    }

    fun intervalElapsed(state: GuidedPlaybackState): GuidedPlaybackState {
        if (state.phase != GuidedPlaybackPhase.INTERVAL) return state
        return state.copy(phase = if (state.settings.mode == RepetitionMode.TEACHER)
            GuidedPlaybackPhase.WAITING_FOR_CHILD else GuidedPlaybackPhase.PLAYING)
    }

    /** A child's acknowledgement advances listening only, and never validates their recitation. */
    fun childContinued(state: GuidedPlaybackState): GuidedPlaybackState =
        if (state.phase == GuidedPlaybackPhase.WAITING_FOR_CHILD) advance(state, applyInterval = false) else state

    fun replayForChild(state: GuidedPlaybackState): GuidedPlaybackState =
        if (state.phase == GuidedPlaybackPhase.WAITING_FOR_CHILD) state.copy(phase = GuidedPlaybackPhase.PLAYING) else state

    fun pause(state: GuidedPlaybackState): GuidedPlaybackState = when (state.phase) {
        GuidedPlaybackPhase.PLAYING, GuidedPlaybackPhase.INTERVAL, GuidedPlaybackPhase.WAITING_FOR_CHILD ->
            state.copy(phase = GuidedPlaybackPhase.PAUSED, pausedPhase = state.phase)
        else -> state
    }

    fun stop(state: GuidedPlaybackState): GuidedPlaybackState = state.copy(
        phase = GuidedPlaybackPhase.STOPPED, pausedPhase = null,
    )

    fun fail(state: GuidedPlaybackState): GuidedPlaybackState = state.copy(
        phase = GuidedPlaybackPhase.ERROR, pausedPhase = null,
    )

    /** Manual navigation restarts the exercise counter and requires an explicit Play. */
    fun selectAyah(state: GuidedPlaybackState, index: Int): GuidedPlaybackState {
        require(index in state.settings.targets.indices)
        return GuidedPlaybackState(state.settings, ayahIndex = index)
    }

    private fun advance(state: GuidedPlaybackState, applyInterval: Boolean = true): GuidedPlaybackState {
        val settings = state.settings
        val finished = state.completedClips + 1
        val next = if (settings.repeatsEachAyah) {
            if (state.repetitionIndex + 1 < settings.repeatCount) state.copy(repetitionIndex = state.repetitionIndex + 1)
            else if (state.ayahIndex < settings.targets.lastIndex) state.copy(ayahIndex = state.ayahIndex + 1, repetitionIndex = 0)
            else null
        } else {
            if (state.ayahIndex < settings.targets.lastIndex) state.copy(ayahIndex = state.ayahIndex + 1)
            else if (state.repetitionIndex + 1 < settings.repeatCount) state.copy(ayahIndex = 0, repetitionIndex = state.repetitionIndex + 1)
            else null
        }
        if (next == null) return state.copy(phase = GuidedPlaybackPhase.COMPLETE, completedClips = finished)
        val betweenRepeats = settings.repeatsEachAyah || next.ayahIndex == 0
        return next.copy(completedClips = finished,
            phase = if (applyInterval && betweenRepeats && settings.pauseMillis > 0) GuidedPlaybackPhase.INTERVAL
                else GuidedPlaybackPhase.PLAYING)
    }
}

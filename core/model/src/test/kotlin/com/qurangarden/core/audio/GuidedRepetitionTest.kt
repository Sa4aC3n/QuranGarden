package com.qurangarden.core.audio

import com.qurangarden.core.model.AyahKey
import org.junit.Assert.*
import org.junit.Test

class GuidedRepetitionTest {
    private fun settings(mode: RepetitionMode, repeats: Int = 2, pause: Long = 0) = RepetitionSettings(
        (1..3).map { AyahKey(114, it) }.take(if (mode == RepetitionMode.SINGLE_AYAH) 1 else 3),
        mode, repeats, pause,
    )
    private fun playSequence(mode: RepetitionMode): List<Int> {
        var state = GuidedRepetition.play(GuidedPlaybackState(settings(mode)))
        val heard = mutableListOf<Int>()
        repeat(10) {
            if (state.phase == GuidedPlaybackPhase.COMPLETE) return heard
            heard += state.currentAyah.ayah
            state = GuidedRepetition.audioEnded(state, state.currentAyah)
            if (state.phase == GuidedPlaybackPhase.WAITING_FOR_CHILD) state = GuidedRepetition.childContinued(state)
        }
        fail("Listening exercise did not finish.")
        return heard
    }

    @Test fun verseByVerseRepeatsEachAyahBeforeAdvancing() {
        assertEquals(listOf(1, 1, 2, 2, 3, 3), playSequence(RepetitionMode.VERSE_BY_VERSE))
    }
    @Test fun finiteRangeModesRepeatTheWholePassageInCanonicalOrder() {
        listOf(RepetitionMode.RANGE, RepetitionMode.CONTINUOUS, RepetitionMode.IMMERSION,
            RepetitionMode.CONSOLIDATION).forEach {
            assertEquals(listOf(1, 2, 3, 1, 2, 3), playSequence(it))
        }
    }
    @Test fun singleAyahFinishesAtTheRequestedCount() {
        assertEquals(listOf(1, 1), playSequence(RepetitionMode.SINGLE_AYAH))
    }
    @Test fun teacherNeedsRealAudioEndThenIntervalThenAnExplicitChildAcknowledgement() {
        var state = GuidedRepetition.play(GuidedPlaybackState(settings(RepetitionMode.TEACHER, pause = 3_000)))
        assertEquals(state, GuidedRepetition.childContinued(state))
        assertEquals(state, GuidedRepetition.audioEnded(state, AyahKey(114, 2)))
        state = GuidedRepetition.audioEnded(state, state.currentAyah)
        assertEquals(GuidedPlaybackPhase.INTERVAL, state.phase)
        assertEquals(state, GuidedRepetition.childContinued(state))
        state = GuidedRepetition.intervalElapsed(state)
        assertEquals(GuidedPlaybackPhase.WAITING_FOR_CHILD, state.phase)
        repeat(20) { state = GuidedRepetition.intervalElapsed(state) }
        assertEquals(GuidedPlaybackPhase.WAITING_FOR_CHILD, state.phase)
        assertEquals(0, state.completedClips)
        state = GuidedRepetition.childContinued(state)
        assertEquals(1, state.completedClips)
        assertEquals(1, state.repetitionIndex)
        assertEquals(GuidedPlaybackPhase.PLAYING, state.phase)
    }
    @Test fun teacherReplayDoesNotAdvanceCountsOrAwardLearningCredit() {
        var state = GuidedRepetition.play(GuidedPlaybackState(settings(RepetitionMode.TEACHER)))
        state = GuidedRepetition.audioEnded(state, state.currentAyah)
        val replay = GuidedRepetition.replayForChild(state)
        assertEquals(0, replay.completedClips)
        assertEquals(0, replay.repetitionIndex)
        assertEquals(GuidedPlaybackPhase.PLAYING, replay.phase)
        assertEquals(state, GuidedRepetition.audioEnded(replay, replay.currentAyah))
    }
    @Test fun rangePauseOccursBetweenPassageRoundsAndNotInsideThePassage() {
        var state = GuidedRepetition.play(GuidedPlaybackState(settings(RepetitionMode.RANGE, pause = 2_000)))
        state = GuidedRepetition.audioEnded(state, state.currentAyah)
        assertEquals(GuidedPlaybackPhase.PLAYING, state.phase)
        assertEquals(2, state.currentAyah.ayah)
        state = GuidedRepetition.audioEnded(state, state.currentAyah)
        state = GuidedRepetition.audioEnded(state, state.currentAyah)
        assertEquals(GuidedPlaybackPhase.INTERVAL, state.phase)
        assertEquals(1, state.currentAyah.ayah)
        state = GuidedRepetition.intervalElapsed(state)
        assertEquals(GuidedPlaybackPhase.PLAYING, state.phase)
    }
    @Test fun completionAndLateEndCallbacksAreIdempotent() {
        var state = GuidedRepetition.play(GuidedPlaybackState(settings(RepetitionMode.SINGLE_AYAH, repeats = 1)))
        state = GuidedRepetition.audioEnded(state, state.currentAyah)
        assertEquals(GuidedPlaybackPhase.COMPLETE, state.phase)
        assertEquals(state, GuidedRepetition.audioEnded(state, state.currentAyah))
        assertEquals(state, GuidedRepetition.childContinued(state))
    }
    @Test fun pausingTheChildPromptResumesThePromptWithoutReplayingOrAdvancing() {
        var state = GuidedRepetition.play(GuidedPlaybackState(settings(RepetitionMode.TEACHER)))
        state = GuidedRepetition.audioEnded(state, state.currentAyah)
        val paused = GuidedRepetition.pause(state)
        assertEquals(paused, GuidedRepetition.audioEnded(paused, paused.currentAyah))
        assertEquals(state, GuidedRepetition.play(paused))
    }
    @Test fun pausingAnIntervalPreventsLateTimerAndRequiresExplicitResume() {
        var state = GuidedRepetition.play(GuidedPlaybackState(settings(RepetitionMode.VERSE_BY_VERSE, pause = 2_000)))
        state = GuidedRepetition.audioEnded(state, state.currentAyah)
        val paused = GuidedRepetition.pause(state)
        assertEquals(paused, GuidedRepetition.intervalElapsed(paused))
        assertEquals(state, GuidedRepetition.play(paused))
        val stopped = GuidedRepetition.stop(state)
        assertEquals(stopped, GuidedRepetition.intervalElapsed(stopped))
    }
    @Test fun selectionAndNewExerciseRequireExplicitPlay() {
        val state = GuidedRepetition.play(GuidedPlaybackState(settings(RepetitionMode.RANGE)))
        val selected = GuidedRepetition.selectAyah(state, 2)
        assertEquals(GuidedPlaybackPhase.STOPPED, selected.phase)
        assertEquals(AyahKey(114, 3), selected.currentAyah)
        assertEquals(0, selected.completedClips)
    }
    @Test fun invalidRangesAndUnsafePlaybackSettingsAreRejected() {
        val targets = listOf(AyahKey(114, 1), AyahKey(114, 2))
        val invalid = listOf<() -> Unit>(
            { RepetitionSettings(emptyList()) },
            { RepetitionSettings(targets) },
            { RepetitionSettings(listOf(AyahKey(114, 2), AyahKey(114, 1)), RepetitionMode.RANGE) },
            { RepetitionSettings(listOf(AyahKey(113, 1), AyahKey(114, 2)), RepetitionMode.RANGE) },
            { RepetitionSettings(targets, RepetitionMode.RANGE, repeatCount = 0) },
            { RepetitionSettings(targets, RepetitionMode.RANGE, repeatCount = 11) },
            { RepetitionSettings(targets, RepetitionMode.RANGE, pauseMillis = -1) },
            { RepetitionSettings(targets, RepetitionMode.RANGE, pauseMillis = 15_001) },
            { RepetitionSettings(targets, RepetitionMode.RANGE, playbackRate = Float.NaN) },
            { RepetitionSettings(targets, RepetitionMode.RANGE, playbackRate = 1.25f) },
        )
        invalid.forEach { action ->
            try { action(); fail("Unsafe listening configuration was accepted.") }
            catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun largestPermittedChapterExerciseFinishesAtTheExactBound() {
        val settings = RepetitionSettings((1..286).map { AyahKey(2, it) }, RepetitionMode.RANGE,
            repeatCount = 10, pauseMillis = 0)
        var state = GuidedRepetition.play(GuidedPlaybackState(settings))
        repeat(2_860) { count ->
            assertEquals(GuidedPlaybackPhase.PLAYING, state.phase)
            assertEquals(count % 286 + 1, state.currentAyah.ayah)
            state = GuidedRepetition.audioEnded(state, state.currentAyah)
        }
        assertEquals(GuidedPlaybackPhase.COMPLETE, state.phase)
        assertEquals(2_860, state.completedClips)
        assertEquals(state, GuidedRepetition.audioEnded(state, state.currentAyah))
    }
}

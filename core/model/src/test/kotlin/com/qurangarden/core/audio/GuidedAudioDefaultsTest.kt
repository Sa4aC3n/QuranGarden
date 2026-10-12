package com.qurangarden.core.audio

import com.qurangarden.core.model.AyahKey
import org.junit.Assert.*
import org.junit.Test

class GuidedAudioDefaultsTest {
    @Test fun allSupportedModesSurviveASettingsOnlyRoundTrip() {
        RepetitionMode.entries.forEach { mode ->
            val defaults = GuidedAudioDefaults(mode, 10, 15_000, 0.75f)
            assertEquals(defaults, GuidedAudioDefaultsCodec.decode(GuidedAudioDefaultsCodec.encode(defaults)))
        }
    }
    @Test fun missingOldVersionAndUnknownModeUseSafeDefaults() {
        listOf(null, "", "2|TEACHER|3|2000|1.0", "1|FUTURE_MODE|3|2000|1.0",
            "1|TEACHER|3|2000", "1|TEACHER|3|2000|1.0|extra").forEach {
            assertEquals(GuidedAudioDefaults(), GuidedAudioDefaultsCodec.decode(it))
        }
    }
    @Test fun malformedAndExcessiveValuesCannotCreateInfiniteOrUnsafePlayback() {
        listOf("1|TEACHER|0|2000|1.0", "1|TEACHER|11|2000|1.0",
            "1|RANGE|3|-1|1.0", "1|RANGE|3|15001|1.0", "1|RANGE|3|2000|NaN",
            "1|RANGE|3|2000|Infinity", "1|RANGE|3|2000|1.25", "1|RANGE|3|2000|0.5",
            "1|RANGE|9999999999999999999999|2000|1.0", "x".repeat(97)).forEach {
            assertEquals(GuidedAudioDefaults(), GuidedAudioDefaultsCodec.decode(it))
        }
    }
    @Test fun restoringDefaultsCreatesANewStoppedExerciseForTheExplicitAyah() {
        val previous = RepetitionSettings((1..6).map { AyahKey(114, it) }, RepetitionMode.TEACHER,
            repeatCount = 4, pauseMillis = 3_000, playbackRate = 0.75f)
        val defaults = GuidedAudioDefaultsCodec.decode(GuidedAudioDefaultsCodec.encode(GuidedAudioDefaults.from(previous)))
        val restored = GuidedPlaybackState(defaults.forAyah(AyahKey(113, 2)))
        assertEquals(listOf(AyahKey(113, 2)), restored.settings.targets)
        assertEquals(GuidedPlaybackPhase.STOPPED, restored.phase)
        assertEquals(0, restored.ayahIndex)
        assertEquals(0, restored.repetitionIndex)
        assertEquals(0, restored.completedClips)
        assertEquals(4, restored.settings.repeatCount)
    }
    @Test fun persistedEncodingContainsOnlyTheFourSettingsAndVersion() {
        assertEquals("1|TEACHER|3|2000|0.75", GuidedAudioDefaultsCodec.encode(
            GuidedAudioDefaults(RepetitionMode.TEACHER, 3, 2_000, 0.75f)))
    }
}

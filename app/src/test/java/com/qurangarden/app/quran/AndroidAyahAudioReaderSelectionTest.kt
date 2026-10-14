package com.qurangarden.app.quran

import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.quran.TanzilQuranParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class AndroidAyahAudioReaderSelectionTest {
    private val key = AyahKey(1, 1)
    private val quran = TanzilQuranParser.parse(
        (1..114).joinToString("\n") { "$it|1|Synthetic river station $it" }.toByteArray(),
        ("<quran><suras>" + (1..114).joinToString("") {
            "<sura index=\"$it\" ayas=\"1\" start=\"${it - 1}\" name=\"Test $it\" tname=\"Secular $it\"/>"
        } + "</suras></quran>").toByteArray())

    @Before fun mainDispatcher() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun resetDispatcher() { Dispatchers.resetMain() }

    private fun catalog(reader: AudioReader) = MappedAudioCatalog("Synthetic ${reader.name} speaker",
        "Synthetic edition", "https://www.mp3quran.net",
        mapOf(key to AyahAudioClip(key, "https://cdn.mp3quran.net/synthetic/001.mp3", 1_000, 2_000)),
        if (reader == AudioReader.MISHARY) "a".repeat(64) else "c".repeat(64), reader.reciterId, reader.readId,
        mapOf(1 to AudioChapterSource(1, "https://cdn.mp3quran.net/synthetic/001.mp3", "b".repeat(64), 2_000)), reader)

    @Test fun explicitReaderLoadsAsStoppedWithoutStartingOrRestoringPlayback() = runBlocking {
        val audio = AndroidAyahAudio(RuntimeEnvironment.getApplication()) { _, reader -> catalog(reader) }
        try {
            audio.initialize(quran, AudioReader.SUDAIS)
            assertEquals(AudioReader.SUDAIS, audio.state.value.reader)
            assertEquals(AudioAvailability.AVAILABLE, audio.state.value.availability)
            assertEquals(AudioPlaybackPhase.STOPPED, audio.state.value.phase)
            assertNull(audio.state.value.key)
            assertTrue(audio.isAvailable(key))
            assertEquals(AudioReader.SUDAIS, audio.preparedCatalog(AudioReader.SUDAIS)?.reader)
            assertNull(audio.preparedCatalog(AudioReader.MISHARY))
        } finally { audio.release() }
    }

    @Test fun unavailableSelectedReaderCannotPlayThePreviouslyLoadedReader() = runBlocking {
        val audio = AndroidAyahAudio(RuntimeEnvironment.getApplication()) { _, reader ->
            if (reader == AudioReader.SUDAIS) throw AudioSourceException(AudioPlaybackError.MISSING_ASSET)
            catalog(reader)
        }
        try {
            audio.initialize(quran)
            assertTrue(audio.isAvailable(key))
            audio.initialize(quran, AudioReader.SUDAIS)
            assertFalse(audio.isAvailable(key))
            assertEquals(AudioReader.SUDAIS, audio.state.value.reader)
            assertEquals(AudioAvailability.UNAVAILABLE, audio.state.value.availability)
            assertEquals(AudioPlaybackError.MISSING_ASSET, audio.state.value.error)
            assertNull(audio.state.value.reciterName)
            assertNull(audio.state.value.key)
            assertNull(audio.preparedCatalog(AudioReader.SUDAIS))
            assertNull(audio.preparedCatalog(AudioReader.MISHARY))
        } finally { audio.release() }
    }

    @Test fun pendingOldReaderLoadCannotOverwriteANewerExplicitSelection() = runBlocking {
        val oldStarted = CompletableDeferred<Unit>()
        val releaseOld = CompletableDeferred<Unit>()
        val audio = AndroidAyahAudio(RuntimeEnvironment.getApplication()) { _, reader ->
            if (reader == AudioReader.MISHARY) { oldStarted.complete(Unit); releaseOld.await() }
            catalog(reader)
        }
        try {
            val old = launch(start = CoroutineStart.UNDISPATCHED) { audio.initialize(quran, AudioReader.MISHARY) }
            withTimeout(5_000) { oldStarted.await() }
            val selected = launch(start = CoroutineStart.UNDISPATCHED) { audio.initialize(quran, AudioReader.SUDAIS) }
            assertEquals(AudioReader.SUDAIS, audio.state.value.reader)
            assertEquals(AudioAvailability.LOADING, audio.state.value.availability)
            assertFalse(audio.isAvailable(key))
            releaseOld.complete(Unit)
            withTimeout(5_000) { old.join(); selected.join() }
            assertEquals(AudioReader.SUDAIS, audio.state.value.reader)
            assertEquals("Synthetic SUDAIS speaker", audio.state.value.reciterName)
            assertEquals(AudioPlaybackPhase.STOPPED, audio.state.value.phase)
        } finally { releaseOld.complete(Unit); audio.release() }
    }

    @Test fun releaseWhileReaderLoadsPreventsLateCatalogPublication() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val audio = AndroidAyahAudio(RuntimeEnvironment.getApplication()) { _, reader ->
            started.complete(Unit); release.await(); catalog(reader)
        }
        val job = launch(start = CoroutineStart.UNDISPATCHED) { audio.initialize(quran, AudioReader.SUDAIS) }
        try {
            withTimeout(5_000) { started.await() }
            audio.release()
            release.complete(Unit)
            withTimeout(5_000) { job.join() }
            assertEquals(AudioPlaybackError.RELEASED, audio.state.value.error)
            assertEquals(AudioAvailability.UNAVAILABLE, audio.state.value.availability)
            assertFalse(audio.isAvailable(key))
        } finally { release.complete(Unit); job.cancel(); audio.release() }
    }

    @Test fun anIncorrectCatalogResultCannotBeAdvertisedAsTheSelectedReader() = runBlocking {
        val audio = AndroidAyahAudio(RuntimeEnvironment.getApplication()) { _, _ -> catalog(AudioReader.MISHARY) }
        try {
            audio.initialize(quran, AudioReader.SUDAIS)
            assertFalse(audio.isAvailable(key))
            assertEquals(AudioAvailability.UNAVAILABLE, audio.state.value.availability)
            assertEquals(AudioPlaybackError.INVALID_MANIFEST, audio.state.value.error)
            assertEquals(AudioReader.SUDAIS, audio.state.value.reader)
        } finally { audio.release() }
    }
}

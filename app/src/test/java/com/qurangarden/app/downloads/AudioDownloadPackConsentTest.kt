package com.qurangarden.app.downloads

import android.content.Context
import android.content.ContextWrapper
import com.qurangarden.app.quran.AudioChapterSource
import com.qurangarden.app.quran.MappedAudioCatalog
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.downloads.AudioDownloadError
import com.qurangarden.core.downloads.AudioDownloadRules
import com.qurangarden.core.downloads.AudioDownloadStatus
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class AudioDownloadPackConsentTest {
    @Test fun insufficientSpaceForWholePackCannotLeavePartialConsentOrQueueWork() = runBlocking {
        val context = isolatedContext()
        var scheduled = 0
        val oneChapterBudget = AudioDownloadRules.STORAGE_MARGIN_BYTES + AudioDownloadRules.estimateBytes(1_000)
        val downloads = AudioDownloads(context, { true }, { catalog() }, { oneChapterBudget }, { scheduled++ })
        val failure = assertThrows(AudioDownloadException::class.java) {
            runBlocking { downloads.request(setOf(1, 2)) }
        }
        assertEquals(AudioDownloadError.INSUFFICIENT_STORAGE, failure.reason)
        assertTrue(AudioDownloadStore.get(context).initialize().isEmpty())
        assertFalse(File(AudioDownloadStore.get(context).directory, "downloads.json").exists())
        assertEquals(0, scheduled)
    }

    @Test fun unavailableChapterCannotPartiallyApproveEarlierPackChapters() = runBlocking {
        val context = isolatedContext()
        var scheduled = 0
        val downloads = AudioDownloads(context, { true }, { catalog() }, { Long.MAX_VALUE }, { scheduled++ })
        val failure = assertThrows(AudioDownloadException::class.java) {
            runBlocking { downloads.request(setOf(1, 114)) }
        }
        assertEquals(AudioDownloadError.SOURCE_UNAVAILABLE, failure.reason)
        assertTrue(downloads.state.value.isEmpty())
        assertEquals(0, scheduled)
    }

    @Test fun parentGrantRevokedDuringStorageCheckCannotCommitOrScheduleApproval() = runBlocking {
        val context = isolatedContext()
        var authorized = true
        var scheduled = 0
        val downloads = AudioDownloads(context, { authorized }, { catalog() }, {
            authorized = false
            Long.MAX_VALUE
        }, { scheduled++ })
        val failure = assertThrows(AudioDownloadException::class.java) {
            runBlocking { downloads.request(setOf(1, 2)) }
        }
        assertEquals(AudioDownloadError.APPROVAL_REQUIRED, failure.reason)
        assertTrue(downloads.state.value.isEmpty())
        assertEquals(0, scheduled)
    }

    @Test fun successfulPackCommitsTogetherAndRepeatedApprovalPreservesRecordingIdentity() = runBlocking {
        val context = isolatedContext()
        var scheduled = 0
        val downloads = AudioDownloads(context, { true }, { catalog() }, { Long.MAX_VALUE }, { scheduled++ })
        val first = downloads.request(setOf(2, 1))
        assertEquals(listOf(1, 2), first.map { it.surah })
        assertTrue(first.all { it.wifiOnly && it.approvedAtMillis > 0 && it.downloadedBytes == 0L })
        assertEquals(first, AudioDownloadStore(AudioDownloadStore.get(context).directory).initialize())
        assertEquals(1, scheduled)
        val repeated = downloads.request(setOf(1, 2), wifiOnly = false)
        assertEquals(first, repeated)
        assertEquals(first, downloads.state.value)
    }

    @Test fun deniedParentCannotEvenLoadPackSource() = runBlocking {
        var sourceLoads = 0
        val downloads = AudioDownloads(isolatedContext(), { false }, { sourceLoads++; catalog() },
            { Long.MAX_VALUE }, { error("Must not enqueue without consent") })
        val failure = assertThrows(AudioDownloadException::class.java) {
            runBlocking { downloads.request(setOf(1, 2)) }
        }
        assertEquals(AudioDownloadError.APPROVAL_REQUIRED, failure.reason)
        assertEquals(0, sourceLoads)
    }

    @Test fun eachReaderNeedsIndependentApprovalForSameOriginalChapter() = runBlocking {
        val context = isolatedContext()
        var scheduled = 0
        val downloads = readerAwareDownloads(context, { true }, { Long.MAX_VALUE }, { scheduled++ })
        val first = downloads.request(setOf(1), reader = AudioReader.MISHARY).single()
        downloads.initialize(AudioReader.SUDAIS)
        assertEquals(listOf(first), downloads.state.value)
        assertEquals(1, scheduled) // Selecting a source cannot approve or enqueue its audio.
        val second = downloads.request(setOf(1), reader = AudioReader.SUDAIS).single()
        assertNotEquals(first.id, second.id)
        assertNotEquals(first.sourceIdentity, second.sourceIdentity)
        assertEquals(AudioReader.SUDAIS.readId, second.readId)
        assertEquals(listOf(first, second), AudioDownloadStore(AudioDownloadStore.get(context).directory).initialize())
        assertEquals(listOf(first), downloads.request(setOf(1), reader = AudioReader.MISHARY))
        assertEquals(listOf(first, second), downloads.state.value)
    }

    @Test fun otherReadersUnfinishedReservationCanPreventNewApproval() = runBlocking {
        val context = isolatedContext()
        var freeBytes = Long.MAX_VALUE
        var scheduled = 0
        val downloads = readerAwareDownloads(context, { true }, { freeBytes }, { scheduled++ })
        val first = downloads.request(setOf(1), reader = AudioReader.MISHARY).single()
        freeBytes = AudioDownloadRules.STORAGE_MARGIN_BYTES + first.estimateBytes
        val committed = File(AudioDownloadStore.get(context).directory, "downloads.json").readBytes()
        val failure = assertThrows(AudioDownloadException::class.java) {
            runBlocking { downloads.request(setOf(1), reader = AudioReader.SUDAIS) }
        }
        assertEquals(AudioDownloadError.INSUFFICIENT_STORAGE, failure.reason)
        assertEquals(listOf(first), downloads.state.value)
        assertTrue(committed.contentEquals(File(AudioDownloadStore.get(context).directory, "downloads.json").readBytes()))
        assertEquals(1, scheduled)
    }

    @Test fun activeReaderSelectionCannotRetargetCommandsForPreviouslyApprovedReader() = runBlocking {
        val cancellations = mutableListOf<String>()
        val downloads = readerAwareDownloads(isolatedContext(), { true }, { Long.MAX_VALUE }, {},
            { id -> cancellations += id })
        val first = downloads.request(setOf(1), reader = AudioReader.MISHARY).single()
        val second = downloads.request(setOf(1), reader = AudioReader.SUDAIS).single()
        downloads.initialize(AudioReader.SUDAIS)
        downloads.pause(first.id)
        assertEquals(AudioDownloadStatus.PAUSED, downloads.state.value.first { it.id == first.id }.status)
        assertEquals(second, downloads.state.value.first { it.id == second.id })
        downloads.resume(first.id)
        val resumed = downloads.state.value.first { it.id == first.id }
        assertEquals(AudioDownloadStatus.QUEUED, resumed.status)
        assertEquals(first.sourceIdentity, resumed.sourceIdentity)
        assertEquals(first.readId, resumed.readId)
        assertEquals(2L, resumed.transferGeneration)
        assertEquals(listOf(first.id, first.id), cancellations)
    }

    @Test fun explicitReaderRequestIgnoresLastSelectedSourceAndRevokedGrantCannotApproveIt() = runBlocking {
        var authorized = true
        var scheduled = 0
        val downloads = readerAwareDownloads(isolatedContext(), { authorized }, {
            authorized = false
            Long.MAX_VALUE
        }, { scheduled++ })
        downloads.initialize(AudioReader.SUDAIS)
        val failure = assertThrows(AudioDownloadException::class.java) {
            runBlocking { downloads.request(setOf(1), reader = AudioReader.MISHARY) }
        }
        assertEquals(AudioDownloadError.APPROVAL_REQUIRED, failure.reason)
        assertTrue(downloads.state.value.isEmpty())
        assertEquals(0, scheduled)
    }

    @Test fun loaderCannotSubstituteFirstReadersCatalogForRequestedSecondReader() = runBlocking {
        var scheduled = 0
        val downloads = AudioDownloads(isolatedContext(), { true }, { catalog() }, { Long.MAX_VALUE },
            { scheduled++ }, { catalog() })
        val failure = assertThrows(AudioDownloadException::class.java) {
            runBlocking { downloads.request(setOf(1), reader = AudioReader.SUDAIS) }
        }
        assertEquals(AudioDownloadError.SOURCE_CHANGED, failure.reason)
        assertTrue(downloads.state.value.isEmpty())
        assertEquals(0, scheduled)
    }

    @Test fun sharingCheckedMetadataDoesNotReparseOrApproveAnotherRecording() = runBlocking {
        val context = isolatedContext()
        var scheduled = 0
        val downloads = AudioDownloads(context, { true }, { error("Do not reparse checked source") },
            { Long.MAX_VALUE }, { scheduled++ }, { error("Do not reparse checked source") })
        downloads.initialize(AudioReader.SUDAIS, catalog(AudioReader.SUDAIS))
        assertTrue(downloads.state.value.isEmpty())
        assertFalse(File(AudioDownloadStore.get(context).directory, "downloads.json").exists())
        assertEquals(0, scheduled)
        val record = downloads.request(setOf(1), reader = AudioReader.SUDAIS).single()
        assertEquals(AudioReader.SUDAIS.readId, record.readId)
        assertEquals(1, scheduled)
        val failure = assertThrows(AudioDownloadException::class.java) {
            runBlocking { downloads.initialize(AudioReader.MISHARY, catalog(AudioReader.SUDAIS)) }
        }
        assertEquals(AudioDownloadError.SOURCE_CHANGED, failure.reason)
        assertEquals(listOf(record), downloads.state.value)
        assertEquals(1, scheduled)
    }

    private fun readerAwareDownloads(context: Context, authorized: () -> Boolean,
        available: (File) -> Long, scheduled: suspend () -> Unit,
        cancelScheduled: suspend (String) -> Unit = {}) =
        AudioDownloads(context, authorized, { catalog() }, available, scheduled,
            { reader -> catalog(reader) }, cancelScheduled)

    private fun catalog(reader: AudioReader) = MappedAudioCatalog("Synthetic ${reader.name}", "Synthetic edition",
        "https://www.mp3quran.net", emptyMap(), (if (reader == AudioReader.MISHARY) "a" else "c").repeat(64),
        reader.reciterId, reader.readId, (1..2).associateWith { surah ->
            AudioChapterSource(surah, "https://cdn.mp3quran.net/synthetic-${reader.readId}/${surah.toString().padStart(3, '0')}.mp3",
                "b".repeat(64), 1_000)
        }, reader)

    private fun catalog() = MappedAudioCatalog("Synthetic speaker", "Synthetic edition", "https://www.mp3quran.net",
        emptyMap(), "a".repeat(64), 123, 123, (1..2).associateWith { surah ->
            AudioChapterSource(surah, "https://cdn.mp3quran.net/synthetic/${surah.toString().padStart(3, '0')}.mp3",
                "b".repeat(64), 1_000)
        })

    private fun isolatedContext(): Context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        private val isolated = File(super.getFilesDir(), "pack-test-${UUID.randomUUID()}").apply { mkdirs() }
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = isolated
    }
}

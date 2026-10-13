package com.qurangarden.app.downloads

import android.content.Context
import android.content.ContextWrapper
import com.qurangarden.app.quran.AudioChapterSource
import com.qurangarden.app.quran.MappedAudioCatalog
import com.qurangarden.core.downloads.AudioDownloadError
import com.qurangarden.core.downloads.AudioDownloadRules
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

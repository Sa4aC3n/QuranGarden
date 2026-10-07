package com.qurangarden.app.downloads

import android.content.Context
import android.content.ContextWrapper
import com.qurangarden.app.quran.AudioChapterSource
import com.qurangarden.app.quran.MappedAudioCatalog
import com.qurangarden.core.downloads.AudioDownloadError
import com.qurangarden.core.downloads.AudioDownloadRecord
import com.qurangarden.core.downloads.AudioDownloadStatus
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class AudioDownloadStoreTest {
    private fun context(): Context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        private val isolated = File(super.getFilesDir(), "download-test-${UUID.randomUUID()}").apply { mkdirs() }
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = isolated
    }

    private fun record() = AudioDownloadRecord(UUID.randomUUID().toString(), 1, "a".repeat(64), 123, 123,
        "b".repeat(64), "https://cdn.mp3quran.net/synthetic/001.mp3", 2_000, 1_000)

    private fun catalog(record: AudioDownloadRecord) = MappedAudioCatalog("Synthetic speaker", "Synthetic edition",
        "https://www.mp3quran.net", emptyMap(), record.sourceIdentity, record.reciterId, record.readId,
        mapOf(1 to AudioChapterSource(1, record.url, record.timingSha256, record.lastCanonicalEndMs)))

    @Test fun emptyInitializationCannotCreateConsentOrStartWork() = runBlocking {
        val context = context()
        val store = AudioDownloadStore.get(context)
        assertTrue(store.initialize().isEmpty())
        assertFalse(File(store.directory, "downloads.json").exists())
        assertTrue(store.state.value.isEmpty())
    }

    @Test fun deniedParentCannotPersistNetworkApproval() = runBlocking {
        val context = context()
        val downloads = AudioDownloads(context) { false }
        val failure = assertThrows(AudioDownloadException::class.java) {
            runBlocking { downloads.request(setOf(1)) }
        }
        assertEquals(AudioDownloadError.APPROVAL_REQUIRED, failure.reason)
        assertTrue(AudioDownloadStore.get(context).initialize().isEmpty())
    }

    @Test fun pausedTransferPersistsGenerationAndHasNoChildIdentity() = runBlocking {
        val store = AudioDownloadStore.get(context())
        val record = record()
        store.edit { listOf(record) }
        store.update(record.id) { it.copy(status = AudioDownloadStatus.PAUSED, transferGeneration = 1) }
        val paused = store.record(record.id)!!
        assertEquals(AudioDownloadStatus.PAUSED, paused.status)
        assertEquals(1L, paused.transferGeneration)
        val serialized = File(store.directory, "downloads.json").readText()
        assertTrue(serialized.contains("\"transferGeneration\":1"))
        assertTrue(serialized.contains(record.id))
        assertFalse(serialized.contains("childId"))
        assertEquals(listOf(paused), AudioDownloadStore(store.directory).initialize())
    }

    @Test fun corruptExistingMetadataNeverResetsConsentSilently() {
        val context = context()
        val store = AudioDownloadStore.get(context)
        store.directory.mkdirs()
        File(store.directory, "downloads.json").writeText("{corrupt consent")
        assertThrows(IOException::class.java) { runBlocking { store.initialize() } }
        assertEquals("{corrupt consent", File(store.directory, "downloads.json").readText())
    }

    @Test fun partialFileCannotBeSelectedEvenIfItsBytesArePlayable() = runBlocking {
        val context = context()
        val store = AudioDownloadStore.get(context)
        val record = record()
        store.edit { listOf(record) }
        store.partialFile(record).writeText("Synthetic nonreligious test data")
        val resolver = VerifiedAudioFiles(context) { _, _ -> true }
        assertNull(resolver.resolve(catalog(record), 1))
        assertTrue(store.partialFile(record).isFile)
    }

    @Test fun exactCompletedEditionPlaysOfflineButWrongEditionCannot() = runBlocking {
        val context = context()
        val store = AudioDownloadStore.get(context)
        val record = record()
        store.edit { listOf(record) }
        val completeFile = store.completeFile(record).apply { writeText("Synthetic nonreligious test data") }
        store.update(record.id) { it.copy(status = AudioDownloadStatus.COMPLETE,
            downloadedBytes = completeFile.length(), totalBytes = completeFile.length(),
            sha256 = audioSha256(completeFile), verifiedFileModifiedMillis = completeFile.lastModified()) }
        val resolver = VerifiedAudioFiles(context) { _, _ -> true }
        assertEquals(completeFile, resolver.resolve(catalog(record), 1))
        assertNull(resolver.resolve(catalog(record.copy(sourceIdentity = "c".repeat(64))), 1))
        assertEquals(AudioDownloadStatus.COMPLETE, store.record(record.id)!!.status)
    }

    @Test fun alteredCompleteFileIsRejectedAndFailureIsPersisted() = runBlocking {
        val context = context()
        val store = AudioDownloadStore.get(context)
        val record = record()
        store.edit { listOf(record) }
        val completeFile = store.completeFile(record).apply { writeText("Original synthetic recording bytes") }
        store.update(record.id) { it.copy(status = AudioDownloadStatus.COMPLETE,
            downloadedBytes = completeFile.length(), totalBytes = completeFile.length(),
            sha256 = audioSha256(completeFile), verifiedFileModifiedMillis = completeFile.lastModified()) }
        completeFile.writeText("Tampered synthetic recording bytes") // Same size; length checks alone are insufficient.
        val resolver = VerifiedAudioFiles(context) { _, _ -> true }
        assertNull(resolver.resolve(catalog(record), 1))
        assertEquals(AudioDownloadStatus.FAILED, store.record(record.id)!!.status)
        assertEquals(AudioDownloadError.CHECKSUM_MISMATCH, store.record(record.id)!!.error)
    }
}

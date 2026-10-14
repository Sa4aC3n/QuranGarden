package com.qurangarden.app.downloads

import android.content.Context
import android.content.ContextWrapper
import com.qurangarden.app.quran.AudioChapterSource
import com.qurangarden.app.quran.MappedAudioCatalog
import com.qurangarden.core.audio.AudioReader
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

    @Test fun twoSourcesForSameChapterPersistWithoutReplacingLegacyFiles() = runBlocking {
        val store = AudioDownloadStore.get(context())
        val first = record()
        store.edit { listOf(first) }
        val legacyMetadata = File(store.directory, "downloads.json").readBytes()
        val legacyComplete = store.completeFile(first).apply { writeText("Legacy private original recording") }
        val legacyPartial = store.partialFile(first).apply { writeText("Legacy private partial recording") }
        val completeBytes = legacyComplete.readBytes()
        val partialBytes = legacyPartial.readBytes()
        assertEquals(listOf(first), AudioDownloadStore(store.directory).initialize())
        assertTrue(legacyMetadata.contentEquals(File(store.directory, "downloads.json").readBytes()))
        val second = record().copy(sourceIdentity = "c".repeat(64), reciterId = 54, readId = 54)
        store.edit { it + second }
        assertEquals(listOf(first, second), AudioDownloadStore(store.directory).initialize())
        assertTrue(completeBytes.contentEquals(legacyComplete.readBytes()))
        assertTrue(partialBytes.contentEquals(legacyPartial.readBytes()))
        assertTrue(File(store.directory, "downloads.json").readText().contains("\"schemaVersion\":1"))
    }

    @Test fun sourceBoundKeysRejectDuplicatesWithoutModifyingCommittedMetadata() = runBlocking {
        val store = AudioDownloadStore.get(context())
        val first = record()
        store.edit { listOf(first) }
        val committed = File(store.directory, "downloads.json").readBytes()
        assertThrows(IllegalStateException::class.java) {
            runBlocking { store.edit { it + first.copy(id = UUID.randomUUID().toString()) } }
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { store.edit { it + first.copy(sourceIdentity = "c".repeat(64)) } }
        }
        assertEquals(listOf(first), store.initialize())
        assertTrue(committed.contentEquals(File(store.directory, "downloads.json").readBytes()))
    }

    @Test fun bothCompleteReciterCatalogsFitBoundedMetadataAndAdditionalRecordCannotCommit() = runBlocking {
        val store = AudioDownloadStore.get(context())
        val records = listOf("a".repeat(64), "c".repeat(64)).flatMap { source ->
            (1..114).map { chapter -> record().copy(surah = chapter, sourceIdentity = source) }
        }
        store.edit { records }
        assertEquals(228, AudioDownloadStore(store.directory).initialize().size)
        val committed = File(store.directory, "downloads.json").readBytes()
        assertThrows(IllegalStateException::class.java) {
            runBlocking { store.edit { it + record().copy(sourceIdentity = "d".repeat(64)) } }
        }
        assertEquals(records, store.initialize())
        assertTrue(committed.contentEquals(File(store.directory, "downloads.json").readBytes()))
    }

    @Test fun matchingCompletedSourceIsFoundAfterAnotherReadersCompletedChapter() = runBlocking {
        val context = context()
        val store = AudioDownloadStore.get(context)
        val first = record()
        val second = record().copy(sourceIdentity = "c".repeat(64), reciterId = 54, readId = 54)
        store.edit { listOf(first, second) }
        val firstFile = complete(store, first, "First reader synthetic audio")
        val secondFile = complete(store, second, "Second reader synthetic audio")
        val resolver = VerifiedAudioFiles(context) { _, _ -> true }
        assertEquals(firstFile, resolver.resolve(catalog(first), 1))
        assertEquals(secondFile, resolver.resolve(catalog(second), 1))
        resolver.invalidate(catalog(second), 1)
        assertNull(resolver.resolve(catalog(second), 1))
        assertEquals(firstFile, resolver.resolve(catalog(first), 1))
        assertEquals(AudioDownloadStatus.COMPLETE, store.record(first.id)!!.status)
    }

    @Test fun corruptionOfRequestedReaderNeverFallsBackToAnotherReadersCompleteFile() = runBlocking {
        val context = context()
        val store = AudioDownloadStore.get(context)
        val first = record()
        val second = record().copy(sourceIdentity = "c".repeat(64), reciterId = 54, readId = 54)
        store.edit { listOf(first, second) }
        val firstFile = complete(store, first, "First reader synthetic audio")
        complete(store, second, "Second reader synthetic audio").writeText("Damaged other edition")
        val resolver = VerifiedAudioFiles(context) { _, _ -> true }
        assertNull(resolver.resolve(catalog(second), 1))
        assertEquals(AudioDownloadStatus.FAILED, store.record(second.id)!!.status)
        assertEquals(AudioDownloadStatus.COMPLETE, store.record(first.id)!!.status)
        assertEquals(firstFile, resolver.resolve(catalog(first), 1))
        assertEquals(emptySet<Int>(), resolver.availableSurahs(catalog(second)))
    }

    @Test fun approvedReaderResolutionUsesRecordAndUnknownLegacyReaderIsPreserved() = runBlocking {
        val first = record()
        val second = record().copy(reciterId = AudioReader.SUDAIS.reciterId, readId = AudioReader.SUDAIS.readId)
        assertEquals(AudioReader.MISHARY, approvedDownloadReader(first))
        assertEquals(AudioReader.SUDAIS, approvedDownloadReader(second))
        val unknown = record().copy(reciterId = 999, readId = 999)
        val store = AudioDownloadStore.get(context())
        store.edit { listOf(unknown) }
        val failure = assertThrows(AudioDownloadException::class.java) { approvedDownloadReader(unknown) }
        assertEquals(AudioDownloadError.SOURCE_UNAVAILABLE, failure.reason)
        assertEquals(listOf(unknown), AudioDownloadStore(store.directory).initialize())
        assertThrows(AudioDownloadException::class.java) {
            approvedDownloadReader(first.copy(reciterId = AudioReader.SUDAIS.reciterId))
        }
        Unit
    }

    private suspend fun complete(store: AudioDownloadStore, record: AudioDownloadRecord, bytes: String): File {
        val file = store.completeFile(record).apply { writeText(bytes) }
        store.update(record.id) { it.copy(status = AudioDownloadStatus.COMPLETE,
            downloadedBytes = file.length(), totalBytes = file.length(), sha256 = audioSha256(file),
            verifiedFileModifiedMillis = file.lastModified()) }
        return file
    }
}

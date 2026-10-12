package com.qurangarden.app.downloads

import android.content.Context
import com.qurangarden.app.quran.MappedAudioCatalog
import com.qurangarden.core.downloads.AudioDownloadError
import com.qurangarden.core.downloads.AudioDownloadStatus
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Central offline lookup: partial, wrong-edition, deleted, truncated and locally changed files never play. */
internal class VerifiedAudioFiles(context: Context,
    private val verifyAudio: (File, Long) -> Boolean = AudioFileVerifier::hasCanonicalDuration) {
    private val store = AudioDownloadStore.get(context)

    suspend fun resolve(catalog: MappedAudioCatalog, surah: Int): File? = withContext(Dispatchers.IO) {
        val record = store.initialize().firstOrNull { it.surah == surah && it.status == AudioDownloadStatus.COMPLETE }
            ?: return@withContext null
        if (!record.matches(catalog)) return@withContext null
        val file = store.completeFile(record)
        val valid = try {
            file.isFile && file.length() == record.totalBytes && audioSha256(file) == record.sha256 &&
                verifyAudio(file, record.lastCanonicalEndMs)
        } catch (_: IOException) { false }
        if (!valid) {
            store.update(record.id) { current ->
                if (current.status == AudioDownloadStatus.COMPLETE && current.sha256 == record.sha256)
                    current.copy(status = AudioDownloadStatus.FAILED, error = AudioDownloadError.CHECKSUM_MISMATCH)
                else current
            }
            return@withContext null
        }
        // Recheck consent metadata after IO in case a parent removed the recording while verification ran.
        if (store.record(record.id)?.status != AudioDownloadStatus.COMPLETE || !file.isFile) null else file
    }

    suspend fun availableSurahs(catalog: MappedAudioCatalog): Set<Int> = store.initialize()
        .filter { it.status == AudioDownloadStatus.COMPLETE && it.matches(catalog) }
        .map { it.surah }.toSet()

    suspend fun invalidate(catalog: MappedAudioCatalog, surah: Int) {
        val record = store.initialize().firstOrNull {
            it.surah == surah && it.status == AudioDownloadStatus.COMPLETE && it.matches(catalog)
        } ?: return
        store.update(record.id) { current ->
            if (current.status == AudioDownloadStatus.COMPLETE)
                current.copy(status = AudioDownloadStatus.FAILED, error = AudioDownloadError.INVALID_AUDIO)
            else current
        }
    }
}

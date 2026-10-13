package com.qurangarden.app.downloads

import android.content.Context
import android.os.StatFs
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.qurangarden.app.quran.AndroidAudioCatalogLoader
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.MappedAudioCatalog
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.downloads.AudioDownloadError
import com.qurangarden.core.downloads.AudioDownloadRecord
import com.qurangarden.core.downloads.AudioDownloadStatus
import com.qurangarden.core.downloads.AudioDownloadRules
import com.qurangarden.core.downloads.AudioPackPlanning
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AudioDownloadException(val reason: AudioDownloadError) : IOException("Audio download action failed: $reason")

/** Parent commands create durable explicit consent; workers never receive a UI Boolean or arbitrary URL. */
class AudioDownloads internal constructor(
    context: Context,
    private val parentIsAuthorized: () -> Boolean,
    private val catalogLoader: suspend () -> MappedAudioCatalog,
    private val availableStorageBytes: (File) -> Long,
    private val scheduleNext: suspend () -> Unit,
) {
    constructor(context: Context, parentIsAuthorized: () -> Boolean) : this(
        context, parentIsAuthorized,
        { loadDownloadCatalog(context.applicationContext) },
        { directory -> StatFs(directory.absolutePath).availableBytes },
        { AudioDownloadScheduler.startNext(context.applicationContext, AudioDownloadStore.get(context)) },
    )
    private val appContext = context.applicationContext
    private val store = AudioDownloadStore.get(appContext)
    private val commands = Mutex()
    private var catalog: MappedAudioCatalog? = null
    val state: StateFlow<List<AudioDownloadRecord>> = store.state

    /** Reads local metadata and bundled sources only; it never creates, resumes or fetches a download. */
    suspend fun initialize() = withContext(Dispatchers.IO) {
        store.initialize()
        catalog = catalogLoader()
    }

    /** A range of ayahs should pass its surah number: the publisher's complete original chapter is stored. */
    suspend fun request(surahs: Set<Int>, wifiOnly: Boolean = true): List<AudioDownloadRecord> = commands.withLock {
        authorize()
        if (surahs.isEmpty() || surahs.size > 114 || surahs.any { it !in 1..114 }) {
            throw AudioDownloadException(AudioDownloadError.SOURCE_UNAVAILABLE)
        }
        val source = catalog ?: catalogLoader().also { catalog = it }
        val estimates = surahs.associateWith { surah ->
            val chapter = source.chapter(surah) ?: throw AudioDownloadException(AudioDownloadError.SOURCE_UNAVAILABLE)
            AudioDownloadRules.estimateBytes(chapter.lastCanonicalEndMs)
        }
        val requested = mutableListOf<AudioDownloadRecord>()
        store.edit { records ->
            authorize()
            // Budget the complete approved queue before writing any new consent. Actual publisher
            // lengths are checked again by each worker; estimates cannot guarantee disk capacity.
            val required = AudioPackPlanning.requiredFreeBytes(records, estimates)
            val storagePath = if (store.directory.isDirectory) store.directory else appContext.filesDir
            if (required > 0 && availableStorageBytes(storagePath) < required) {
                throw AudioDownloadException(AudioDownloadError.INSUFFICIENT_STORAGE)
            }
            authorize()
            val updated = records.toMutableList()
            for (surah in surahs.sorted()) {
                val chapter = source.chapter(surah) ?: throw AudioDownloadException(AudioDownloadError.SOURCE_UNAVAILABLE)
                val existing = records.firstOrNull { it.surah == surah }
                if (existing != null) {
                    if (!existing.matches(source)) throw AudioDownloadException(AudioDownloadError.SOURCE_CHANGED)
                    requested += existing
                    continue
                }
                val record = AudioDownloadRecord(UUID.randomUUID().toString(), surah, source.sourceIdentity,
                    source.reciterId, source.readId, chapter.timingSha256, chapter.url,
                    chapter.lastCanonicalEndMs, System.currentTimeMillis(), wifiOnly)
                updated += record
                requested += record
            }
            updated
        }
        // Consent commits before any network work can be enqueued. Initialization never calls this scheduler.
        scheduleNext()
        requested.toList()
    }

    suspend fun pause(id: String) = command(id) { record ->
        if (record.status !in setOf(AudioDownloadStatus.QUEUED, AudioDownloadStatus.DOWNLOADING,
                AudioDownloadStatus.VERIFYING)) return@command record
        record.copy(status = AudioDownloadStatus.PAUSED, transferGeneration = record.transferGeneration + 1)
    }

    suspend fun resume(id: String) = command(id) { record ->
        if (record.status != AudioDownloadStatus.PAUSED) return@command record
        record.copy(status = AudioDownloadStatus.QUEUED, error = null,
            transferGeneration = record.transferGeneration + 1)
    }

    suspend fun retry(id: String) = command(id) { record ->
        if (record.status != AudioDownloadStatus.FAILED) return@command record
        record.copy(status = AudioDownloadStatus.QUEUED, error = null,
            transferGeneration = record.transferGeneration + 1)
    }

    suspend fun setWifiOnly(id: String, wifiOnly: Boolean) = command(id) { record ->
        if (record.status == AudioDownloadStatus.COMPLETE) return@command record
        record.copy(wifiOnly = wifiOnly,
            status = if (record.status in setOf(AudioDownloadStatus.DOWNLOADING, AudioDownloadStatus.VERIFYING))
                AudioDownloadStatus.QUEUED else record.status,
            transferGeneration = record.transferGeneration + 1)
    }

    /** Deletes only private audio/partial files. Learning profiles, sessions and progress are never accessed. */
    suspend fun delete(id: String) = commands.withLock {
        authorize()
        val record = store.record(id) ?: return@withLock
        store.update(id) { current ->
            authorize()
            current.copy(status = AudioDownloadStatus.DELETING, transferGeneration = current.transferGeneration + 1)
        }
        AudioDownloadScheduler.cancel(appContext, id)
        store.withTransferLock(id) {
            withContext(Dispatchers.IO) {
                listOf(store.partialFile(record), store.completeFile(record)).forEach { file ->
                    if (file.exists() && !file.delete()) throw AudioDownloadException(AudioDownloadError.IO_ERROR)
                }
            }
            store.edit { records -> records.filterNot { it.id == id } }
        }
        scheduleNext()
    }

    private suspend fun command(id: String, transform: (AudioDownloadRecord) -> AudioDownloadRecord) = commands.withLock {
        authorize()
        val source = catalog ?: catalogLoader().also { catalog = it }
        var changed = false
        store.update(id) { record ->
            authorize()
            if (!record.matches(source)) throw AudioDownloadException(AudioDownloadError.SOURCE_CHANGED)
            transform(record).also { changed = it != record }
        }
        if (changed) {
            AudioDownloadScheduler.cancel(appContext, id)
            // The old HTTP read is bounded by its timeout; a new generation never shares its file handle.
            store.withTransferLock(id) { }
        }
        scheduleNext()
    }

    private fun authorize() {
        if (!parentIsAuthorized()) throw AudioDownloadException(AudioDownloadError.APPROVAL_REQUIRED)
    }
}

internal suspend fun loadDownloadCatalog(context: Context): MappedAudioCatalog = withContext(Dispatchers.IO) {
    val quran = AndroidQuranProvider(context.assets).load() as? QuranLoadResult.Available
        ?: throw AudioDownloadException(AudioDownloadError.SOURCE_UNAVAILABLE)
    try { AndroidAudioCatalogLoader(context.assets).load(quran.catalog) }
    catch (_: Exception) { throw AudioDownloadException(AudioDownloadError.SOURCE_UNAVAILABLE) }
}

internal fun AudioDownloadRecord.matches(catalog: MappedAudioCatalog): Boolean {
    val chapter = catalog.chapter(surah) ?: return false
    return sourceIdentity == catalog.sourceIdentity && reciterId == catalog.reciterId && readId == catalog.readId &&
        timingSha256 == chapter.timingSha256 && url == chapter.url && lastCanonicalEndMs == chapter.lastCanonicalEndMs
}

internal object AudioDownloadScheduler {
    const val REQUEST_ID = "approved-download-id"
    private fun workName(id: String) = "quran-audio-$id"

    suspend fun startNext(context: Context, store: AudioDownloadStore) = withContext(Dispatchers.IO) {
        val records = store.initialize()
        if (records.any { it.status in setOf(AudioDownloadStatus.DOWNLOADING, AudioDownloadStatus.VERIFYING) }) return@withContext
        val next = records.firstOrNull { it.status == AudioDownloadStatus.QUEUED } ?: return@withContext
        val request = OneTimeWorkRequestBuilder<AudioDownloadWorker>()
            .setInputData(Data.Builder().putString(REQUEST_ID, next.id).build())
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(if (next.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag("quran-audio-download").build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(next.id), ExistingWorkPolicy.KEEP, request)
            .result.get(15, TimeUnit.SECONDS)
    }

    suspend fun cancel(context: Context, id: String) = withContext(Dispatchers.IO) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(id)).result.get(15, TimeUnit.SECONDS)
    }
}

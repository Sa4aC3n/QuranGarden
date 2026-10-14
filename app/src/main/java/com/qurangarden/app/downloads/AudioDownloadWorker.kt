package com.qurangarden.app.downloads

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.qurangarden.core.downloads.AudioDownloadError
import com.qurangarden.core.downloads.AudioDownloadRecord
import com.qurangarden.core.downloads.AudioDownloadRules
import com.qurangarden.core.downloads.AudioDownloadStatus
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** WorkManager's standard initializer is sufficient; no Application, custom factory or startup networking. */
class AudioDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val store = AudioDownloadStore.get(context)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString(AudioDownloadScheduler.REQUEST_ID) ?: return@withContext Result.failure()
        val approved = try { store.record(id) }
        catch (_: IOException) { return@withContext Result.failure() }
            ?: return@withContext Result.failure()
        if (approved.status !in activeStates || approved.approvedAtMillis <= 0) return@withContext Result.success()
        store.withTransferLock(id) { executeApproved(approved) }
    }

    private suspend fun executeApproved(approved: AudioDownloadRecord): Result {
        val id = approved.id
        val latest = store.record(id) ?: return Result.success()
        if (latest.transferGeneration != approved.transferGeneration || latest.status !in activeStates) return Result.success()
        return try {
            val catalog = loadDownloadCatalog(applicationContext, approvedDownloadReader(approved))
            if (!approved.matches(catalog)) throw AudioDownloadException(AudioDownloadError.SOURCE_CHANGED)
            checkNetwork(approved)
            updateActive(approved) { it.copy(status = AudioDownloadStatus.DOWNLOADING, error = null) }
            // A process may stop after the atomic rename but before metadata commits. Revalidate that file locally.
            val finished = store.completeFile(approved)
            val current = store.record(id) ?: throw CancellationException("Download removed.")
            if (approved.status == AudioDownloadStatus.VERIFYING && finished.isFile && current.totalBytes != null && finished.length() == current.totalBytes &&
                current.downloadedBytes == current.totalBytes) {
                verifyAndCommit(approved, finished, alreadyRenamed = true)
            } else {
                if (finished.exists() && !finished.delete()) throw AudioDownloadException(AudioDownloadError.IO_ERROR)
                transfer(approved)
                verifyAndCommit(approved, store.partialFile(approved), alreadyRenamed = false)
            }
            AudioDownloadScheduler.startNext(applicationContext, store)
            Result.success()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) {
                store.update(id) { current ->
                    if (current.transferGeneration == approved.transferGeneration && current.status in activeStates)
                        current.copy(status = AudioDownloadStatus.QUEUED) else current
                }
            }
            throw cancelled
        } catch (failure: AudioDownloadException) {
            val transient = failure.reason in setOf(AudioDownloadError.NETWORK_UNAVAILABLE, AudioDownloadError.IO_ERROR)
            val retry = transient && runAttemptCount < 3
            store.update(id) { current ->
                if (current.transferGeneration == approved.transferGeneration && current.status in activeStates)
                    current.copy(status = if (retry) AudioDownloadStatus.QUEUED else AudioDownloadStatus.FAILED,
                        error = failure.reason) else current
            }
            if (retry) Result.retry() else {
                AudioDownloadScheduler.startNext(applicationContext, store)
                Result.failure()
            }
        } catch (_: IOException) {
            store.update(id) { current ->
                if (current.transferGeneration == approved.transferGeneration && current.status in activeStates)
                    current.copy(status = AudioDownloadStatus.FAILED, error = AudioDownloadError.IO_ERROR) else current
            }
            AudioDownloadScheduler.startNext(applicationContext, store)
            Result.failure()
        } catch (_: RuntimeException) {
            store.update(id) { current ->
                if (current.transferGeneration == approved.transferGeneration && current.status in activeStates)
                    current.copy(status = AudioDownloadStatus.FAILED, error = AudioDownloadError.IO_ERROR) else current
            }
            AudioDownloadScheduler.startNext(applicationContext, store)
            Result.failure()
        }
    }

    private suspend fun transfer(approved: AudioDownloadRecord) {
        val head = connect(approved.url, "HEAD")
        val publisher: PublisherHeaders
        try {
            if (head.responseCode != HttpURLConnection.HTTP_OK) throw AudioDownloadException(AudioDownloadError.HTTP_ERROR)
            publisher = headers(head)
        } finally { head.disconnect() }
        if (!store.directory.isDirectory && !store.directory.mkdirs()) throw AudioDownloadException(AudioDownloadError.IO_ERROR)
        val partial = store.partialFile(approved)
        var current = store.record(approved.id) ?: throw CancellationException("Download removed.")
        var offset = if (partial.isFile) partial.length() else 0L
        val safeOffset = AudioDownloadRules.resumeOffset(offset, publisher.totalBytes,
            current.totalBytes, current.resumeValidator, publisher.resumeValidator)
        if (offset != safeOffset) {
            if (partial.exists() && !partial.delete()) throw AudioDownloadException(AudioDownloadError.IO_ERROR)
            offset = 0
        }
        val requiredFree = publisher.totalBytes - offset + AudioDownloadRules.STORAGE_MARGIN_BYTES
        if (StatFs(store.directory.absolutePath).availableBytes < requiredFree) {
            throw AudioDownloadException(AudioDownloadError.INSUFFICIENT_STORAGE)
        }
        updateActive(approved) { it.copy(downloadedBytes = offset, totalBytes = publisher.totalBytes,
            etag = publisher.etag, lastModified = publisher.lastModified, sha256 = null,
            verifiedFileModifiedMillis = null) }
        if (offset == publisher.totalBytes) return
        val connection = connect(approved.url, "GET").apply {
            if (offset > 0) {
                setRequestProperty("Range", "bytes=$offset-")
                setRequestProperty("If-Range", checkNotNull(publisher.resumeValidator))
            }
        }
        try {
            val response = connection.responseCode
            if (response !in setOf(HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_PARTIAL)) {
                throw AudioDownloadException(AudioDownloadError.HTTP_ERROR)
            }
            if (!publisher.sameEntity(connection)) throw AudioDownloadException(AudioDownloadError.INVALID_HEADERS)
            if (response == HttpURLConnection.HTTP_OK) {
                // A publisher may decline Range. Its full response replaces the partial file, never appends to it.
                offset = 0
                if (connection.contentLengthLong != publisher.totalBytes) throw AudioDownloadException(AudioDownloadError.INVALID_HEADERS)
            } else if (offset <= 0 || !AudioDownloadRules.validContentRange(
                    connection.getHeaderField("Content-Range"), offset, publisher.totalBytes) ||
                connection.contentLengthLong != publisher.totalBytes - offset) {
                throw AudioDownloadException(AudioDownloadError.INVALID_RANGE)
            }
            FileOutputStream(partial, offset > 0).use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(32_768)
                    var written = offset
                    var lastCommitted = offset
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        current = store.state.value.firstOrNull { it.id == approved.id }
                            ?: throw CancellationException("Download removed.")
                        ensureCurrent(approved, current)
                        checkNetwork(current)
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (written > publisher.totalBytes - count) throw AudioDownloadException(AudioDownloadError.INVALID_HEADERS)
                        output.write(buffer, 0, count)
                        written += count
                        if (written - lastCommitted >= 262_144) {
                            output.flush()
                            output.fd.sync()
                            updateActive(approved) { it.copy(downloadedBytes = written) }
                            lastCommitted = written
                        }
                    }
                    output.flush()
                    output.fd.sync()
                    updateActive(approved) { it.copy(downloadedBytes = written) }
                    if (written != publisher.totalBytes) throw AudioDownloadException(AudioDownloadError.IO_ERROR)
                }
            }
        } finally { connection.disconnect() }
    }

    private suspend fun verifyAndCommit(approved: AudioDownloadRecord, file: File, alreadyRenamed: Boolean) {
        updateActive(approved) { it.copy(status = AudioDownloadStatus.VERIFYING) }
        val current = store.record(approved.id) ?: throw CancellationException("Download removed.")
        ensureCurrent(approved, current)
        if (!file.isFile || file.length() != current.totalBytes) throw AudioDownloadException(AudioDownloadError.INVALID_AUDIO)
        val hash = audioSha256(file)
        if (!AudioFileVerifier.hasCanonicalDuration(file, approved.lastCanonicalEndMs)) {
            throw AudioDownloadException(AudioDownloadError.INVALID_AUDIO)
        }
        currentCoroutineContext().ensureActive()
        // Serialize the rename and COMPLETE metadata against parent pause/delete and transfer generations.
        store.edit { records ->
            val latest = records.firstOrNull { it.id == approved.id } ?: throw CancellationException("Download removed.")
            ensureCurrent(approved, latest)
            val target = store.completeFile(approved)
            if (!alreadyRenamed) Files.move(file.toPath(), target.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            records.map { record -> if (record.id != approved.id) record else record.copy(
                status = AudioDownloadStatus.COMPLETE, downloadedBytes = target.length(), sha256 = hash,
                verifiedFileModifiedMillis = target.lastModified(), error = null) }
        }
    }

    private suspend fun updateActive(approved: AudioDownloadRecord,
        transform: (AudioDownloadRecord) -> AudioDownloadRecord) = store.update(approved.id) { current ->
        ensureCurrent(approved, current)
        transform(current)
    }

    private fun ensureCurrent(approved: AudioDownloadRecord, current: AudioDownloadRecord) {
        if (!AudioDownloadRules.mayMutate(approved, current, isStopped)) {
            throw CancellationException("Download request stopped.")
        }
    }

    private fun checkNetwork(record: AudioDownloadRecord) {
        val manager = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        if (capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true ||
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
            (record.wifiOnly && (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)))) {
            throw AudioDownloadException(AudioDownloadError.NETWORK_UNAVAILABLE)
        }
    }

    private fun connect(url: String, method: String): HttpURLConnection {
        if (!AudioDownloadRules.isPublisherUrl(url)) throw AudioDownloadException(AudioDownloadError.SOURCE_CHANGED)
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false // Redirects cannot escape the registered exact publisher recording.
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Accept", "audio/mpeg, application/octet-stream")
            setRequestProperty("User-Agent", "QuranGarden/1 AudioDownload")
        }
    }

    private fun headers(connection: HttpURLConnection): PublisherHeaders {
        val length = connection.contentLengthLong
        val encoding = connection.getHeaderField("Content-Encoding")
        if (length !in 1..AudioDownloadRules.MAX_RECORDING_BYTES ||
            (!encoding.isNullOrEmpty() && !encoding.equals("identity", ignoreCase = true))) {
            throw AudioDownloadException(AudioDownloadError.INVALID_HEADERS)
        }
        return PublisherHeaders(length, connection.getHeaderField("ETag"), connection.getHeaderField("Last-Modified"))
    }

    private data class PublisherHeaders(val totalBytes: Long, val etag: String?, val lastModified: String?) {
        val resumeValidator: String? get() = etag?.takeIf { it.startsWith('"') && it.endsWith('"') }
            ?: lastModified?.takeIf { it.isNotBlank() }
        fun sameEntity(response: HttpURLConnection): Boolean {
            val encoding = response.getHeaderField("Content-Encoding")
            return (encoding.isNullOrEmpty() || encoding.equals("identity", ignoreCase = true)) &&
                (etag == null || response.getHeaderField("ETag") == etag) &&
                (lastModified == null || response.getHeaderField("Last-Modified") == lastModified)
        }
    }

    companion object {
        private val activeStates = setOf(AudioDownloadStatus.QUEUED, AudioDownloadStatus.DOWNLOADING, AudioDownloadStatus.VERIFYING)
    }
}

/** The SHA detects later local corruption; it is not presented as a publisher-signed authenticity checksum. */
internal fun audioSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(32_768)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

internal object AudioFileVerifier {
    fun hasCanonicalDuration(file: File, lastCanonicalEndMs: Long): Boolean {
        val metadata = MediaMetadataRetriever()
        return try {
            metadata.setDataSource(file.absolutePath)
            val duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val mime = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            duration != null && duration >= lastCanonicalEndMs && duration <= 86_400_000 &&
                mime in setOf("audio/mpeg", "audio/mp3", "audio/x-mpeg")
        } catch (_: RuntimeException) { false }
        finally { metadata.release() }
    }
}

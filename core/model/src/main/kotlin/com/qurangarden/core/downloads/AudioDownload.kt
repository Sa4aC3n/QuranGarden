package com.qurangarden.core.downloads

import java.net.URI
import java.util.UUID

enum class AudioDownloadStatus { QUEUED, DOWNLOADING, VERIFYING, PAUSED, COMPLETE, FAILED, DELETING }

enum class AudioDownloadError {
    SOURCE_UNAVAILABLE, SOURCE_CHANGED, NETWORK_UNAVAILABLE, HTTP_ERROR, INVALID_HEADERS,
    INVALID_RANGE, INSUFFICIENT_STORAGE, IO_ERROR, CHECKSUM_MISMATCH, INVALID_AUDIO,
    APPROVAL_REQUIRED, METADATA_CORRUPT,
}

/** App-wide, source-bound recordings. Child identifiers and learning progress never enter this record. */
data class AudioDownloadRecord(
    val id: String,
    val surah: Int,
    val sourceIdentity: String,
    val reciterId: Long,
    val readId: Long,
    val timingSha256: String,
    val url: String,
    val lastCanonicalEndMs: Long,
    val approvedAtMillis: Long,
    val wifiOnly: Boolean = true,
    val status: AudioDownloadStatus = AudioDownloadStatus.QUEUED,
    val downloadedBytes: Long = 0,
    val totalBytes: Long? = null,
    val estimateBytes: Long = AudioDownloadRules.estimateBytes(lastCanonicalEndMs),
    val etag: String? = null,
    val lastModified: String? = null,
    val sha256: String? = null,
    val verifiedFileModifiedMillis: Long? = null,
    val error: AudioDownloadError? = null,
    val transferGeneration: Long = 0,
) {
    init {
        require(UUID.fromString(id).toString() == id)
        require(surah in 1..114 && reciterId > 0 && readId > 0)
        require(AudioDownloadRules.isSha256(sourceIdentity) && AudioDownloadRules.isSha256(timingSha256))
        require(AudioDownloadRules.isPublisherUrl(url))
        require(lastCanonicalEndMs > 0 && approvedAtMillis > 0)
        require(downloadedBytes >= 0 && (totalBytes == null || totalBytes in 1..AudioDownloadRules.MAX_RECORDING_BYTES))
        require(totalBytes == null || downloadedBytes <= totalBytes)
        require(estimateBytes > 0)
        require(transferGeneration >= 0)
        require(sha256 == null || AudioDownloadRules.isSha256(sha256))
        if (status == AudioDownloadStatus.COMPLETE) {
            require(totalBytes != null && downloadedBytes == totalBytes && sha256 != null &&
                verifiedFileModifiedMillis != null && verifiedFileModifiedMillis > 0 && error == null)
        }
    }

    /** A weak ETag is not a valid If-Range entity validator. A publisher modification date may be used instead. */
    val resumeValidator: String?
        get() = etag?.takeIf { it.startsWith('"') && it.endsWith('"') }
            ?: lastModified?.takeIf { it.isNotBlank() }
}

object AudioDownloadRules {
    const val MAX_RECORDING_BYTES = 536_870_912L
    const val STORAGE_MARGIN_BYTES = 16_777_216L

    /** Estimate only: 256 kbit/s plus 10 percent. Publisher Content-Length replaces this during download. */
    fun estimateBytes(durationMs: Long): Long {
        require(durationMs in 1..86_400_000)
        return ((durationMs * 32L * 11L) / 10L).coerceAtLeast(65_536)
    }

    fun isSha256(value: String): Boolean = value.matches(Regex("[0-9a-f]{64}"))

    /** Only the same positively identified publisher object may reuse partial bytes after interruption. */
    fun resumeOffset(partialBytes: Long, publisherBytes: Long, storedBytes: Long?,
        storedValidator: String?, publisherValidator: String?): Long =
        if (partialBytes in 0..publisherBytes && publisherBytes in 1..MAX_RECORDING_BYTES &&
            storedBytes == publisherBytes && storedValidator != null && storedValidator == publisherValidator)
            partialBytes else 0

    /** Every progress update and final COMPLETE commit passes this generation/status guard. */
    fun mayMutate(approved: AudioDownloadRecord, current: AudioDownloadRecord, workerStopped: Boolean): Boolean =
        !workerStopped && current.id == approved.id && current.sourceIdentity == approved.sourceIdentity &&
            current.transferGeneration == approved.transferGeneration && current.approvedAtMillis == approved.approvedAtMillis &&
            current.status in setOf(AudioDownloadStatus.QUEUED, AudioDownloadStatus.DOWNLOADING, AudioDownloadStatus.VERIFYING)

    fun isPublisherUrl(value: String): Boolean = try {
        val uri = URI(value)
        val host = uri.host?.lowercase().orEmpty()
        uri.scheme == "https" && (host == "mp3quran.net" || host.endsWith(".mp3quran.net")) &&
            uri.rawUserInfo == null && uri.port in listOf(-1, 443) && uri.rawQuery == null &&
            uri.rawFragment == null && uri.path?.endsWith(".mp3") == true
    } catch (_: Exception) { false }

    /** Reject mismatched range bounds, changed totals, truncated bodies and unbounded publisher responses. */
    fun validContentRange(value: String?, offset: Long, expectedTotal: Long): Boolean {
        val match = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matchEntire(value.orEmpty()) ?: return false
        val start = match.groupValues[1].toLongOrNull() ?: return false
        val end = match.groupValues[2].toLongOrNull() ?: return false
        val total = match.groupValues[3].toLongOrNull() ?: return false
        return start == offset && end == total - 1 && total == expectedTotal && total in 1..MAX_RECORDING_BYTES
    }
}

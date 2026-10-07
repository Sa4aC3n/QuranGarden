package com.qurangarden.app.sync

import com.qurangarden.core.sync.EncryptedFamilyBackup
import com.qurangarden.core.sync.FamilySnapshotCodec
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale

data class EncryptedRemoteSnapshot(val revision: String, val bytes: ByteArray)
sealed interface CloudPutResult {
    data class Written(val revision: String) : CloudPutResult
    data object Conflict : CloudPutResult
}
interface EncryptedCloudTransport {
    suspend fun fetch(): EncryptedRemoteSnapshot?
    suspend fun put(bytes: ByteArray, expectedRevision: String?): CloudPutResult
}
class CloudTransportException(val status: Int, message: String) : IllegalStateException(message)

/** HTTPS, family-scoped encrypted blobs and HTTP conditional writes. Redirects are never followed. */
class HttpsEncryptedCloudTransport(private val credentials: CloudCredentials) : EncryptedCloudTransport {
    init { credentials.validate() }
    private val url = URI(credentials.endpoint.trimEnd('/') + "/families/${credentials.familyId}/snapshot").toURL()

    override suspend fun fetch(): EncryptedRemoteSnapshot? {
        val connection = connection("GET")
        try {
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return null
            requireSuccess(status)
            val length = connection.contentLengthLong
            require(length == -1L || length in 64..EncryptedFamilyBackup.MAX_FILE_BYTES.toLong()) {
                "Remote backup exceeds its size limit."
            }
            check(connection.contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) == "application/octet-stream") {
                "Cloud response has an unexpected content type."
            }
            val revision = revision(connection)
            val bytes = connection.inputStream.use { FamilySnapshotCodec.readBounded(it, EncryptedFamilyBackup.MAX_FILE_BYTES) }
            require(bytes.size >= 64)
            return EncryptedRemoteSnapshot(revision, bytes)
        } finally { connection.disconnect() }
    }

    override suspend fun put(bytes: ByteArray, expectedRevision: String?): CloudPutResult {
        require(bytes.size in 64..EncryptedFamilyBackup.MAX_FILE_BYTES)
        if (expectedRevision != null) validateRevision(expectedRevision)
        val connection = connection("PUT")
        try {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            if (expectedRevision == null) connection.setRequestProperty("If-None-Match", "*")
            else connection.setRequestProperty("If-Match", expectedRevision)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            if (status == 409 || status == 412) return CloudPutResult.Conflict
            requireSuccess(status)
            return CloudPutResult.Written(revision(connection))
        } finally { connection.disconnect() }
    }

    private fun connection(method: String): HttpURLConnection = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = method; instanceFollowRedirects = false; useCaches = false
        connectTimeout = 12_000; readTimeout = 25_000
        setRequestProperty("Accept", "application/octet-stream")
        setRequestProperty("Authorization", "Bearer ${credentials.bearerToken}")
    }
    private fun requireSuccess(status: Int) {
        if (status !in 200..299) throw CloudTransportException(status, when (status) {
            401, 403 -> "Cloud authorization was refused."
            in 300..399 -> "Cloud redirects are refused."
            else -> "Cloud synchronization request failed."
        })
    }
    private fun revision(connection: HttpURLConnection): String =
        checkNotNull(connection.getHeaderField("ETag")) { "Cloud response has no revision." }.also(::validateRevision)
    private fun validateRevision(value: String) {
        require(value.matches(Regex("\"[0-9]{1,19}\""))) { "Invalid cloud revision." }
    }
}

package com.qurangarden.app.downloads

import android.content.Context
import android.util.AtomicFile
import com.qurangarden.core.downloads.AudioDownloadError
import com.qurangarden.core.downloads.AudioDownloadRecord
import com.qurangarden.core.downloads.AudioDownloadStatus
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** One process-wide serialized owner; AtomicFile preserves the last committed metadata on interruption. */
internal class AudioDownloadStore(val directory: File) {
    private val mutex = Mutex()
    private val transfers = ConcurrentHashMap<String, Mutex>()
    private val metadata = AtomicFile(File(directory, "downloads.json"))
    private val mutableState = MutableStateFlow<List<AudioDownloadRecord>>(emptyList())
    val state: StateFlow<List<AudioDownloadRecord>> = mutableState.asStateFlow()
    private var initialized = false

    suspend fun initialize(): List<AudioDownloadRecord> = withContext(Dispatchers.IO) {
        mutex.withLock { loadIfNeeded(); mutableState.value }
    }

    suspend fun record(id: String): AudioDownloadRecord? = initialize().firstOrNull { it.id == id }

    suspend fun edit(transform: (List<AudioDownloadRecord>) -> List<AudioDownloadRecord>): List<AudioDownloadRecord> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                loadIfNeeded()
                val records = transform(mutableState.value).toList()
                check(validRecordKeys(records)) { "Duplicate or excessive download metadata." }
                if (records == mutableState.value) return@withLock records
                if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create recording storage.")
                var stream: java.io.FileOutputStream? = null
                try {
                    stream = metadata.startWrite()
                    val payload = JSONObject().put("schemaVersion", 1)
                        .put("records", JSONArray().also { rows -> records.forEach { rows.put(encode(it)) } })
                        .toString().toByteArray(Charsets.UTF_8)
                    stream.write(payload)
                    stream.flush()
                    stream.fd.sync()
                    metadata.finishWrite(stream)
                    val staged = File(metadata.baseFile.path + ".new")
                    if (staged.exists()) {
                        java.nio.file.Files.move(staged.toPath(), metadata.baseFile.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    }
                } catch (exception: Exception) {
                    stream?.let { metadata.failWrite(it) }
                    throw exception
                }
                mutableState.value = records
                records
            }
        }

    suspend fun update(id: String, transform: (AudioDownloadRecord) -> AudioDownloadRecord) = edit { records ->
        records.map { if (it.id == id) transform(it) else it }
    }

    fun partialFile(record: AudioDownloadRecord) = File(directory, "${record.id}.part")
    fun completeFile(record: AudioDownloadRecord) = File(directory, "${record.id}.mp3")

    suspend fun <T> withTransferLock(id: String, block: suspend () -> T): T =
        transfers.getOrPut(id) { Mutex() }.withLock { block() }

    private fun loadIfNeeded() {
        if (initialized) return
        // Corrupt existing metadata is never silently discarded or converted into a fresh consent.
        val records = if (!metadata.baseFile.exists() && !File(metadata.baseFile.path + ".bak").exists()) emptyList()
        else try {
            metadata.openRead().use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8_192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(output.size() <= 2_097_152 - count) { "Download metadata is too large." }
                    output.write(buffer, 0, count)
                }
                val bytes = output.toByteArray()
                check(bytes.size <= 2_097_152) { "Download metadata is too large." }
                val source = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
                val tokener = JSONTokener(source)
                val root = tokener.nextValue() as? JSONObject ?: error("Invalid download metadata.")
                check(tokener.nextClean() == '\u0000' && root.get("schemaVersion") == 1)
                val rows = root.getJSONArray("records")
                check(rows.length() <= MAX_RECORDS)
                (0 until rows.length()).map { decode(rows.getJSONObject(it)) }.also { decoded ->
                    check(validRecordKeys(decoded))
                }
            }
        } catch (exception: Exception) { throw IOException("Existing audio metadata is corrupt; consent is unavailable.", exception) }
        mutableState.value = records
        initialized = true
    }

    private fun encode(record: AudioDownloadRecord) = JSONObject()
        .put("id", record.id).put("surah", record.surah).put("sourceIdentity", record.sourceIdentity)
        .put("reciterId", record.reciterId).put("readId", record.readId)
        .put("timingSha256", record.timingSha256).put("url", record.url)
        .put("lastCanonicalEndMs", record.lastCanonicalEndMs).put("approvedAtMillis", record.approvedAtMillis)
        .put("wifiOnly", record.wifiOnly).put("status", record.status.name)
        .put("downloadedBytes", record.downloadedBytes).put("totalBytes", record.totalBytes ?: JSONObject.NULL)
        .put("estimateBytes", record.estimateBytes).put("etag", record.etag ?: JSONObject.NULL)
        .put("lastModified", record.lastModified ?: JSONObject.NULL).put("sha256", record.sha256 ?: JSONObject.NULL)
        .put("verifiedFileModifiedMillis", record.verifiedFileModifiedMillis ?: JSONObject.NULL)
        .put("error", record.error?.name ?: JSONObject.NULL)
        .put("transferGeneration", record.transferGeneration)

    private fun decode(row: JSONObject) = AudioDownloadRecord(
        id = row.getString("id"), surah = row.exactInt("surah"), sourceIdentity = row.getString("sourceIdentity"),
        reciterId = row.exactLong("reciterId"), readId = row.exactLong("readId"),
        timingSha256 = row.getString("timingSha256"), url = row.getString("url"),
        lastCanonicalEndMs = row.exactLong("lastCanonicalEndMs"), approvedAtMillis = row.exactLong("approvedAtMillis"),
        wifiOnly = row.get("wifiOnly") as Boolean, status = AudioDownloadStatus.valueOf(row.getString("status")),
        downloadedBytes = row.exactLong("downloadedBytes"), totalBytes = row.nullableLong("totalBytes"),
        estimateBytes = row.exactLong("estimateBytes"), etag = row.nullableString("etag"),
        lastModified = row.nullableString("lastModified"), sha256 = row.nullableString("sha256"),
        verifiedFileModifiedMillis = row.nullableLong("verifiedFileModifiedMillis"),
        error = row.nullableString("error")?.let(AudioDownloadError::valueOf),
        transferGeneration = row.exactLong("transferGeneration"),
    )

    private fun JSONObject.nullableString(key: String) = if (isNull(key)) null else getString(key)
    private fun JSONObject.nullableLong(key: String) = if (isNull(key)) null else exactLong(key)
    private fun JSONObject.exactLong(key: String): Long = when (val value = get(key)) {
        is Int -> value.toLong()
        is Long -> value
        else -> throw IOException("Non-integral audio metadata field.")
    }
    private fun JSONObject.exactInt(key: String): Int = exactLong(key).let { value ->
        check(value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())
        value.toInt()
    }

    companion object {
        private const val MAX_RECORDS = 228
        private fun validRecordKeys(records: List<AudioDownloadRecord>): Boolean =
            records.size <= MAX_RECORDS && records.map { it.id }.toSet().size == records.size &&
                records.map { it.sourceIdentity to it.surah }.toSet().size == records.size

        private val instances = ConcurrentHashMap<String, AudioDownloadStore>()
        fun get(context: Context): AudioDownloadStore {
            val path = File(context.applicationContext.filesDir, "offline-audio")
            return instances.getOrPut(path.absolutePath) { AudioDownloadStore(path) }
        }
    }
}

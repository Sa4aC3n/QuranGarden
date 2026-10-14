package com.qurangarden.app.quran

import android.content.res.AssetManager
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.quran.AyahTiming
import com.qurangarden.core.quran.AyahTimingValidator
import com.qurangarden.core.quran.QuranCatalog
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Collections
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

internal data class AyahAudioClip(val key: AyahKey, val url: String, val startMs: Long, val endMs: Long)

internal data class AudioChapterSource(
    val surah: Int,
    val url: String,
    val timingSha256: String,
    val lastCanonicalEndMs: Long,
)

/** Picker discovery only; it contains no playable clips or claim that timing payloads passed. */
internal data class AudioReaderInfo(val reader: AudioReader, val reciterName: String,
    val rewaya: String, val sourceIdentity: String)

internal class MappedAudioCatalog(
    val reciterName: String,
    val rewaya: String,
    val sourceUrl: String,
    clips: Map<AyahKey, AyahAudioClip>,
    val sourceIdentity: String,
    val reciterId: Long,
    val readId: Long,
    chapters: Map<Int, AudioChapterSource>,
    val reader: AudioReader = AudioReader.DEFAULT,
) {
    private val byKey = Collections.unmodifiableMap(LinkedHashMap(clips))
    private val byChapter = Collections.unmodifiableMap(LinkedHashMap(chapters))
    fun clip(key: AyahKey): AyahAudioClip? = byKey[key]
    fun chapter(number: Int): AudioChapterSource? = byChapter[number]
}

internal class AudioSourceException(val reason: AudioPlaybackError) : Exception("Audio source unavailable.")

/** Reads metadata only. Original timing files remain unchanged and chapter audio is never downloaded here. */
internal class AndroidAudioCatalogLoader(private val openAsset: (String) -> InputStream) {
    constructor(assets: AssetManager) : this({ path -> assets.open(path) })

    fun readerInfo(quran: QuranCatalog, reader: AudioReader = AudioReader.DEFAULT): AudioReaderInfo =
        readSource { readManifest(quran, reader).first }

    fun load(quran: QuranCatalog, reader: AudioReader = AudioReader.DEFAULT): MappedAudioCatalog =
        readSource {
            val (info, chapters) = readManifest(quran, reader)
            val clips = LinkedHashMap<AyahKey, AyahAudioClip>()
            val sources = LinkedHashMap<Int, AudioChapterSource>()
            quran.surahs.forEach { surah ->
                val chapter = chapters.getJSONObject(surah.number.toString())
                val url = chapter.getString("url")
                requireSource(isPublisherMp3(url), AudioPlaybackError.INVALID_MANIFEST)
                val payload = "timings/${surah.number.toString().padStart(3, '0')}.json"
                requireSource(chapter.getString("payloadFile") == payload, AudioPlaybackError.INVALID_MANIFEST)
                val checksum = chapter.getString("sha256")
                requireSource(checksum.matches(Regex("[0-9a-f]{64}")), AudioPlaybackError.INVALID_MANIFEST)
                val bytes = readAsset("${reader.assetRoot}/$payload", 524_288)
                requireSource(sha256(bytes) == checksum, AudioPlaybackError.CHECKSUM_MISMATCH)
                val rows = parseJson(bytes) as? JSONArray ?: fail(AudioPlaybackError.INVALID_TIMINGS)
                val timings = (0 until rows.length()).map { index ->
                    val row = rows.getJSONObject(index)
                    val ayah = integer(row, "ayah")
                    requireSource(ayah in 0..Int.MAX_VALUE.toLong(), AudioPlaybackError.INVALID_TIMINGS)
                    AyahTiming(ayah.toInt(), integer(row, "start_time"), integer(row, "end_time"))
                }
                val canonical = try {
                    AyahTimingValidator.validate(surah.ayahCount, timings)
                } catch (_: IllegalArgumentException) {
                    fail(AudioPlaybackError.INVALID_TIMINGS)
                }
                canonical.forEach { timing ->
                    val key = AyahKey(surah.number, timing.ayah)
                    clips[key] = AyahAudioClip(key, url, timing.startTimeMs, timing.endTimeMs)
                }
                sources[surah.number] = AudioChapterSource(surah.number, url, checksum,
                    canonical.maxOf { it.endTimeMs })
            }
            requireSource(clips.size == quran.verseCount, AudioPlaybackError.INVALID_TIMINGS)
            MappedAudioCatalog(info.reciterName, info.rewaya, "https://www.mp3quran.net", clips,
                info.sourceIdentity, reader.reciterId, reader.readId, sources, reader)
        }

    private fun readManifest(quran: QuranCatalog, reader: AudioReader): Pair<AudioReaderInfo, JSONObject> {
        val manifestBytes = readAsset("${reader.assetRoot}/mp3quran-manifest.json", 131_072)
        val manifest = parseJson(manifestBytes) as? JSONObject ?: fail(AudioPlaybackError.INVALID_MANIFEST)
        requireSource(integer(manifest, "schemaVersion", AudioPlaybackError.INVALID_MANIFEST) == 1L,
            AudioPlaybackError.INVALID_MANIFEST)
        requireSource(manifest.getString("sourceUrl") == "https://www.mp3quran.net", AudioPlaybackError.INVALID_MANIFEST)
        val reciter = manifest.getJSONObject("reciter")
        requireSource(integer(reciter, "id", AudioPlaybackError.INVALID_MANIFEST) == reader.reciterId &&
            integer(reciter, "readId", AudioPlaybackError.INVALID_MANIFEST) == reader.readId,
            AudioPlaybackError.INVALID_MANIFEST)
        val name = reciter.getString("name")
        val rewaya = reciter.getString("rewaya")
        requireSource(name.isNotBlank() && rewaya.isNotBlank(), AudioPlaybackError.INVALID_MANIFEST)
        val chapters = manifest.getJSONObject("chapters")
        requireSource(chapters.length() == 114, AudioPlaybackError.INVALID_MANIFEST)
        quran.surahs.forEach { surah ->
            val chapter = chapters.getJSONObject(surah.number.toString())
            requireSource(isPublisherMp3(chapter.getString("url")), AudioPlaybackError.INVALID_MANIFEST)
            requireSource(chapter.getString("payloadFile") ==
                "timings/${surah.number.toString().padStart(3, '0')}.json", AudioPlaybackError.INVALID_MANIFEST)
            requireSource(chapter.getString("sha256").matches(Regex("[0-9a-f]{64}")), AudioPlaybackError.INVALID_MANIFEST)
        }
        return AudioReaderInfo(reader, name, rewaya, sha256(manifestBytes)) to chapters
    }

    private inline fun <T> readSource(block: () -> T): T {
        try {
            return block()
        } catch (exception: AudioSourceException) {
            throw exception
        } catch (_: FileNotFoundException) {
            fail(AudioPlaybackError.MISSING_ASSET)
        } catch (_: java.nio.charset.CharacterCodingException) {
            fail(AudioPlaybackError.INVALID_MANIFEST)
        } catch (_: IOException) {
            fail(AudioPlaybackError.IO_ERROR)
        } catch (_: JSONException) {
            fail(AudioPlaybackError.INVALID_MANIFEST)
        }
    }

    private fun parseJson(bytes: ByteArray): Any {
        val decoded = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
        val tokener = JSONTokener(decoded)
        val parsed = tokener.nextValue()
        requireSource(tokener.nextClean() == '\u0000', AudioPlaybackError.INVALID_MANIFEST)
        return parsed
    }

    private fun integer(value: JSONObject, field: String, reason: AudioPlaybackError = AudioPlaybackError.INVALID_TIMINGS): Long = when (val number = value.get(field)) {
        is Int -> number.toLong()
        is Long -> number
        else -> fail(reason)
    }

    private fun isPublisherMp3(url: String): Boolean = try {
        val uri = URI(url)
        val host = uri.host?.lowercase().orEmpty()
        uri.scheme == "https" && (host == "mp3quran.net" || host.endsWith(".mp3quran.net")) &&
            uri.rawUserInfo == null && uri.port in listOf(-1, 443) && uri.rawQuery == null &&
            uri.rawFragment == null && uri.path?.endsWith(".mp3") == true
    } catch (_: Exception) { false }

    private fun readAsset(path: String, maximum: Int): ByteArray = openAsset(path).use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (total > maximum - count) throw IOException("Timing source exceeds size limit.")
            output.write(buffer, 0, count)
            total += count
        }
        output.toByteArray()
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun requireSource(condition: Boolean, reason: AudioPlaybackError) { if (!condition) fail(reason) }
    private fun fail(reason: AudioPlaybackError): Nothing = throw AudioSourceException(reason)
}

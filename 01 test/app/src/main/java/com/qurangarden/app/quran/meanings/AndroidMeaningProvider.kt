package com.qurangarden.app.quran.meanings

import android.content.res.AssetManager
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.quran.QuranCatalog
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Offline, immutable boundary for publisher-reviewed source meanings. Manifest review metadata
 * documents the original publisher's editorial process, not approval of an app-created adaptation.
 * Every original JSON response is hashed and checked against the loaded Quran's canonical keys.
 */
class AndroidMeaningProvider internal constructor(private val openAsset: (String) -> InputStream) {
    constructor(assets: AssetManager) : this({ path -> assets.open(path) })

    private val mutex = Mutex()
    private val cache = mutableMapOf<MeaningLanguage, MeaningLoadResult.Available>()

    suspend fun load(quran: QuranCatalog, language: MeaningLanguage): MeaningLoadResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            cache[language]?.let { return@withLock it }
            try {
                val manifest = parseJson(readAsset("meanings/manifest.json", 262_144)) as? JSONObject
                    ?: fail(MeaningUnavailableReason.INVALID_MANIFEST)
                checkSource(integer(manifest, "schemaVersion") == 1L && integer(manifest, "verseCount") == 6_236L,
                    MeaningUnavailableReason.INVALID_MANIFEST)
                checkSource(manifest.getString("sourceUrl") == "https://quranenc.com",
                    MeaningUnavailableReason.INVALID_MANIFEST)
                val source = manifest.getJSONObject("translations").getJSONObject(language.isoCode)
                val provenance = provenance(source, language)
                val chapters = source.getJSONObject("chapters")
                checkSource(chapters.length() == 114 && quran.surahs.size == 114 && quran.verseCount == 6_236,
                    MeaningUnavailableReason.INVALID_DATA)
                val meanings = ArrayList<SourceMeaning>(6_236)
                quran.surahs.forEach { surah ->
                    val chapter = chapters.getJSONObject(surah.number.toString())
                    val path = "${language.sourceKey}/${surah.number.toString().padStart(3, '0')}.json"
                    checkSource(chapter.getString("payloadFile") == path,
                        MeaningUnavailableReason.INVALID_MANIFEST)
                    checkSource(chapter.getString("url") ==
                        "https://quranenc.com/api/v1/translation/sura/${language.sourceKey}/${surah.number}",
                        MeaningUnavailableReason.INVALID_MANIFEST)
                    val checksum = chapter.getString("sha256")
                    checkSource(checksum.matches(Regex("[0-9a-f]{64}")), MeaningUnavailableReason.INVALID_MANIFEST)
                    val payload = readAsset("meanings/$path", 2_097_152)
                    checkSource(sha256(payload) == checksum, MeaningUnavailableReason.CHECKSUM_MISMATCH)
                    val response = parseJson(payload) as? JSONObject ?: fail(MeaningUnavailableReason.INVALID_DATA)
                    val rows = response.getJSONArray("result")
                    checkSource(rows.length() == surah.ayahCount, MeaningUnavailableReason.INVALID_DATA)
                    for (index in 0 until rows.length()) {
                        val row = rows.getJSONObject(index)
                        val expected = AyahKey(surah.number, index + 1)
                        checkSource(sourceNumber(row, "sura") == expected.surah &&
                            sourceNumber(row, "aya") == expected.ayah && quran.verse(expected) != null,
                            MeaningUnavailableReason.INVALID_DATA)
                        val text = string(row, "translation")
                        val footnotes = if (language == MeaningLanguage.AR && row.has("footnotes") &&
                            row.get("footnotes") === JSONObject.NULL) null else string(row, "footnotes")
                        checkSource(text.isNotBlank() && safeText(text) && (footnotes == null || safeText(footnotes)),
                            MeaningUnavailableReason.INVALID_DATA)
                        // Preserve exact text and footnotes; trimming, translating, or dropping notes is prohibited.
                        meanings += SourceMeaning(expected, text, footnotes)
                    }
                }
                checkSource(meanings.size == 6_236, MeaningUnavailableReason.INVALID_DATA)
                MeaningLoadResult.Available(MeaningCatalog(language, meanings), provenance).also { cache[language] = it }
            } catch (exception: MeaningSourceException) {
                MeaningLoadResult.Unavailable(exception.reason)
            } catch (_: FileNotFoundException) {
                MeaningLoadResult.Unavailable(MeaningUnavailableReason.MISSING_ASSET)
            } catch (_: CharacterCodingException) {
                MeaningLoadResult.Unavailable(MeaningUnavailableReason.INVALID_DATA)
            } catch (_: JSONException) {
                MeaningLoadResult.Unavailable(MeaningUnavailableReason.INVALID_DATA)
            } catch (_: IOException) {
                MeaningLoadResult.Unavailable(MeaningUnavailableReason.IO_ERROR)
            }
        }
    }

    private fun provenance(source: JSONObject, language: MeaningLanguage): MeaningProvenance {
        val expectedPublisher = when (language) {
            MeaningLanguage.AR -> "Tafsir Center for Quranic Studies"
            MeaningLanguage.EN -> "Rowwad Translation Center"
        }
        val expectedEditorial = when (language) {
            MeaningLanguage.AR -> "https://mokhtasr.com/ar/about"
            MeaningLanguage.EN -> "https://quranenc.com/en/home"
        }
        val version = source.get("contentVersion") as? String ?: fail(MeaningUnavailableReason.INVALID_MANIFEST)
        val title = source.get("title") as? String ?: fail(MeaningUnavailableReason.INVALID_MANIFEST)
        checkSource(source.getString("sourceKey") == language.sourceKey &&
            source.getString("language") == language.isoCode && title.isNotBlank() &&
            source.getString("publisher") == expectedPublisher &&
            source.getString("verificationStatus") == "VERIFIED" &&
            source.getString("reviewScope") == "ORIGINAL_PUBLISHER_CONTENT" &&
            source.getString("childReviewStatus") == "NOT_CHILD_ADAPTED" &&
            source.getString("editorialEvidenceUrl") == expectedEditorial &&
            source.getString("rightsUrl") == "https://quranenc.com/en/home/api" &&
            source.getString("sourceUrl") == "https://quranenc.com/${language.isoCode}/browse/${language.sourceKey}" &&
            version.matches(Regex("[0-9]+(?:\\.[0-9]+){1,3}")), MeaningUnavailableReason.INVALID_MANIFEST)
        return MeaningProvenance(language.sourceKey, title, expectedPublisher, source.getString("sourceUrl"),
            source.getString("rightsUrl"), version, expectedEditorial)
    }

    private fun sourceNumber(row: JSONObject, field: String): Int = when (val value = row.get(field)) {
        is Int -> value
        is Long -> if (value in 1..Int.MAX_VALUE.toLong()) value.toInt() else fail(MeaningUnavailableReason.INVALID_DATA)
        is String -> if (value.matches(Regex("[1-9][0-9]{0,2}"))) value.toInt() else fail(MeaningUnavailableReason.INVALID_DATA)
        else -> fail(MeaningUnavailableReason.INVALID_DATA)
    }

    private fun integer(value: JSONObject, field: String): Long = when (val number = value.get(field)) {
        is Int -> number.toLong()
        is Long -> number
        else -> fail(MeaningUnavailableReason.INVALID_MANIFEST)
    }

    private fun string(value: JSONObject, field: String): String = value.get(field) as? String
        ?: fail(MeaningUnavailableReason.INVALID_DATA)

    private fun safeText(text: String): Boolean = text.none { it.code < 32 && it !in "\n\r\t" }

    private fun parseJson(bytes: ByteArray): Any {
        val source = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        // A UTF-8 transport BOM is not part of any meaning string; publisher JSON bytes remain intact.
        val tokener = JSONTokener(source.removePrefix("\uFEFF"))
        val parsed = tokener.nextValue()
        checkSource(tokener.nextClean() == '\u0000', MeaningUnavailableReason.INVALID_DATA)
        return parsed
    }

    private fun readAsset(path: String, maximum: Int): ByteArray = openAsset(path).use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (total > maximum - count) throw IOException("Meaning source exceeds size limit.")
            output.write(buffer, 0, count)
            total += count
        }
        output.toByteArray()
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private fun checkSource(condition: Boolean, reason: MeaningUnavailableReason) { if (!condition) fail(reason) }
    private fun fail(reason: MeaningUnavailableReason): Nothing = throw MeaningSourceException(reason)
    private class MeaningSourceException(val reason: MeaningUnavailableReason) : Exception("Meaning source unavailable.")
}

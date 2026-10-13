package com.qurangarden.app.quran

import android.content.res.AssetManager
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranDataException
import com.qurangarden.core.quran.TanzilQuranParser
import com.qurangarden.core.learning.GardenSourceSections
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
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

data class QuranProvenance(
    val sourceUrl: String,
    val contentVersion: String,
    val textSha256: String,
    val metadataSha256: String,
    val verseCount: Int,
)

enum class QuranUnavailableReason {
    MISSING_ASSET,
    INVALID_MANIFEST,
    CHECKSUM_MISMATCH,
    INVALID_DATA,
    IO_ERROR,
}

sealed interface QuranLoadResult {
    data class Available(val catalog: QuranCatalog, val provenance: QuranProvenance,
        val sections: GardenSourceSections? = null) : QuranLoadResult
    data class Unavailable(val reason: QuranUnavailableReason) : QuranLoadResult
}

/**
 * Local, read-only Quran source boundary. No network request or child data is involved.
 * The packaged acquisition manifest is provenance from the importer; matching it detects
 * payload corruption. Source acquisition and licensing evidence remain separate audit gates.
 */
class AndroidQuranProvider internal constructor(private val openAsset: (String) -> InputStream) {
    constructor(assets: AssetManager) : this({ path -> assets.open(path) })

    private val loadMutex = Mutex()
    @Volatile private var cached: QuranLoadResult.Available? = null

    suspend fun load(): QuranLoadResult = withContext(Dispatchers.IO) {
        loadMutex.withLock {
            cached?.let { return@withLock it }
            try {
                val provenance = readManifest(readAsset("quran/manifest.json", 16_384))
                val text = readAsset("quran/tanzil-uthmani.txt", 4_194_304)
                val metadata = readAsset("quran/quran-data.xml", 1_048_576)
                if (sha256(text) != provenance.textSha256 || sha256(metadata) != provenance.metadataSha256) {
                    return@withLock QuranLoadResult.Unavailable(QuranUnavailableReason.CHECKSUM_MISMATCH)
                }
                val catalog = TanzilQuranParser.parse(text, metadata)
                if (catalog.verseCount != provenance.verseCount) {
                    return@withLock QuranLoadResult.Unavailable(QuranUnavailableReason.INVALID_DATA)
                }
                // Navigation uses the same checksum-verified publisher metadata as the text.
                // Missing section metadata disables that navigation without replacing Quran data.
                val sections = runCatching { GardenSourceSections.fromPublisherMetadata(metadata, catalog) }.getOrNull()
                QuranLoadResult.Available(catalog, provenance, sections).also { cached = it }
            } catch (_: ManifestException) {
                QuranLoadResult.Unavailable(QuranUnavailableReason.INVALID_MANIFEST)
            } catch (_: QuranDataException) {
                QuranLoadResult.Unavailable(QuranUnavailableReason.INVALID_DATA)
            } catch (_: FileNotFoundException) {
                QuranLoadResult.Unavailable(QuranUnavailableReason.MISSING_ASSET)
            } catch (_: IOException) {
                QuranLoadResult.Unavailable(QuranUnavailableReason.IO_ERROR)
            }
        }
    }

    private fun readAsset(path: String, maximumBytes: Int): ByteArray = openAsset(path).use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (total > maximumBytes - count) throw IOException("Packaged source exceeds size limit.")
            output.write(buffer, 0, count)
            total += count
        }
        output.toByteArray()
    }

    private fun readManifest(bytes: ByteArray): QuranProvenance {
        try {
            val source = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
            val tokener = JSONTokener(source)
            val manifest = tokener.nextValue() as? JSONObject ?: throw ManifestException()
            requireManifest(tokener.nextClean() == '\u0000')
            requireManifest(manifest.get("schemaVersion") == 1)
            requireManifest(manifest.getString("contentVersion") == "1.1")
            requireManifest(manifest.getString("sourceUrl") == "https://tanzil.net")
            requireManifest(manifest.get("verseCount") == 6_236)
            val files = manifest.getJSONObject("files")
            val textChecksum = checksum(files.getJSONObject("tanzil-uthmani.txt"))
            val metadataChecksum = checksum(files.getJSONObject("quran-data.xml"))
            return QuranProvenance("https://tanzil.net", "1.1", textChecksum, metadataChecksum, 6_236)
        } catch (exception: ManifestException) {
            throw exception
        } catch (exception: JSONException) {
            throw ManifestException(exception)
        } catch (exception: java.nio.charset.CharacterCodingException) {
            throw ManifestException(exception)
        }
    }

    private fun checksum(file: JSONObject): String = file.getString("sha256").also {
        requireManifest(it.matches(Regex("[0-9a-f]{64}")))
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun requireManifest(condition: Boolean) {
        if (!condition) throw ManifestException()
    }

    private class ManifestException(cause: Throwable? = null) : Exception("Invalid acquisition manifest.", cause)
}

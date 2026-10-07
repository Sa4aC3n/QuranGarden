package com.qurangarden.app.quran

import com.qurangarden.core.model.AyahKey
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class AndroidQuranProviderTest {
    // Arbitrary secular fixtures totaling 6236 rows. Counts are not canonical Quran metadata.
    private class Fixture {
        var reads = 0
        val text = buildString {
            append("# Synthetic secular provider fixture, never approved religious content.\n")
            for (surah in 1..114) {
                val count = if (surah == 1) 134 else 54
                for (ayah in 1..count) append("$surah|$ayah|Synthetic river station $surah/$ayah\n")
            }
        }.toByteArray(Charsets.UTF_8)
        val metadata = buildString {
            append("<quran><suras>")
            var start = 0
            for (surah in 1..114) {
                val count = if (surah == 1) 134 else 54
                append("<sura index=\"$surah\" ayas=\"$count\" start=\"$start\" name=\"Test $surah\" tname=\"Secular $surah\"/>")
                start += count
            }
            append("</suras></quran>")
        }.toByteArray(Charsets.UTF_8)
        val assets = mutableMapOf(
            "quran/tanzil-uthmani.txt" to text,
            "quran/quran-data.xml" to metadata,
        )

        init { manifest() }

        fun manifest(contentVersion: String = "1.1", sourceUrl: String = "https://tanzil.net") {
            val files = JSONObject()
            listOf("tanzil-uthmani.txt", "quran-data.xml").forEach { name ->
                val hash = MessageDigest.getInstance("SHA-256").digest(assets.getValue("quran/$name"))
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                files.put(name, JSONObject().put("sha256", hash))
            }
            assets["quran/manifest.json"] = JSONObject()
                .put("schemaVersion", 1)
                .put("contentVersion", contentVersion)
                .put("sourceUrl", sourceUrl)
                .put("verseCount", 6_236)
                .put("files", files).toString().toByteArray(Charsets.UTF_8)
        }

        fun provider() = AndroidQuranProvider { path ->
            reads += 1
            ByteArrayInputStream(assets[path] ?: throw FileNotFoundException(path))
        }
    }

    @Test
    fun completeSourceIsCheckedBeforeItIsReturnedAndCached() = runBlocking {
        val fixture = Fixture()
        val provider = fixture.provider()
        val available = provider.load() as QuranLoadResult.Available
        assertEquals(6_236, available.catalog.verseCount)
        assertEquals("Synthetic river station 1/1", available.catalog.verse(AyahKey(1, 1))!!.arabic)
        assertEquals("https://tanzil.net", available.provenance.sourceUrl)
        fixture.assets.clear()
        assertSame(available, provider.load())
        assertEquals(3, fixture.reads)
    }

    @Test
    fun textOrMetadataChecksumMismatchReturnsNoCatalog() = runBlocking {
        listOf("quran/tanzil-uthmani.txt", "quran/quran-data.xml").forEach { path ->
            val fixture = Fixture()
            fixture.assets[path] = fixture.assets.getValue(path) + "Modified secular bytes".toByteArray()
            assertEquals(
                QuranLoadResult.Unavailable(QuranUnavailableReason.CHECKSUM_MISMATCH),
                fixture.provider().load(),
            )
        }
    }

    @Test
    fun matchingHashDoesNotMakeAnIncompletePayloadValid() = runBlocking {
        val fixture = Fixture()
        fixture.assets["quran/tanzil-uthmani.txt"] =
            fixture.text.toString(Charsets.UTF_8).replace("114|54|Synthetic river station 114/54\n", "").toByteArray()
        fixture.manifest()
        assertEquals(
            QuranLoadResult.Unavailable(QuranUnavailableReason.INVALID_DATA),
            fixture.provider().load(),
        )
    }

    @Test
    fun wrongPublisherOrVersionIsRejectedBeforeAnyPayloadRead() = runBlocking {
        val fixture = Fixture()
        fixture.manifest(sourceUrl = "https://example.invalid")
        assertEquals(
            QuranLoadResult.Unavailable(QuranUnavailableReason.INVALID_MANIFEST),
            fixture.provider().load(),
        )
        assertEquals(1, fixture.reads)
        fixture.manifest(contentVersion = "future-unknown")
        assertEquals(
            QuranLoadResult.Unavailable(QuranUnavailableReason.INVALID_MANIFEST),
            fixture.provider().load(),
        )
    }

    @Test
    fun absentSourceReturnsTypedStatusAndMayBeRetried() = runBlocking {
        val fixture = Fixture()
        val manifest = fixture.assets.remove("quran/manifest.json")!!
        val provider = fixture.provider()
        assertEquals(QuranLoadResult.Unavailable(QuranUnavailableReason.MISSING_ASSET), provider.load())
        fixture.assets["quran/manifest.json"] = manifest
        assertEquals(6_236, (provider.load() as QuranLoadResult.Available).catalog.verseCount)
    }

    @Test
    fun trailingManifestDataIsRejected() = runBlocking {
        val fixture = Fixture()
        fixture.assets["quran/manifest.json"] = fixture.assets.getValue("quran/manifest.json") + "unexpected".toByteArray()
        assertEquals(
            QuranLoadResult.Unavailable(QuranUnavailableReason.INVALID_MANIFEST),
            fixture.provider().load(),
        )
    }
}

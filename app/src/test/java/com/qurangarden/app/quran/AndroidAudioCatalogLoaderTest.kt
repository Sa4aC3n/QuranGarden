package com.qurangarden.app.quran

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.quran.TanzilQuranParser
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class AndroidAudioCatalogLoaderTest {
    // Synthetic secular labels and artificial intervals; no recording or canonical sourced data.
    private class Fixture(val reader: AudioReader = AudioReader.DEFAULT) {
        val quran = TanzilQuranParser.parse(
            (1..114).joinToString("\n") { "$it|1|Synthetic river station $it" }.toByteArray(),
            ("<quran><suras>" + (1..114).joinToString("") {
                "<sura index=\"$it\" ayas=\"1\" start=\"${it - 1}\" name=\"Test $it\" tname=\"Secular $it\"/>"
            } + "</suras></quran>").toByteArray(),
        )
        val assets = mutableMapOf<String, ByteArray>()
        val chapters = JSONObject()

        init {
            for (surah in 1..114) {
                val path = "timings/${surah.toString().padStart(3, '0')}.json"
                assets["${reader.assetRoot}/$path"] = JSONArray()
                    .put(JSONObject().put("ayah", 0).put("start_time", 0).put("end_time", 900))
                    .put(JSONObject().put("ayah", 1).put("start_time", 1_000).put("end_time", 2_000))
                    .toString().toByteArray()
                chapters.put(surah.toString(), JSONObject()
                    .put("url", "https://cdn.mp3quran.net/synthetic-test/$surah.mp3")
                    .put("payloadFile", path)
                    .put("sha256", hash(assets.getValue("${reader.assetRoot}/$path"))))
            }
            manifest()
        }

        fun manifest() {
            assets["${reader.assetRoot}/mp3quran-manifest.json"] = JSONObject()
                .put("schemaVersion", 1).put("sourceUrl", "https://www.mp3quran.net")
                .put("reciter", JSONObject().put("id", reader.reciterId).put("readId", reader.readId)
                    .put("name", "Synthetic source label").put("rewaya", "Synthetic edition label"))
                .put("chapters", chapters).toString().toByteArray()
        }

        fun replaceTiming(surah: Int, bytes: ByteArray) {
            val entry = chapters.getJSONObject(surah.toString())
            assets["${reader.assetRoot}/${entry.getString("payloadFile")}"] = bytes
            entry.put("sha256", hash(bytes))
            manifest()
        }

        fun loader() = AndroidAudioCatalogLoader { path ->
            ByteArrayInputStream(assets[path] ?: throw FileNotFoundException(path))
        }

        private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    @Test
    fun completeSourceUsesExactPublisherBoundsAndNeverMapsIntroduction() {
        val fixture = Fixture()
        val catalog = fixture.loader().load(fixture.quran)
        assertEquals("Synthetic source label", catalog.reciterName)
        assertEquals(AyahAudioClip(AyahKey(1, 1), "https://cdn.mp3quran.net/synthetic-test/1.mp3", 1_000, 2_000),
            catalog.clip(AyahKey(1, 1)))
        assertNull(catalog.clip(AyahKey(1, 2)))
    }

    @Test
    fun alteredTimingBytesNeverBecomePlayable() {
        val fixture = Fixture()
        fixture.assets["audio/timings/001.json"] = "[]".toByteArray()
        val failure = assertThrows(AudioSourceException::class.java) { fixture.loader().load(fixture.quran) }
        assertEquals(AudioPlaybackError.CHECKSUM_MISMATCH, failure.reason)
    }

    @Test
    fun correctlyHashedMissingCanonicalRowsStillFail() {
        val fixture = Fixture()
        fixture.replaceTiming(1, "[{\"ayah\":0,\"start_time\":0,\"end_time\":900}]".toByteArray())
        val failure = assertThrows(AudioSourceException::class.java) { fixture.loader().load(fixture.quran) }
        assertEquals(AudioPlaybackError.INVALID_TIMINGS, failure.reason)
    }

    @Test
    fun oneMissingChapterBlocksTheWholeAudioCatalog() {
        val fixture = Fixture()
        fixture.assets.remove("audio/timings/114.json")
        val failure = assertThrows(AudioSourceException::class.java) { fixture.loader().load(fixture.quran) }
        assertEquals(AudioPlaybackError.MISSING_ASSET, failure.reason)
    }

    @Test
    fun unknownHostCleartextAndAssetTraversalAreRejected() {
        listOf(
            "url" to "http://cdn.mp3quran.net/synthetic-test/1.mp3",
            "url" to "https://mp3quran.net.example.invalid/synthetic-test/1.mp3",
            "url" to "https://user:pass@cdn.mp3quran.net/synthetic-test/1.mp3",
            "payloadFile" to "../private.json",
        ).forEach { (field, value) ->
            val fixture = Fixture()
            fixture.chapters.getJSONObject("1").put(field, value)
            fixture.manifest()
            val failure = assertThrows(AudioSourceException::class.java) { fixture.loader().load(fixture.quran) }
            assertEquals(AudioPlaybackError.INVALID_MANIFEST, failure.reason)
        }
    }

    @Test
    fun fractionalTimingValuesAreRejected() {
        val fixture = Fixture()
        fixture.replaceTiming(1, "[{\"ayah\":1,\"start_time\":1.5,\"end_time\":2000}]".toByteArray())
        val failure = assertThrows(AudioSourceException::class.java) { fixture.loader().load(fixture.quran) }
        assertEquals(AudioPlaybackError.INVALID_TIMINGS, failure.reason)
    }

    @Test fun selectedReaderUsesOnlyItsExactAssetRootAndApprovedPublisherIdentity() {
        val fixture = Fixture(AudioReader.SUDAIS)
        val catalog = fixture.loader().load(fixture.quran, AudioReader.SUDAIS)
        assertEquals(AudioReader.SUDAIS, catalog.reader)
        assertEquals(54L, catalog.reciterId)
        assertEquals(54L, catalog.readId)
        assertEquals(1_000L, catalog.clip(AyahKey(1, 1))?.startMs)
        assertEquals(2_000L, catalog.clip(AyahKey(1, 1))?.endMs)
        val failure = assertThrows(AudioSourceException::class.java) { fixture.loader().load(fixture.quran) }
        assertEquals(AudioPlaybackError.MISSING_ASSET, failure.reason)
    }

    @Test fun selectedReaderNeverFallsBackToAnAvailableDifferentReader() {
        val fixture = Fixture()
        val failure = assertThrows(AudioSourceException::class.java) {
            fixture.loader().load(fixture.quran, AudioReader.SUDAIS)
        }
        assertEquals(AudioPlaybackError.MISSING_ASSET, failure.reason)
    }

    @Test fun readerManifestMustMatchBothApprovedReciterAndReadIds() {
        for (field in listOf("id", "readId")) {
            val fixture = Fixture(AudioReader.SUDAIS)
            val path = "${AudioReader.SUDAIS.assetRoot}/mp3quran-manifest.json"
            val manifest = JSONObject(String(fixture.assets.getValue(path)))
            manifest.getJSONObject("reciter").put(field, 123)
            fixture.assets[path] = manifest.toString().toByteArray()
            val failure = assertThrows(AudioSourceException::class.java) {
                fixture.loader().load(fixture.quran, AudioReader.SUDAIS)
            }
            assertEquals(AudioPlaybackError.INVALID_MANIFEST, failure.reason)
        }
    }

    @Test fun corruptSelectedReaderTimingCannotBeReplacedByAnotherReadersTiming() {
        val fixture = Fixture(AudioReader.SUDAIS)
        fixture.assets["${AudioReader.SUDAIS.assetRoot}/timings/001.json"] = "[]".toByteArray()
        val failure = assertThrows(AudioSourceException::class.java) {
            fixture.loader().load(fixture.quran, AudioReader.SUDAIS)
        }
        assertEquals(AudioPlaybackError.CHECKSUM_MISMATCH, failure.reason)
    }

    @Test fun pickerDiscoveryReadsOnlyItsManifestAndCannotBypassTimingChecks() {
        val fixture = Fixture(AudioReader.SUDAIS)
        val opened = mutableListOf<String>()
        val loader = AndroidAudioCatalogLoader { path ->
            opened += path
            ByteArrayInputStream(fixture.assets[path] ?: throw FileNotFoundException(path))
        }
        fixture.assets.remove("${AudioReader.SUDAIS.assetRoot}/timings/114.json")
        val info = loader.readerInfo(fixture.quran, AudioReader.SUDAIS)
        assertEquals(AudioReader.SUDAIS, info.reader)
        assertEquals("Synthetic source label", info.reciterName)
        assertEquals(listOf("${AudioReader.SUDAIS.assetRoot}/mp3quran-manifest.json"), opened)
        val failure = assertThrows(AudioSourceException::class.java) {
            loader.load(fixture.quran, AudioReader.SUDAIS)
        }
        assertEquals(AudioPlaybackError.MISSING_ASSET, failure.reason)
    }

    @Test fun lightweightDiscoveryStillRejectsCrossReaderIdentityAndUnsafeChapterPaths() {
        for (field in listOf("identity", "url", "payloadFile")) {
            val fixture = Fixture(AudioReader.SUDAIS)
            if (field == "identity") {
                val path = "${AudioReader.SUDAIS.assetRoot}/mp3quran-manifest.json"
                val manifest = JSONObject(String(fixture.assets.getValue(path)))
                manifest.getJSONObject("reciter").put("readId", 123)
                fixture.assets[path] = manifest.toString().toByteArray()
            } else {
                fixture.chapters.getJSONObject("114").put(field,
                    if (field == "url") "https://example.invalid/114.mp3" else "../private.json")
                fixture.manifest()
            }
            val failure = assertThrows(AudioSourceException::class.java) {
                fixture.loader().readerInfo(fixture.quran, AudioReader.SUDAIS)
            }
            assertEquals(AudioPlaybackError.INVALID_MANIFEST, failure.reason)
        }
    }
}

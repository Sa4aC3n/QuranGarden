package com.qurangarden.app.quran

import com.qurangarden.core.model.AyahKey
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Exercises the actual Android-packaged publisher assets, independent of secular fixture tests.
 * No scripture strings, chapter names, per-chapter counts or replacement bytes are hardcoded.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PackagedSourceIntegrityTest {
    @Test
    fun actualPublisherAudioMapsEveryCanonicalAyahWithoutGuessedBounds() = runBlocking {
        val assets = RuntimeEnvironment.getApplication().assets
        val quran = AndroidQuranProvider(assets).load() as QuranLoadResult.Available
        val audio = AndroidAudioCatalogLoader(assets).load(quran.catalog)
        val manifest = assets.open("audio/mp3quran-manifest.json").use {
            JSONObject(it.readBytes().toString(Charsets.UTF_8))
        }
        assertEquals(manifest.getJSONObject("reciter").getString("name"), audio.reciterName)
        var total = 0
        quran.catalog.surahs.forEach { surah ->
            val chapter = manifest.getJSONObject("chapters").getJSONObject(surah.number.toString())
            val original = assets.open("audio/${chapter.getString("payloadFile")}").use {
                org.json.JSONArray(it.readBytes().toString(Charsets.UTF_8))
            }
            for (index in 0 until original.length()) {
                val row = original.getJSONObject(index)
                if (row.getInt("ayah") == 0) continue
                val key = AyahKey(surah.number, row.getInt("ayah"))
                val clip = checkNotNull(audio.clip(key))
                assertEquals(chapter.getString("url"), clip.url)
                assertEquals(row.getLong("start_time"), clip.startMs)
                assertEquals(row.getLong("end_time"), clip.endMs)
                assertTrue(clip.startMs >= 0 && clip.endMs > clip.startMs)
                total++
            }
        }
        assertEquals(6_236, total)
    }

    @Test
    fun androidPackagedQuranContainsCompleteVerbatimPublisherPayload() = runBlocking {
        val assets = RuntimeEnvironment.getApplication().assets
        val loaded = AndroidQuranProvider(assets).load()
        assertTrue("The APK's real source assets must load successfully: $loaded", loaded is QuranLoadResult.Available)
        val available = loaded as QuranLoadResult.Available
        val catalog = available.catalog
        assertEquals(114, catalog.surahs.size)
        assertEquals(6_236, catalog.verseCount)

        val manifest = assets.open("quran/manifest.json").use {
            JSONObject(it.readBytes().toString(Charsets.UTF_8))
        }
        assertEquals(1, manifest.getInt("schemaVersion"))
        assertEquals("1.1", manifest.getString("contentVersion"))
        assertEquals(manifest.getString("contentVersion"), available.provenance.contentVersion)
        assertEquals("https://tanzil.net", manifest.getString("sourceUrl"))
        assertEquals(manifest.getInt("verseCount"), catalog.verseCount)
        val files = manifest.getJSONObject("files")
        listOf("tanzil-uthmani.txt", "quran-data.xml").forEach { name ->
            val bytes = assets.open("quran/$name").use { it.readBytes() }
            val actualHash = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            assertEquals("The packaged $name must match its acquisition manifest.",
                files.getJSONObject(name).getString("sha256"), actualHash)
            val provenanceHash = if (name == "tanzil-uthmani.txt") {
                available.provenance.textSha256
            } else available.provenance.metadataSha256
            assertEquals(actualHash, provenanceHash)
        }

        var canonicalTotal = 0
        catalog.surahs.forEachIndexed { index, surah ->
            assertEquals(index + 1, surah.number)
            assertTrue(surah.nameAr.isNotBlank())
            assertTrue(surah.nameEn.isNotBlank())
            assertEquals(surah.ayahCount, catalog.verses(surah.number).size)
            for (ayah in 1..surah.ayahCount) {
                val key = AyahKey(surah.number, ayah)
                val verse = catalog.verse(key)
                assertNotNull("Packaged catalog must contain canonical key $key.", verse)
                assertEquals(key, verse!!.key)
                assertTrue("Source text at $key must be nonempty.", verse.arabic.isNotBlank())
                canonicalTotal += 1
            }
        }
        assertEquals(catalog.verseCount, canonicalTotal)

        // Compare every catalog value directly to its original source record, preserving the exact
        // substring after the second separator. Comments and transport newlines remain in the asset.
        var publisherRecords = 0
        assets.open("quran/tanzil-uthmani.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { line ->
                if (line.isEmpty() || line.startsWith('#')) return@forEach
                val first = line.indexOf('|')
                val second = line.indexOf('|', first + 1)
                assertTrue("Original publisher record must retain its delimiters.", first > 0 && second > first)
                val key = AyahKey(line.substring(0, first).toInt(), line.substring(first + 1, second).toInt())
                assertTrue("Catalog must preserve original publisher text at $key verbatim.",
                    catalog.verse(key)?.arabic == line.substring(second + 1))
                publisherRecords += 1
            }
        }
        assertEquals(catalog.verseCount, publisherRecords)
    }
}

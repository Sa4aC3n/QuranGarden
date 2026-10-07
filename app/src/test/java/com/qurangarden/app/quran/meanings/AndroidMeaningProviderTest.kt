package com.qurangarden.app.quran.meanings

import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.model.AyahKey
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidMeaningProviderTest {
    /** Secular fixtures use canonical references from the existing publisher metadata, never source meanings. */
    private class Fixture {
        val quran = runBlocking {
            (AndroidQuranProvider(RuntimeEnvironment.getApplication().assets).load() as QuranLoadResult.Available).catalog
        }
        val assets = mutableMapOf<String, ByteArray>()
        val translations = JSONObject()
        var reads = 0

        init {
            MeaningLanguage.entries.forEach { language ->
                val chapters = JSONObject()
                quran.surahs.forEach { surah ->
                    val path = "${language.sourceKey}/${surah.number.toString().padStart(3, '0')}.json"
                    val rows = JSONArray()
                    for (ayah in 1..surah.ayahCount) rows.put(JSONObject()
                        .put("sura", surah.number.toString()).put("aya", ayah.toString())
                        .put("translation", "  Secular route ${surah.number}/$ayah & ${language.isoCode}.\n")
                        .put("footnotes", "Secular fixture note.\n  "))
                    assets["meanings/$path"] = JSONObject().put("result", rows).toString().toByteArray()
                    chapters.put(surah.number.toString(), JSONObject().put("payloadFile", path)
                        .put("url", "https://quranenc.com/api/v1/translation/sura/${language.sourceKey}/${surah.number}")
                        .put("sha256", hash(assets.getValue("meanings/$path"))))
                }
                translations.put(language.isoCode, JSONObject().put("sourceKey", language.sourceKey)
                    .put("language", language.isoCode).put("title", "Secular source integrity test")
                    .put("publisher", if (language == MeaningLanguage.AR) "Tafsir Center for Quranic Studies" else "Rowwad Translation Center")
                    .put("contentVersion", "1.0.0").put("verificationStatus", "VERIFIED")
                    .put("reviewScope", "ORIGINAL_PUBLISHER_CONTENT").put("childReviewStatus", "NOT_CHILD_ADAPTED")
                    .put("editorialEvidenceUrl", if (language == MeaningLanguage.AR) "https://mokhtasr.com/ar/about" else "https://quranenc.com/en/home")
                    .put("rightsUrl", "https://quranenc.com/en/home/api")
                    .put("sourceUrl", "https://quranenc.com/${language.isoCode}/browse/${language.sourceKey}")
                    .put("chapters", chapters))
            }
            writeManifest()
        }

        fun writeManifest() {
            assets["meanings/manifest.json"] = JSONObject().put("schemaVersion", 1).put("verseCount", 6_236)
                .put("sourceUrl", "https://quranenc.com").put("translations", translations).toString().toByteArray()
        }

        fun chapter(language: MeaningLanguage, surah: Int, modify: (JSONArray) -> Unit) {
            val chapter = translations.getJSONObject(language.isoCode).getJSONObject("chapters").getJSONObject(surah.toString())
            val path = "meanings/${chapter.getString("payloadFile")}"
            val payload = JSONObject(assets.getValue(path).toString(Charsets.UTF_8))
            modify(payload.getJSONArray("result"))
            assets[path] = payload.toString().toByteArray()
            chapter.put("sha256", hash(assets.getValue(path)))
            writeManifest()
        }

        fun provider() = AndroidMeaningProvider { path ->
            reads++
            ByteArrayInputStream(assets[path] ?: throw FileNotFoundException(path))
        }

        private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    @Test
    fun validCompleteSourcePreservesTextAndFootnotesWithNoChildApprovalClaim() = runBlocking {
        val fixture = Fixture()
        val provider = fixture.provider()
        val result = provider.load(fixture.quran, MeaningLanguage.AR) as MeaningLoadResult.Available
        assertEquals(6_236, result.catalog.verseCount)
        assertEquals("  Secular route 1/1 & ar.\n", result.catalog.meaning(AyahKey(1, 1))!!.text)
        assertEquals("Secular fixture note.\n  ", result.catalog.meaning(AyahKey(1, 1))!!.footnotes)
        assertFalse(result.provenance.childAdaptationReviewed)
        assertEquals(MeaningAgeGuidance.PARENT_GUIDED_GENERAL_SOURCE, result.provenance.ageGuidance)
        assertEquals(115, fixture.reads)
        fixture.assets.clear()
        assertSame(result, provider.load(fixture.quran, MeaningLanguage.AR))
    }

    @Test
    fun languagesAreMappedIndependentlyWithoutMachineTranslationFallback() = runBlocking {
        val fixture = Fixture()
        fixture.assets.remove("meanings/arabic_mokhtasar/001.json")
        val provider = fixture.provider()
        assertEquals(MeaningLoadResult.Unavailable(MeaningUnavailableReason.MISSING_ASSET),
            provider.load(fixture.quran, MeaningLanguage.AR))
        val english = provider.load(fixture.quran, MeaningLanguage.EN) as MeaningLoadResult.Available
        assertEquals("  Secular route 1/1 & en.\n", english.catalog.meaning(AyahKey(1, 1))!!.text)
    }

    @Test
    fun originalArabicExplicitNullFootnotesRemainNullWithoutFabricatedText() = runBlocking {
        val fixture = Fixture()
        fixture.chapter(MeaningLanguage.AR, 1) { rows ->
            rows.getJSONObject(0).put("footnotes", JSONObject.NULL)
        }
        val arabic = fixture.provider().load(fixture.quran, MeaningLanguage.AR) as MeaningLoadResult.Available
        assertEquals(null, arabic.catalog.meaning(AyahKey(1, 1))!!.footnotes)
        fixture.chapter(MeaningLanguage.AR, 1) { rows -> rows.getJSONObject(0).remove("footnotes") }
        assertEquals(MeaningLoadResult.Unavailable(MeaningUnavailableReason.INVALID_DATA),
            fixture.provider().load(fixture.quran, MeaningLanguage.AR))
    }

    @Test
    fun corruptOriginalPayloadReturnsNoPartialCatalog() = runBlocking {
        val fixture = Fixture()
        fixture.assets["meanings/arabic_mokhtasar/114.json"] =
            fixture.assets.getValue("meanings/arabic_mokhtasar/114.json") + "changed".toByteArray()
        assertEquals(MeaningLoadResult.Unavailable(MeaningUnavailableReason.CHECKSUM_MISMATCH),
            fixture.provider().load(fixture.quran, MeaningLanguage.AR))
    }

    @Test
    fun matchingChecksumDoesNotPermitWrongDuplicateOrMissingAyahKeys() = runBlocking {
        listOf<(JSONArray) -> Unit>(
            { rows -> rows.getJSONObject(0).put("aya", "2") },
            { rows -> rows.getJSONObject(0).put("sura", "2") },
            { rows -> rows.remove(rows.length() - 1) },
            { rows -> rows.getJSONObject(0).put("aya", "01") },
        ).forEach { mutation ->
            val fixture = Fixture()
            fixture.chapter(MeaningLanguage.AR, 1, mutation)
            assertEquals(MeaningLoadResult.Unavailable(MeaningUnavailableReason.INVALID_DATA),
                fixture.provider().load(fixture.quran, MeaningLanguage.AR))
        }
    }

    @Test
    fun droppedFootnotesOrEmptyTextCannotBeDisplayedEvenWithMatchingHash() = runBlocking {
        listOf<(JSONArray) -> Unit>(
            { rows -> rows.getJSONObject(0).remove("footnotes") },
            { rows -> rows.getJSONObject(0).put("translation", "   ") },
            { rows -> rows.getJSONObject(0).put("translation", 123) },
            { rows -> rows.getJSONObject(0).put("footnotes", JSONObject.NULL) },
        ).forEach { mutation ->
            val fixture = Fixture()
            fixture.chapter(MeaningLanguage.EN, 1, mutation)
            assertEquals(MeaningLoadResult.Unavailable(MeaningUnavailableReason.INVALID_DATA),
                fixture.provider().load(fixture.quran, MeaningLanguage.EN))
        }
    }

    @Test
    fun draftContentUntrustedRightsAndFalseChildApprovalAreBlockedBeforePayloadRead() = runBlocking {
        listOf("verificationStatus" to "PENDING_REVIEW", "rightsUrl" to "https://example.invalid",
            "childReviewStatus" to "REVIEWED", "reviewScope" to "APP_ADAPTATION").forEach { (field, value) ->
            val fixture = Fixture()
            fixture.translations.getJSONObject("ar").put(field, value)
            fixture.writeManifest()
            assertEquals(MeaningLoadResult.Unavailable(MeaningUnavailableReason.INVALID_MANIFEST),
                fixture.provider().load(fixture.quran, MeaningLanguage.AR))
            assertEquals(1, fixture.reads)
        }
    }

    @Test
    fun missingDatasetIsTypedAndCanBeRetriedAfterSourceInstallation() = runBlocking {
        val fixture = Fixture()
        val manifest = fixture.assets.remove("meanings/manifest.json")!!
        val provider = fixture.provider()
        assertEquals(MeaningLoadResult.Unavailable(MeaningUnavailableReason.MISSING_ASSET),
            provider.load(fixture.quran, MeaningLanguage.AR))
        fixture.assets["meanings/manifest.json"] = manifest
        assertEquals(6_236, (provider.load(fixture.quran, MeaningLanguage.AR) as MeaningLoadResult.Available).catalog.verseCount)
    }

    @Test
    fun numericalVersionCannotBeCoercedIntoSourceAttribution() = runBlocking {
        val fixture = Fixture()
        fixture.translations.getJSONObject("en").put("contentVersion", 1.0)
        fixture.writeManifest()
        assertEquals(MeaningLoadResult.Unavailable(MeaningUnavailableReason.INVALID_MANIFEST),
            fixture.provider().load(fixture.quran, MeaningLanguage.EN))
    }

    @Test
    fun packagedOriginalSourcesAreCompleteAndEveryDisplayedStringMatchesPublisherBytes() = runBlocking {
        val assets = RuntimeEnvironment.getApplication().assets
        val quran = (AndroidQuranProvider(assets).load() as QuranLoadResult.Available).catalog
        val provider = AndroidMeaningProvider(assets)
        MeaningLanguage.entries.forEach { language ->
            val loaded = provider.load(quran, language) as MeaningLoadResult.Available
            assertEquals(6_236, loaded.catalog.verseCount)
            assertFalse(loaded.provenance.childAdaptationReviewed)
            quran.surahs.forEach { surah ->
                val source = assets.open("meanings/${language.sourceKey}/${surah.number.toString().padStart(3, '0')}.json")
                    .bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText().removePrefix("\uFEFF")) }
                val rows = source.getJSONArray("result")
                assertEquals(surah.ayahCount, rows.length())
                for (index in 0 until rows.length()) {
                    val row = rows.getJSONObject(index)
                    val meaning = loaded.catalog.meaning(AyahKey(surah.number, index + 1))!!
                    assertEquals(row.getString("translation"), meaning.text)
                    assertEquals(if (row.get("footnotes") === JSONObject.NULL) null else row.getString("footnotes"),
                        meaning.footnotes)
                }
            }
        }
    }
}

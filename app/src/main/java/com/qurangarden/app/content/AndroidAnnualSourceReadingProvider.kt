package com.qurangarden.app.content

import com.qurangarden.app.quran.meanings.MeaningAgeGuidance
import com.qurangarden.app.quran.meanings.MeaningLanguage
import com.qurangarden.app.quran.meanings.MeaningLoadResult
import com.qurangarden.app.quran.meanings.MeaningProvenance
import com.qurangarden.core.content.ContentDistributionRights
import com.qurangarden.core.content.DailyPurposeCard
import com.qurangarden.core.content.PurposeCardType
import com.qurangarden.core.content.ReviewedContentLibrary
import com.qurangarden.core.content.ReviewedContentUse
import com.qurangarden.core.content.SourceReadingEvidence
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.VerificationStatus
import com.qurangarden.core.quran.QuranCatalog
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener

/**
 * A pinned reading schedule over already checked original files. This path creates no
 * explanation, translation, practical lesson, reviewer identity, or specialist approval.
 */
class AndroidAnnualSourceReadingProvider internal constructor(
    private val indexJson: String = AnnualSourceReadingRegistration.INDEX_JSON,
    references: List<AyahKey> = AnnualSourceReadingRegistration.references,
) {
    private val references = java.util.Collections.unmodifiableList(ArrayList(references))

    suspend fun load(quran: QuranCatalog, arabic: MeaningLoadResult?, english: MeaningLoadResult?):
        ReviewedContentLoadResult = withContext(Dispatchers.Default) {
        try {
            val ar = arabic as? MeaningLoadResult.Available ?: error("Original Arabic meaning is unavailable")
            val en = english as? MeaningLoadResult.Available ?: error("Original English meaning is unavailable")
            require(quran.surahs.size == 114 && quran.verseCount == 6_236)
            require(ar.catalog.language == MeaningLanguage.AR && en.catalog.language == MeaningLanguage.EN &&
                ar.catalog.verseCount == 6_236 && en.catalog.verseCount == 6_236)
            checkProvenance(ar.provenance, MeaningLanguage.AR)
            checkProvenance(en.provenance, MeaningLanguage.EN)
            val body = indexJson.toByteArray(Charsets.UTF_8)
            require(body.isNotEmpty() && body.size <= 512 * 1024)
            require(hash(body) == AnnualSourceReadingRegistration.INDEX_SHA256)
            val index = json(body)
            keys(index, setOf("schemaVersion", "contentVersion", "ownerApprovalSha256", "cards"))
            require(number(index, "schemaVersion") == 1 &&
                index.getString("contentVersion") == AnnualSourceReadingRegistration.CONTENT_VERSION &&
                index.getString("ownerApprovalSha256") == AnnualSourceReadingRegistration.OWNER_APPROVAL_SHA256)
            val rows = index.getJSONArray("cards")
            require(references.size == 365 && references.distinct().size == 365 && rows.length() == 365)
            val rights = ContentDistributionRights(VerificationStatus.VERIFIED,
                "docs/source-evidence/2026-10-07/tanzil-text-license.html",
                "58fb0159eef82cfcc5b8474d6852d5ceccdf085823aea5074eab9d32a85c461a",
                setOf("app_distribution"))
            val cards = references.mapIndexed { position, key ->
                val row = rows.getJSONObject(position)
                keys(row, ROW_KEYS)
                require(AyahKey(number(row, "surah"), number(row, "ayah")) == key)
                val original = checkNotNull(quran.verse(key)).arabic
                val arMeaning = checkNotNull(ar.catalog.meaning(key))
                val enMeaning = checkNotNull(en.catalog.meaning(key))
                require(row.getString("originalArabicSha256") == hash(original.toByteArray(Charsets.UTF_8)) &&
                    row.getString("arabicMeaningSha256") == hash(arMeaning.text.toByteArray(Charsets.UTF_8)) &&
                    row.getString("englishMeaningSha256") == hash(enMeaning.text.toByteArray(Charsets.UTF_8)))
                require(nullableHash(row, "arabicFootnotesSha256") == arMeaning.footnotes?.let {
                    hash(it.toByteArray(Charsets.UTF_8)) } &&
                    nullableHash(row, "englishFootnotesSha256") == enMeaning.footnotes?.let {
                        hash(it.toByteArray(Charsets.UTF_8)) })
                DailyPurposeCard(
                    id = "annual-source-${key.surah.toString().padStart(3, '0')}-${key.ayah.toString().padStart(3, '0')}",
                    type = PurposeCardType.QURAN,
                    originalArabic = original,
                    englishTranslation = null,
                    sourceName = "Tanzil / QuranEnc",
                    sourceReference = "${key.surah}:${key.ayah}",
                    sourceUrl = ar.provenance.sourceUrl,
                    childExplanationAr = "", childExplanationEn = "",
                    ageBandMin = 4, ageBandMax = 99,
                    practicalActionAr = "", practicalActionEn = "",
                    verificationStatus = VerificationStatus.VERIFIED,
                    reviewer = null, rights = rights,
                    contentVersion = AnnualSourceReadingRegistration.CONTENT_VERSION,
                    uses = setOf(ReviewedContentUse.WHY, ReviewedContentUse.CLOSING),
                    ayahReferences = listOf(key),
                    sourceReading = SourceReadingEvidence(
                        arMeaning.text, enMeaning.text, arMeaning.footnotes, enMeaning.footnotes,
                        ar.provenance.title, en.provenance.title,
                        ar.provenance.contentVersion, en.provenance.contentVersion,
                        ar.provenance.sourceUrl, en.provenance.sourceUrl,
                        AnnualSourceReadingRegistration.OWNER_APPROVAL_SHA256,
                    ),
                )
            }
            ReviewedContentLoadResult.Available(
                ReviewedContentLibrary(AnnualSourceReadingRegistration.CONTENT_VERSION, cards))
        } catch (_: java.io.IOException) {
            unavailable()
        } catch (_: RuntimeException) {
            unavailable()
        } catch (_: org.json.JSONException) {
            unavailable()
        }
    }

    private fun checkProvenance(source: MeaningProvenance, language: MeaningLanguage) {
        val arabic = language == MeaningLanguage.AR
        require(source.sourceKey == language.sourceKey && source.contentVersion == (if (arabic) "1.0.0" else "1.0.19"))
        require(source.title == (if (arabic) "اللغة العربية - المختصر في تفسير القرآن الكريم"
            else "English Translation - Rowwad Translation Center"))
        require(source.publisher == (if (arabic) "Tafsir Center for Quranic Studies" else "Rowwad Translation Center"))
        require(source.sourceUrl == "https://quranenc.com/${language.isoCode}/browse/${language.sourceKey}" &&
            source.rightsUrl == "https://quranenc.com/en/home/api" &&
            source.editorialEvidenceUrl == (if (arabic) "https://mokhtasr.com/ar/about" else "https://quranenc.com/en/home"))
        require(source.ageGuidance == MeaningAgeGuidance.PARENT_GUIDED_GENERAL_SOURCE && !source.childAdaptationReviewed)
    }

    private fun json(body: ByteArray): JSONObject {
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(body)).toString()
        val parser = JSONTokener(text)
        val result = parser.nextValue() as? JSONObject ?: error("Invalid reading index")
        require(parser.nextClean() == '\u0000')
        return result
    }

    private fun keys(value: JSONObject, expected: Set<String>) {
        require(value.keys().asSequence().toSet() == expected)
    }
    private fun number(value: JSONObject, field: String): Int = when (val number = value.get(field)) {
        is Int -> number
        is Long -> { require(number in Int.MIN_VALUE..Int.MAX_VALUE); number.toInt() }
        else -> error("Invalid reading reference")
    }
    private fun nullableHash(value: JSONObject, field: String): String? =
        if (value.get(field) === JSONObject.NULL) null else value.get(field) as? String ?: error("Invalid source hash")
    private fun hash(body: ByteArray) = MessageDigest.getInstance("SHA-256").digest(body)
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun unavailable() = ReviewedContentLoadResult.Unavailable(
        ReviewedContentUnavailableReason.INVALID_OR_CHANGED_SOURCE)

    internal companion object {
        val ROW_KEYS = setOf("surah", "ayah", "originalArabicSha256", "arabicMeaningSha256", "englishMeaningSha256",
            "arabicFootnotesSha256", "englishFootnotesSha256")
    }
}

package com.qurangarden.app.feature

import com.qurangarden.app.quran.meanings.MeaningAgeGuidance
import com.qurangarden.app.quran.meanings.MeaningLanguage
import com.qurangarden.app.quran.meanings.MeaningLoadResult
import com.qurangarden.app.quran.meanings.MeaningProvenance
import com.qurangarden.app.quran.meanings.SourceMeaning
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog

/** A renderer and a callback must use the same current child, canonical ayah and live epoch. */
data class InlineMeaningScope(val childId: ChildId, val securityEpoch: Int, val ayah: AyahKey) {
    init { require(securityEpoch >= 0) }

    fun belongsTo(selectedChildId: String?, currentEpoch: Int, currentAyah: AyahKey): Boolean =
        selectedChildId == childId.toString() && currentEpoch == securityEpoch && currentAyah == ayah
}

enum class InlineMeaningAvailability { LOADING, AVAILABLE, UNAVAILABLE }

/** Read-only projection of a language-specific, checksum-checked publisher result. */
class InlineMeaningEntry private constructor(
    val language: MeaningLanguage,
    val availability: InlineMeaningAvailability,
    val original: SourceMeaning?,
    val provenance: MeaningProvenance?,
) {
    companion object {
        internal fun fromResult(language: MeaningLanguage, ayah: AyahKey,
            loaded: MeaningLoadResult?): InlineMeaningEntry {
            if (loaded == null) return InlineMeaningEntry(language, InlineMeaningAvailability.LOADING, null, null)
            val available = loaded as? MeaningLoadResult.Available
                ?: return unavailable(language)
            if (available.catalog.language != language || !matchesOriginalSource(language, available.provenance))
                return unavailable(language)
            val original = available.catalog.meaning(ayah) ?: return unavailable(language)
            if (original.key != ayah || original.text.isBlank() || !safeSourceText(original.text) ||
                original.footnotes?.let { !safeSourceText(it) } == true) return unavailable(language)
            // Preserve publisher characters and nullable/empty footnotes without trimming or paraphrasing.
            return InlineMeaningEntry(language, InlineMeaningAvailability.AVAILABLE, original, available.provenance)
        }

        private fun unavailable(language: MeaningLanguage) =
            InlineMeaningEntry(language, InlineMeaningAvailability.UNAVAILABLE, null, null)

        private fun matchesOriginalSource(language: MeaningLanguage, source: MeaningProvenance): Boolean {
            val publisher = if (language == MeaningLanguage.AR) "Tafsir Center for Quranic Studies"
                else "Rowwad Translation Center"
            val editorialUrl = if (language == MeaningLanguage.AR) "https://mokhtasr.com/ar/about"
                else "https://quranenc.com/en/home"
            return source.sourceKey == language.sourceKey && source.title.isNotBlank() &&
                source.publisher == publisher &&
                source.sourceUrl == "https://quranenc.com/${language.isoCode}/browse/${language.sourceKey}" &&
                source.rightsUrl == "https://quranenc.com/en/home/api" &&
                source.contentVersion.matches(Regex("[0-9]+(?:\\.[0-9]+){1,3}")) &&
                source.editorialEvidenceUrl == editorialUrl &&
                source.ageGuidance == MeaningAgeGuidance.PARENT_GUIDED_GENERAL_SOURCE &&
                !source.childAdaptationReviewed
        }

        private fun safeSourceText(text: String): Boolean = text.none { it.code < 32 && it !in "\n\r\t" }
    }
}

/** No fallback between languages, partial source construction or runtime translation is allowed. */
class InlineMeaningPanelModel private constructor(
    val scope: InlineMeaningScope,
    val arabicOriginal: InlineMeaningEntry,
    val englishTranslation: InlineMeaningEntry,
) {
    fun belongsTo(expected: InlineMeaningScope): Boolean = scope == expected

    companion object {
        /** Supply the existing ContentFeatureController cache, loaded by AndroidMeaningProvider. */
        fun prepare(scope: InlineMeaningScope, quran: QuranCatalog,
            arabic: MeaningLoadResult?, english: MeaningLoadResult?): InlineMeaningPanelModel {
            require(quran.verse(scope.ayah) != null) { "Inline meanings require a checked canonical ayah." }
            return InlineMeaningPanelModel(scope,
                InlineMeaningEntry.fromResult(MeaningLanguage.AR, scope.ayah, arabic),
                InlineMeaningEntry.fromResult(MeaningLanguage.EN, scope.ayah, english))
        }
    }
}

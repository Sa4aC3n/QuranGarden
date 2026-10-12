package com.qurangarden.app.quran.meanings

import com.qurangarden.core.model.AyahKey
import java.util.Collections

enum class MeaningLanguage(val sourceKey: String, val isoCode: String) {
    AR("arabic_mokhtasar", "ar"),
    EN("english_rwwad", "en"),
}

/** Original published explanation/translation, never a generated child paraphrase. */
data class SourceMeaning(val key: AyahKey, val text: String, val footnotes: String?)

/** A general source should be read with a parent; no age-specific approval is inferred. */
enum class MeaningAgeGuidance { PARENT_GUIDED_GENERAL_SOURCE }

data class MeaningProvenance(
    val sourceKey: String,
    val title: String,
    val publisher: String,
    val sourceUrl: String,
    val rightsUrl: String,
    val contentVersion: String,
    val editorialEvidenceUrl: String,
    val ageGuidance: MeaningAgeGuidance = MeaningAgeGuidance.PARENT_GUIDED_GENERAL_SOURCE,
    val childAdaptationReviewed: Boolean = false,
)

class MeaningCatalog internal constructor(
    val language: MeaningLanguage,
    meanings: List<SourceMeaning>,
) {
    val verseCount: Int = meanings.size
    private val byKey = Collections.unmodifiableMap(
        LinkedHashMap<AyahKey, SourceMeaning>().apply { meanings.forEach { put(it.key, it) } },
    )

    fun meaning(key: AyahKey): SourceMeaning? = byKey[key]
}

enum class MeaningUnavailableReason {
    MISSING_ASSET,
    INVALID_MANIFEST,
    CHECKSUM_MISMATCH,
    INVALID_DATA,
    IO_ERROR,
}

sealed interface MeaningLoadResult {
    data class Available(val catalog: MeaningCatalog, val provenance: MeaningProvenance) : MeaningLoadResult
    data class Unavailable(val reason: MeaningUnavailableReason) : MeaningLoadResult
}

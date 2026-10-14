package com.qurangarden.core.content

import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.VerificationStatus
import java.time.Instant
import java.time.LocalDate
import java.net.URI
import java.util.Collections

enum class PurposeCardType { QURAN, HADITH, SCHOLAR, REFLECTION }
enum class ReviewedContentUse { WHY, CLOSING, VOCABULARY, CHILD_MEANING, LESSON }
enum class HadithGrade { SAHIH, HASAN }

data class HumanContentReview(
    val name: String,
    val approvedAt: Instant,
    val documentPath: String,
    val documentSha256: String,
    val contentSha256: String,
) {
    init {
        require(bounded(name, 160))
        require(portablePath(documentPath))
        require(sha256(documentSha256) && sha256(contentSha256))
    }
}

data class ContentDistributionRights(
    val status: VerificationStatus,
    val documentPath: String,
    val documentSha256: String,
    val allowedUses: Set<String>,
) {
    init {
        require(portablePath(documentPath) && sha256(documentSha256))
        require(allowedUses.size <= 8 && allowedUses.all { bounded(it, 80) })
    }
}

/**
 * Unchanged published meanings admitted through the owner's source approval.
 * This is source evidence, not a named specialist's review of a child adaptation.
 * Footnotes retain their original null/empty distinction and exact whitespace.
 */
data class SourceReadingEvidence(
    val arabicMeaning: String,
    val englishMeaning: String,
    val arabicFootnotes: String?,
    val englishFootnotes: String?,
    val arabicSourceName: String,
    val englishSourceName: String,
    val arabicSourceVersion: String,
    val englishSourceVersion: String,
    val arabicSourceUrl: String,
    val englishSourceUrl: String,
    val ownerApprovalSha256: String,
) {
    init {
        require(bounded(arabicMeaning, 4096) && bounded(englishMeaning, 4096))
        require(arabicFootnotes == null || arabicFootnotes.length <= 16384)
        require(englishFootnotes == null || englishFootnotes.length <= 16384)
        require(bounded(arabicSourceName, 240) && bounded(englishSourceName, 240))
        require(bounded(arabicSourceVersion, 120) && bounded(englishSourceVersion, 120))
        require(bounded(arabicSourceUrl, 1024) && publicSourceUrl(arabicSourceUrl))
        require(bounded(englishSourceUrl, 1024) && publicSourceUrl(englishSourceUrl))
        require(sha256(ownerApprovalSha256))
    }

    fun meaning(language: AppLanguage): String = when (language) {
        AppLanguage.ARABIC -> arabicMeaning
        AppLanguage.ENGLISH -> englishMeaning
    }

    fun footnotes(language: AppLanguage): String? = when (language) {
        AppLanguage.ARABIC -> arabicFootnotes
        AppLanguage.ENGLISH -> englishFootnotes
    }
}

/**
 * Editorial metadata, never generated religious text. Child adaptations require
 * rights and a named, dated, payload-bound review. Exact source readings use a
 * separate owner-approved source path and must not claim that editorial review.
 * The providers verify admitted bytes; this model cannot authenticate a reviewer.
 */
data class DailyPurposeCard(
    val id: String,
    val type: PurposeCardType,
    val originalArabic: String,
    val englishTranslation: String?,
    val sourceName: String,
    val sourceReference: String,
    val sourceUrl: String?,
    val childExplanationAr: String,
    val childExplanationEn: String,
    val ageBandMin: Int,
    val ageBandMax: Int,
    val practicalActionAr: String,
    val practicalActionEn: String,
    val verificationStatus: VerificationStatus = VerificationStatus.DRAFT,
    val reviewer: HumanContentReview? = null,
    val rights: ContentDistributionRights? = null,
    val contentVersion: String,
    val uses: Set<ReviewedContentUse> = setOf(ReviewedContentUse.WHY),
    val ayahReferences: List<AyahKey> = emptyList(),
    val hadithGrade: HadithGrade? = null,
    val hadithGradeAuthority: String? = null,
    val sourceReading: SourceReadingEvidence? = null,
) {
    init {
        require(id.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}")))
        require(ageBandMin in 4..99 && ageBandMax in ageBandMin..99)
        require(bounded(contentVersion, 120))
        require(uses.isNotEmpty() && uses.size <= ReviewedContentUse.entries.size)
        require(ayahReferences.size <= 286 && ayahReferences.distinct().size == ayahReferences.size &&
            ayahReferences.all { it.ayah <= 286 })
        listOf(originalArabic, childExplanationAr, childExplanationEn, practicalActionAr, practicalActionEn).forEach {
            require(it.length <= 4096)
        }
        require(sourceName.length <= 240 && sourceReference.length <= 1024)
        require(englishTranslation == null || englishTranslation.length <= 4096)
        require(sourceUrl == null || bounded(sourceUrl, 1024) && publicSourceUrl(sourceUrl))
        require(hadithGradeAuthority == null || bounded(hadithGradeAuthority, 240))
        if (sourceReading != null) {
            require(type == PurposeCardType.QURAN && verificationStatus == VerificationStatus.VERIFIED)
            require(reviewer == null && ayahReferences.size == 1)
            // Availability for every profile band is not age-specific content approval.
            require(ageBandMin == 4 && ageBandMax == 99)
            require(childExplanationAr.isEmpty() && childExplanationEn.isEmpty() &&
                practicalActionAr.isEmpty() && practicalActionEn.isEmpty())
            require(englishTranslation == null)
            require(uses == setOf(ReviewedContentUse.WHY, ReviewedContentUse.CLOSING))
            require(listOf(originalArabic, sourceName, sourceReference).all { bounded(it, 4096) })
            require(rights != null && rights.status == VerificationStatus.VERIFIED &&
                "app_distribution" in rights.allowedUses)
            require(hadithGrade == null && hadithGradeAuthority == null)
        } else if (verificationStatus == VerificationStatus.VERIFIED) {
            require(listOf(originalArabic, sourceName, sourceReference, childExplanationAr,
                childExplanationEn, practicalActionAr, practicalActionEn).all { bounded(it, 4096) })
            require(reviewer != null && rights != null)
            require(rights.status == VerificationStatus.VERIFIED && "app_distribution" in rights.allowedUses)
            require(englishTranslation == null || bounded(englishTranslation, 4096))
            if (type == PurposeCardType.QURAN || ReviewedContentUse.CHILD_MEANING in uses ||
                ReviewedContentUse.VOCABULARY in uses) require(ayahReferences.isNotEmpty())
            if (type == PurposeCardType.HADITH) require(hadithGrade != null && bounded(hadithGradeAuthority, 240))
            else require(hadithGrade == null && hadithGradeAuthority == null)
        }
    }

    fun explanation(language: AppLanguage): String = sourceReading?.meaning(language) ?: when (language) {
        AppLanguage.ARABIC -> childExplanationAr
        AppLanguage.ENGLISH -> childExplanationEn
    }

    fun practicalAction(language: AppLanguage): String = when (language) {
        AppLanguage.ARABIC -> practicalActionAr
        AppLanguage.ENGLISH -> practicalActionEn
    }

    fun coversAge(ageYears: Int): Boolean = ageYears in ageBandMin..ageBandMax

    /** Profiles store a band, so availability requires the entire band to fit. */
    fun coversAgeBand(ageBand: AgeBand): Boolean {
        val interval = when (ageBand) {
            AgeBand.AGES_4_TO_6 -> 4..6
            AgeBand.AGES_7_TO_9 -> 7..9
            AgeBand.AGES_10_TO_12 -> 10..12
            AgeBand.AGES_13_AND_UP -> 13..99
        }
        return coversAge(interval.first) && coversAge(interval.last)
    }
}

/** Empty means unavailable. Source readings and human-reviewed adaptations stay distinguishable. */
class ReviewedContentLibrary(val contentVersion: String, cards: List<DailyPurposeCard>) {
    val cards: List<DailyPurposeCard> = Collections.unmodifiableList(cards.map { card ->
        card.copy(uses = card.uses.toSet(), ayahReferences = card.ayahReferences.toList(),
            rights = card.rights?.copy(allowedUses = card.rights.allowedUses.toSet()))
    })

    init {
        require(bounded(contentVersion, 120) && cards.size <= 10_000)
        require(cards.map { it.id }.distinct().size == cards.size)
        require(cards.all { it.contentVersion == contentVersion })
    }

    fun query(use: ReviewedContentUse, ageBand: AgeBand, language: AppLanguage): List<DailyPurposeCard> =
        cards.filter { it.verificationStatus == VerificationStatus.VERIFIED && use in it.uses &&
            it.coversAgeBand(ageBand) && (if (it.sourceReading != null)
                it.sourceReading.meaning(language).isNotBlank()
            else it.explanation(language).isNotBlank() && it.practicalAction(language).isNotBlank())
        }.sortedBy { it.id }

    /** Stable local-date rotation over admitted, eligible records of either explicit admission kind. */
    fun daily(date: LocalDate, use: ReviewedContentUse, ageBand: AgeBand, language: AppLanguage): DailyPurposeCard? {
        val eligible = query(use, ageBand, language)
        return if (eligible.isEmpty()) null else eligible[Math.floorMod(date.toEpochDay(), eligible.size.toLong()).toInt()]
    }

    val verifiedWhyCardCount: Int get() = cards.count {
        it.verificationStatus == VerificationStatus.VERIFIED && ReviewedContentUse.WHY in it.uses
    }
    val sourceReadingCardCount: Int get() = cards.count {
        it.verificationStatus == VerificationStatus.VERIFIED && it.sourceReading != null
    }
    val humanReviewedWhyCardCount: Int get() = cards.count {
        it.verificationStatus == VerificationStatus.VERIFIED && it.sourceReading == null &&
            ReviewedContentUse.WHY in it.uses
    }
    /** Annual availability; this does not imply 365 human-reviewed child adaptations. */
    val meets365CardTarget: Boolean get() = verifiedWhyCardCount >= 365
    val meets365HumanReviewedCardTarget: Boolean get() = humanReviewedWhyCardCount >= 365
}

private val placeholders = setOf("missing", "pending", "unknown", "todo", "tbd", "not approved", "not verified", "not supplied")
private fun bounded(value: String?, maximum: Int): Boolean = value != null && value.isNotBlank() &&
    value.length <= maximum && value.trim().lowercase() !in placeholders
private fun sha256(value: String): Boolean = value.matches(Regex("[a-fA-F0-9]{64}"))
private fun portablePath(value: String): Boolean = bounded(value, 512) && !value.startsWith("/") &&
    '\\' !in value && ':' !in value && value.split('/').all { it.isNotBlank() && it != "." && it != ".." }
private fun publicSourceUrl(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null
}.getOrDefault(false)

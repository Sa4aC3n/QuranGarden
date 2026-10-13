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
 * Editorial metadata, never generated religious text. A VERIFIED declaration is
 * usable only with rights and a named, dated, payload-bound review. The offline
 * importer verifies the referenced bytes; this model cannot prove who reviewed
 * a document and does not turn a source declaration into religious approval.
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
        if (verificationStatus == VerificationStatus.VERIFIED) {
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

    fun explanation(language: AppLanguage): String = when (language) {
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

/** Empty means unavailable. Draft/rejected cards cannot become journey IDs. */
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
            it.coversAgeBand(ageBand) && it.explanation(language).isNotBlank() &&
            it.practicalAction(language).isNotBlank() }.sortedBy { it.id }

    /** Stable local-date rotation over supplied, eligible human-reviewed records. */
    fun daily(date: LocalDate, use: ReviewedContentUse, ageBand: AgeBand, language: AppLanguage): DailyPurposeCard? {
        val eligible = query(use, ageBand, language)
        return if (eligible.isEmpty()) null else eligible[Math.floorMod(date.toEpochDay(), eligible.size.toLong()).toInt()]
    }

    val verifiedWhyCardCount: Int get() = cards.count {
        it.verificationStatus == VerificationStatus.VERIFIED && ReviewedContentUse.WHY in it.uses
    }
    val meets365CardTarget: Boolean get() = verifiedWhyCardCount >= 365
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

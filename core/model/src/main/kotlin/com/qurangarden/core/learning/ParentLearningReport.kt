package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class LearningDay(val date: LocalDate, val firstLearnedAyahs: Int,
    val ayahAttempts: Int, val verifiedAyahAttempts: Int, val passageAttempts: Int,
    val verifiedPassageAttempts: Int)
data class DifficultAyah(val ayah: AyahKey, val recentAyahFailures: Int,
    val latestPassageNeedsPractice: Boolean)
data class LearningHistoryItem(val eventId: String, val surah: Int, val startAyah: Int,
    val endAyah: Int, val passageKind: PassageRecallKind?, val verified: Boolean,
    val occurredAt: Instant)
data class ParentLearningReport(val childId: ChildId, val generatedAt: Instant,
    val zoneId: String, val learnedAyahs: Int, val stableAyahs: Int,
    val dueReviewAyahs: Int, val days: List<LearningDay>,
    val difficultAyahs: List<DifficultAyah>, val recentHistory: List<LearningHistoryItem>)

/** Read-only evidence summary. Attempts are observations, never additional review credit. */
object ParentLearningReports {
    const val WINDOW_DAYS = 14
    const val HISTORY_LIMIT = 20

    fun build(childId: ChildId, progress: List<AyahProgress>, attempts: List<RecallEvidence>,
        passages: List<PassageRecallEvidence>, now: Instant, zoneId: ZoneId,
        catalog: QuranCatalog? = null): ParentLearningReport {
        require(progress.all { it.childId == childId } && attempts.all { it.key.childId == childId } &&
            passages.all { it.childId == childId }) { "Report inputs must belong to the selected child." }
        require(progress.map { it.key }.distinct().size == progress.size)
        // Imported/retried identical events count once. An immutable identity cannot change payload.
        fun <T> unique(items: List<T>, identity: (T) -> String): List<T> = items.groupBy(identity).values.map {
            require(it.distinct().size == 1) { "Conflicting report event identity." }
            it.first()
        }
        val ayahEvents = unique(attempts) { it.eventId }.filter { !it.occurredAt.isAfter(now) }
        val passageEvents = unique(passages) { it.eventId }.filter { !it.occurredAt.isAfter(now) }
        require(ayahEvents.map { it.eventId }.toSet().intersect(passageEvents.map { it.eventId }.toSet()).isEmpty())
        val today = now.atZone(zoneId).toLocalDate()
        val dates = (0 until WINDOW_DAYS).map { today.minusDays((WINDOW_DAYS - 1 - it).toLong()) }
        val ayahsByDay = ayahEvents.groupBy { it.occurredAt.atZone(zoneId).toLocalDate() }
        val passagesByDay = passageEvents.groupBy { it.occurredAt.atZone(zoneId).toLocalDate() }
        val learned = progress.filter { it.successfulRecallCount > 0 &&
            it.firstLearnedAt?.let { time -> !time.isAfter(now) } == true }
        val learnedByDay = learned.groupBy { checkNotNull(it.firstLearnedAt).atZone(zoneId).toLocalDate() }
        val days = dates.map { date ->
            val a = ayahsByDay[date].orEmpty(); val p = passagesByDay[date].orEmpty()
            LearningDay(date, learnedByDay[date].orEmpty().size, a.size, a.count { it.successful },
                p.size, p.count { it.verifiedSuccess })
        }
        // The latest parent-observed passage containing an ayah explains current passage care.
        val passageCareAyahs = if (catalog != null) PassageCareQueue.recommendations(childId,
            passageEvents, catalog, now).flatMap { it.target.ayahs }.toSet() else {
            // Catalog-free summaries remain conservative: ambiguous same-ms outcomes retain care.
            val latest = passageEvents.filter { it.parentConfirmed }.groupBy { it.target }.values
                .flatMap { events -> val at = events.maxOf { it.occurredAt }; events.filter { it.occurredAt == at } }
            latest.filter { !it.verifiedSuccess }.flatMap { it.target.ayahs }.toSet()
        }
        val progressByAyah = progress.associateBy { it.ayah }
        val difficult = (progressByAyah.keys + passageCareAyahs).mapNotNull { key ->
            val p = progressByAyah[key]
            val passageCare = key in passageCareAyahs
            if (p?.status == MemorizationStatus.NEEDS_REVIEW || (p?.recentFailureCount ?: 0) > 0 || passageCare)
                DifficultAyah(key, p?.recentFailureCount ?: 0, passageCare) else null
        }.sortedWith(compareByDescending<DifficultAyah> { it.latestPassageNeedsPractice }
            .thenByDescending { it.recentAyahFailures }.thenBy { it.ayah.surah }.thenBy { it.ayah.ayah })
        val history = (ayahEvents.map { LearningHistoryItem(it.eventId, it.key.ayah.surah,
            it.key.ayah.ayah, it.key.ayah.ayah, null, it.successful, it.occurredAt) } +
            passageEvents.map { LearningHistoryItem(it.eventId, it.target.surah, it.target.startAyah,
                it.target.endAyah, it.target.kind, it.verifiedSuccess, it.occurredAt) })
            .sortedWith(compareByDescending<LearningHistoryItem> { it.occurredAt }.thenBy { it.eventId })
            .take(HISTORY_LIMIT)
        return ParentLearningReport(childId, now, zoneId.id, learned.size,
            learned.count { it.status in setOf(MemorizationStatus.STABLE, MemorizationStatus.MASTERED) &&
                it.successfulRecallCount >= 3 },
            ReviewQueue.recommendations(progress, now).size, days, difficult, history)
    }
}

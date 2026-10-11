package com.qurangarden.core.sync

import com.qurangarden.core.learning.QgmmStep
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.learning.ReviewEngine
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ChildSettings
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.model.ProgressKey
import com.qurangarden.core.journey.*
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/** A Lamport revision identifies writes; the timestamp also prevents older progress restoration. */
data class SyncStamp(val counter: Long, val deviceId: String, val updatedAtMillis: Long) : Comparable<SyncStamp> {
    init { require(counter >= 0 && updatedAtMillis >= 0); canonicalUuid(deviceId) }
    override fun compareTo(other: SyncStamp): Int = compareValuesBy(this, other,
        SyncStamp::counter, SyncStamp::deviceId)
}

data class BackupChild(val id: String, val name: String, val ageBand: String,
    val createdAtMillis: Long, val dailyAyahs: Int, val stamp: SyncStamp)
data class BackupProgress(val childId: String, val surah: Int, val ayah: Int, val status: String,
    val firstLearnedAtMillis: Long?, val lastRecallAtMillis: Long?, val lastReviewedAtMillis: Long?,
    val successfulRecallCount: Int, val recentFailureCount: Int, val difficultyScore: Double,
    val nextReviewAtMillis: Long?, val updatedAtMillis: Long, val reviewAlgorithmVersion: Int,
    val stamp: SyncStamp)
data class BackupAttempt(val eventId: String, val childId: String, val surah: Int, val ayah: Int,
    val recalledWithoutText: Boolean, val connectedRecall: Boolean, val parentConfirmed: Boolean,
    val occurredAtMillis: Long, val stamp: SyncStamp)
data class BackupSession(val childId: String, val surah: Int, val rangeStart: Int, val rangeEnd: Int,
    val step: String, val repeatIndex: Int, val recallSuccess: Boolean, val linked: Boolean,
    val parentConfirmed: Boolean, val startedAtMillis: Long, val completedAtMillis: Long?,
    val textRevealed: Boolean, val stamp: SyncStamp)
data class BackupUnlock(val childId: String, val ruleId: String, val eventId: String, val stamp: SyncStamp)
data class BackupJourney(val childId: String, val localDate: String, val journeyType: String,
    val zoneId: String, val generatedAtMillis: Long, val reviewOnly: Boolean,
    val generationAlgorithmVersion: Int, val reviewAlgorithmVersion: Int,
    val completedAtMillis: Long?, val stamp: SyncStamp)
data class BackupJourneyItem(val childId: String, val localDate: String, val journeyType: String,
    val stepIndex: Int, val kind: String, val targetAyahs: List<AyahKey>, val status: String,
    val unavailableReason: String?, val contentId: String?, val completedAtMillis: Long?,
    val evidenceEventIds: List<String>, val stamp: SyncStamp)
data class BackupHabit(val childId: String, val id: String, val anchorType: String,
    val labelAr: String, val labelEn: String, val clockMinutes: Int?, val enabled: Boolean,
    val journeyType: String, val stamp: SyncStamp)
data class BackupCompanion(val childId: String, val mode: String, val ayahs: List<AyahKey>,
    val repeatCount: Int, val currentAyahIndex: Int, val currentRepeatIndex: Int, val stamp: SyncStamp)
/** Optional V2 records; their stamp is the sole transported updatedAt value. */
data class BackupChildSettings(val childId: String, val uiLanguageTag: String?, val avatarRef: String?,
    val stamp: SyncStamp)
data class BackupMemorizationPlan(val childId: String, val surah: Int, val startAyah: Int, val endAyah: Int,
    val memorizationDaysMask: Int, val reviewDaysMask: Int, val weeklyTargetAyahs: Int?,
    val planAlgorithmVersion: Int, val stamp: SyncStamp)
/** V1 ordinals 0..8 are wire identities. Append new kinds without reordering old entries. */
enum class SyncRecordKind {
    CHILD, PROGRESS, ATTEMPT, SESSION, UNLOCK, JOURNEY, JOURNEY_ITEM, HABIT, COMPANION,
    CHILD_SETTINGS, MEMORIZATION_PLAN,
}
data class SyncTombstone(val kind: SyncRecordKind, val childId: String, val recordKey: String,
    val stamp: SyncStamp)

/** Only family learning data. PIN, keys, tokens, recordings and source content cannot enter this schema. */
data class FamilySnapshot(val schemaVersion: Int = CURRENT_SCHEMA_VERSION, val familyId: String, val deviceId: String,
    val sequence: Long, val createdAtMillis: Long, val children: List<BackupChild>,
    val progress: List<BackupProgress>, val attempts: List<BackupAttempt>,
    val sessions: List<BackupSession>, val unlocks: List<BackupUnlock>,
    val tombstones: List<SyncTombstone> = emptyList(), val journeys: List<BackupJourney> = emptyList(),
    val journeyItems: List<BackupJourneyItem> = emptyList(), val habits: List<BackupHabit> = emptyList(),
    val companions: List<BackupCompanion> = emptyList(),
    val childSettings: List<BackupChildSettings> = emptyList(),
    val memorizationPlans: List<BackupMemorizationPlan> = emptyList()) {
    /** Run before exporting and before ANY database mutation. */
    fun validate(): FamilySnapshot = apply {
        require(schemaVersion in LEGACY_SCHEMA_VERSION..CURRENT_SCHEMA_VERSION) { "Unsupported family backup version." }
        if (schemaVersion == LEGACY_SCHEMA_VERSION) {
            require(childSettings.isEmpty() && memorizationPlans.isEmpty() &&
                tombstones.none { it.kind.ordinal >= LEGACY_SYNC_KIND_COUNT }) {
                "Version one cannot carry version two records or deletions."
            }
        }
        canonicalUuid(familyId); canonicalUuid(deviceId)
        require(sequence >= 0 && createdAtMillis >= 0)
        require(children.size <= MAX_CHILDREN)
        require(progress.size <= MAX_RECORDS && attempts.size <= MAX_RECORDS &&
            sessions.size <= MAX_CHILDREN && unlocks.size <= MAX_RECORDS && tombstones.size <= MAX_RECORDS &&
            journeys.size <= MAX_RECORDS && journeyItems.size <= MAX_RECORDS && habits.size <= MAX_RECORDS &&
            companions.size <= MAX_CHILDREN && childSettings.size <= MAX_CHILDREN &&
            memorizationPlans.size <= MAX_CHILDREN)
        val childIds = children.map { canonicalUuid(it.id) }
        require(childIds.distinct().size == childIds.size) { "Duplicate child UUID." }
        val owners = childIds.toSet()
        children.forEach {
            require(it.name.isNotBlank() && it.name.length <= 40 && !it.name.any(Char::isISOControl))
            AgeBand.valueOf(it.ageBand)
            require(it.createdAtMillis >= 0 && it.dailyAyahs in 1..10)
            require(it.stamp.updatedAtMillis >= it.createdAtMillis)
        }
        fun owner(id: String) { canonicalUuid(id); require(id in owners) { "Record has no owning child." } }
        fun time(value: Long?) { require(value == null || value >= 0) }
        val childrenById = children.associateBy { it.id }
        require(childSettings.map { it.childId }.distinct().size == childSettings.size)
        childSettings.forEach {
            owner(it.childId)
            require(it.stamp.updatedAtMillis >= childrenById.getValue(it.childId).createdAtMillis)
            it.domainSettings()
        }
        require(memorizationPlans.map { it.childId }.distinct().size == memorizationPlans.size)
        memorizationPlans.forEach {
            owner(it.childId)
            require(it.stamp.updatedAtMillis >= childrenById.getValue(it.childId).createdAtMillis)
            it.domainPlan()
        }
        require(progress.map { progressKey(it.childId, it.surah, it.ayah) }.distinct().size == progress.size)
        progress.forEach {
            owner(it.childId); AyahKey(it.surah, it.ayah); MemorizationStatus.valueOf(it.status)
            require(it.successfulRecallCount >= 0 && it.recentFailureCount >= 0)
            require(it.difficultyScore.isFinite() && it.difficultyScore >= 0)
            require(it.updatedAtMillis >= 0 && it.reviewAlgorithmVersion == 1)
            require(it.stamp.updatedAtMillis == it.updatedAtMillis) { "Progress revision time disagrees." }
            listOf(it.firstLearnedAtMillis, it.lastRecallAtMillis, it.lastReviewedAtMillis,
                it.nextReviewAtMillis).forEach(::time)
            require(it.lastRecallAtMillis == null || it.lastRecallAtMillis <= it.updatedAtMillis)
            require(it.lastReviewedAtMillis == null || it.lastReviewedAtMillis <= it.updatedAtMillis)
        }
        require(attempts.map { it.eventId }.distinct().size == attempts.size)
        attempts.forEach {
            owner(it.childId); AyahKey(it.surah, it.ayah)
            require(it.eventId.isNotBlank() && it.eventId.length <= 128 && !it.eventId.any(Char::isISOControl))
            require(it.occurredAtMillis >= 0)
        }
        val attemptsById = attempts.associateBy { it.eventId }
        // Conservative evidence bounds, not automatic replay awards. Merging concurrent event
        // logs must not sum snapshots or recalculate extra review credit without a due assessment.
        val historyByAyah = attempts.groupBy { progressKey(it.childId, it.surah, it.ayah) }
        progress.forEach { p ->
            val history = historyByAyah[progressKey(p.childId, p.surah, p.ayah)].orEmpty()
            val verified = history.filter { it.recalledWithoutText && it.connectedRecall && it.parentConfirmed }
            val failures = history.count { !it.recalledWithoutText || !it.connectedRecall }
            require(p.successfulRecallCount <= verified.size) { "Progress exceeds its verified recall evidence." }
            require(p.recentFailureCount <= failures && p.difficultyScore <= failures.toDouble())
            require(history.isNotEmpty() || (p.status == MemorizationStatus.NEW.name && p.successfulRecallCount == 0))
            fun evidenced(time: Long?, records: List<BackupAttempt>) =
                time == null || records.any { it.occurredAtMillis == time }
            require(evidenced(p.firstLearnedAtMillis, verified) && evidenced(p.lastRecallAtMillis, verified))
            require(evidenced(p.lastReviewedAtMillis, history.filter {
                (it.recalledWithoutText && it.connectedRecall && it.parentConfirmed) || !it.recalledWithoutText || !it.connectedRecall
            }))
            require(p.successfulRecallCount == 0 || (p.firstLearnedAtMillis != null && p.lastRecallAtMillis != null &&
                p.firstLearnedAtMillis <= p.lastRecallAtMillis))
            if (p.successfulRecallCount == 0) require(p.firstLearnedAtMillis == null && p.lastRecallAtMillis == null)
            when (MemorizationStatus.valueOf(p.status)) {
                MemorizationStatus.NEW, MemorizationStatus.LEARNING -> require(p.successfulRecallCount == 0)
                MemorizationStatus.MEMORIZED -> require(p.successfulRecallCount in 1..2)
                MemorizationStatus.STABLE -> require(p.successfulRecallCount in 3..5)
                MemorizationStatus.MASTERED -> require(p.successfulRecallCount >= 6)
                MemorizationStatus.NEEDS_REVIEW -> require(p.recentFailureCount >= 1)
            }
            require(history.isEmpty() || p.updatedAtMillis <= history.maxOf { it.occurredAtMillis })
        }
        require(sessions.map { it.childId }.distinct().size == sessions.size)
        sessions.forEach {
            owner(it.childId); AyahKey(it.surah, it.rangeStart); AyahKey(it.surah, it.rangeEnd)
            require(it.rangeEnd >= it.rangeStart && it.repeatIndex >= 0 && it.startedAtMillis >= 0)
            val step = QgmmStep.valueOf(it.step)
            require(it.completedAtMillis == null || it.completedAtMillis >= it.startedAtMillis)
            require(step != QgmmStep.CONNECT || it.recallSuccess)
            require(step != QgmmStep.VERIFY || (it.recallSuccess && it.linked && !it.textRevealed))
            require(!it.textRevealed || (!it.recallSuccess && !it.linked && !it.parentConfirmed))
            require(!it.parentConfirmed || step == QgmmStep.COMPLETE)
            require(step != QgmmStep.COMPLETE || (it.recallSuccess && it.linked &&
                it.parentConfirmed && !it.textRevealed && it.completedAtMillis != null))
            if (step == QgmmStep.COMPLETE) {
                require(it.rangeStart == it.rangeEnd) { "A completed session must credit one current ayah." }
                val eventId = "${it.childId}:${it.startedAtMillis}:${it.surah}:${it.rangeStart}:complete"
                val evidence = requireNotNull(attemptsById[eventId]) { "Completed session evidence is missing." }
                require(evidence.childId == it.childId && evidence.surah == it.surah && evidence.ayah == it.rangeStart &&
                    evidence.occurredAtMillis == it.completedAtMillis && evidence.recalledWithoutText &&
                    evidence.connectedRecall && evidence.parentConfirmed) { "Completed session evidence disagrees." }
            }
        }
        require(unlocks.map { "${it.childId}:${it.ruleId}" }.distinct().size == unlocks.size)
        val allowedRules = setOf("verified-ayahs-1", "verified-ayahs-3", "verified-ayahs-5",
            "verified-ayahs-10", "verified-ayahs-25")
        val earnedAyahCounts = if (unlocks.isEmpty()) emptyMap() else historicalEarnedAyahCounts(historyByAyah)
        unlocks.forEach {
            owner(it.childId); require(it.ruleId in allowedRules)
            require(it.eventId.isNotBlank() && it.eventId.length <= 128)
            val evidence = requireNotNull(attemptsById[it.eventId]) { "Garden unlock evidence is missing." }
            require(evidence.childId == it.childId) { "Garden unlock lacks an owned attempt." }
            // The repository can fill a missing, already-earned unlock on a later failed or
            // unconfirmed attempt. That trigger is not new credit; historical assessment below
            // must independently prove every required verified ayah.
            val threshold = it.ruleId.substringAfterLast('-').toInt()
            require(earnedAyahCounts.getOrDefault(it.childId, 0) >= threshold) {
                "Garden unlock exceeds historically earned recall evidence."
            }
        }
        val journeyMap = journeys.associateBy { journeyKey(it.childId, it.localDate, it.journeyType) }
        val itemsByJourney = journeyItems.groupBy { journeyKey(it.childId, it.localDate, it.journeyType) }
        require(journeyMap.size == journeys.size)
        require(journeyItems.map { "${journeyKey(it.childId, it.localDate, it.journeyType)}:${it.stepIndex}" }
            .distinct().size == journeyItems.size)
        journeyItems.forEach {
            owner(it.childId)
            require(journeyKey(it.childId, it.localDate, it.journeyType) in journeyMap)
            require(it.targetAyahs.size <= 20 && it.evidenceEventIds.size <= 20)
            require(it.contentId == null || it.contentId.length <= 160)
            require(it.evidenceEventIds.distinct().size == it.evidenceEventIds.size)
            it.evidenceEventIds.forEach { id ->
                val evidence = requireNotNull(attemptsById[id]) { "Journey evidence missing from backup." }
                require(evidence.childId == it.childId && evidence.parentConfirmed &&
                    evidence.recalledWithoutText && evidence.connectedRecall)
            }
            val kind = JourneyStepKind.valueOf(it.kind)
            if (it.status == JourneyItemStatus.COMPLETED.name && kind.requiresVerifiedRecall) {
                val journey = requireNotNull(journeyMap[journeyKey(it.childId, it.localDate, it.journeyType)])
                val evidence = it.evidenceEventIds.map { id -> requireNotNull(attemptsById[id]) }
                require(it.targetAyahs.isNotEmpty())
                require(it.targetAyahs.all { ayah -> evidence.any { attempt -> attempt.surah == ayah.surah && attempt.ayah == ayah.ayah } })
                require(evidence.all { attempt -> AyahKey(attempt.surah, attempt.ayah) in it.targetAyahs &&
                    attempt.occurredAtMillis >= journey.generatedAtMillis &&
                    attempt.occurredAtMillis <= requireNotNull(it.completedAtMillis) })
            } else require(it.evidenceEventIds.isEmpty()) { "Acknowledgement cannot manufacture recall evidence." }
            it.domainItem()
        }
        journeys.forEach {
            owner(it.childId); require(it.generatedAtMillis >= 0); ZoneId.of(it.zoneId)
            require(it.generationAlgorithmVersion == JourneyGenerator.ALGORITHM_VERSION &&
                it.reviewAlgorithmVersion == JourneyGenerator.REVIEW_ALGORITHM_VERSION)
            DailyJourney(JourneyKey(com.qurangarden.core.model.ChildId.parse(it.childId),
                LocalDate.parse(it.localDate), JourneyType.valueOf(it.journeyType)), it.zoneId,
                Instant.ofEpochMilli(it.generatedAtMillis), it.reviewOnly,
                itemsByJourney[journeyKey(it.childId, it.localDate, it.journeyType)].orEmpty()
                    .sortedBy { item -> item.stepIndex }.map { item -> item.domainItem() },
                it.generationAlgorithmVersion, it.reviewAlgorithmVersion, it.completedAtMillis?.let(Instant::ofEpochMilli))
        }
        require(habits.map { "${it.childId}:${it.id}" }.distinct().size == habits.size)
        habits.forEach {
            owner(it.childId); canonicalUuid(it.id); require(it.clockMinutes == null || it.clockMinutes in 0..1439)
            HabitAnchor(UUID.fromString(it.id), com.qurangarden.core.model.ChildId.parse(it.childId),
                HabitAnchorType.valueOf(it.anchorType), it.labelAr, it.labelEn,
                it.clockMinutes?.let { minutes -> LocalTime.of(minutes / 60, minutes % 60) }, it.enabled,
                JourneyType.valueOf(it.journeyType))
        }
        require(companions.map { it.childId }.distinct().size == companions.size)
        companions.forEach {
            owner(it.childId)
            CompanionState(CompanionSession(com.qurangarden.core.model.ChildId.parse(it.childId),
                CompanionMode.valueOf(it.mode), it.ayahs, it.repeatCount), it.currentAyahIndex, it.currentRepeatIndex)
        }
        require(tombstones.map { tombstoneKey(it) }.distinct().size == tombstones.size)
        tombstones.forEach {
            canonicalUuid(it.childId)
            require(it.recordKey.isNotBlank() && it.recordKey.length <= 180)
            if (it.kind in setOf(SyncRecordKind.CHILD, SyncRecordKind.SESSION, SyncRecordKind.COMPANION,
                    SyncRecordKind.CHILD_SETTINGS, SyncRecordKind.MEMORIZATION_PLAN)) {
                require(it.recordKey == it.childId)
            }
        }
        val dead = tombstones.filter { it.kind == SyncRecordKind.CHILD }.map { it.childId }.toSet()
        require(childIds.none { it in dead }) { "A deleted UUID cannot be resurrected." }
        require(allStamps().all { it.counter <= sequence }) { "Snapshot sequence precedes a record revision." }
    }

    /** The caller supplies its verified publisher catalog before atomic restoration. */
    fun validateCanonicalAyahs(catalog: QuranCatalog): FamilySnapshot = apply {
        validate()
        val references = progress.map { AyahKey(it.surah, it.ayah) } + attempts.map { AyahKey(it.surah, it.ayah) } +
            sessions.flatMap { listOf(AyahKey(it.surah, it.rangeStart), AyahKey(it.surah, it.rangeEnd)) } +
            journeyItems.flatMap { it.targetAyahs } + companions.flatMap { it.ayahs }
        require(references.all { catalog.verse(it) != null }) { "Backup references a nonexistent canonical ayah." }
        // Check source endpoints before any range iteration; an untrusted Int.MAX_VALUE
        // endpoint must not allocate a range while validating a portable file.
        memorizationPlans.forEach { it.domainPlan().validateCanonicalAyahs(catalog) }
    }

    fun allStamps(): List<SyncStamp> = children.map { it.stamp } + progress.map { it.stamp } +
        attempts.map { it.stamp } + sessions.map { it.stamp } + unlocks.map { it.stamp } + tombstones.map { it.stamp } +
        journeys.map { it.stamp } + journeyItems.map { it.stamp } + habits.map { it.stamp } + companions.map { it.stamp } +
        childSettings.map { it.stamp } + memorizationPlans.map { it.stamp }

    companion object {
        const val LEGACY_SCHEMA_VERSION = 1
        const val CURRENT_SCHEMA_VERSION = 2
        const val LEGACY_SYNC_KIND_COUNT = 9
        const val MAX_CHILDREN = 100
        const val MAX_RECORDS = 100_000
    }
}

private fun BackupChildSettings.domainSettings() = ChildSettings(ChildId.parse(childId),
    uiLanguageTag?.let { tag ->
        requireNotNull(AppLanguage.entries.firstOrNull { it.languageTag == tag }) { "Unsupported child language." }
    }, avatarRef, Instant.ofEpochMilli(stamp.updatedAtMillis))

private fun BackupMemorizationPlan.domainPlan() = MemorizationPlan(ChildId.parse(childId), surah,
    startAyah, endAyah, memorizationDaysMask, reviewDaysMask, weeklyTargetAyahs,
    Instant.ofEpochMilli(stamp.updatedAtMillis), planAlgorithmVersion)

/** Validation only: these historical assessments never become restored progress or new rewards. */
private fun historicalEarnedAyahCounts(historyByAyah: Map<String, List<BackupAttempt>>): Map<String, Int> {
    val earned = mutableMapOf<String, Int>()
    historyByAyah.values.forEach { history ->
        val ordered = history.sortedWith(compareBy<BackupAttempt> { it.occurredAtMillis }.thenBy { it.eventId })
        val first = ordered.first()
        val child = ChildId.parse(first.childId)
        val ayah = AyahKey(first.surah, first.ayah)
        var assessment = AyahProgress(child, ayah, MemorizationStatus.NEW,
            null, null, null, 0, 0, 0.0, null, Instant.ofEpochMilli(first.occurredAtMillis))
        ordered.forEach { attempt ->
            assessment = ReviewEngine.apply(assessment, RecallEvidence(attempt.eventId,
                ProgressKey(child, ayah), attempt.recalledWithoutText, attempt.connectedRecall,
                attempt.parentConfirmed, Instant.ofEpochMilli(attempt.occurredAtMillis))).progress
        }
        if (assessment.successfulRecallCount >= 3) earned[first.childId] = earned.getOrDefault(first.childId, 0) + 1
    }
    return earned
}

private fun BackupJourneyItem.domainItem() = JourneyItem(stepIndex, JourneyStepKind.valueOf(kind), targetAyahs,
    JourneyItemStatus.valueOf(status), unavailableReason?.let(JourneyUnavailableReason::valueOf), contentId,
    completedAtMillis?.let(Instant::ofEpochMilli), evidenceEventIds.toSet())

internal fun canonicalUuid(value: String): String = value.also {
    require(UUID.fromString(value).toString() == value) { "UUID must be canonical." }
}
fun progressKey(childId: String, surah: Int, ayah: Int) = "$childId:$surah:$ayah"
fun journeyKey(childId: String, localDate: String, journeyType: String) = "$childId:$localDate:$journeyType"
fun tombstoneKey(value: SyncTombstone) = "${value.kind.name}:${value.childId}:${value.recordKey}"

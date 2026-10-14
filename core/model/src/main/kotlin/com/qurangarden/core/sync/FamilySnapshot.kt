package com.qurangarden.core.sync

import com.qurangarden.core.learning.QgmmStep
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.learning.ReviewEngine
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.learning.EarnedStarGrant
import com.qurangarden.core.learning.ParentRewardDefinition
import com.qurangarden.core.learning.ParentRewardKind
import com.qurangarden.core.learning.ParentRewardRedemption
import com.qurangarden.core.learning.ParentRewardDecision
import com.qurangarden.core.learning.ParentRewardDecisionKind
import com.qurangarden.core.learning.ParentRewardWallet
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ChildSettings
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.model.ProgressKey
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.audio.ChildAudioReaderSelection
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
    val evidenceEventIds: List<String>, val stamp: SyncStamp,
    val passageRecallTargets: List<PassageRecallTarget> = emptyList())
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
/** V3 immutable passage evidence. This never creates individual-ayah mastery credit. */
data class BackupPassageAttempt(val eventId: String, val childId: String, val kind: String,
    val surah: Int, val startAyah: Int, val endAyah: Int, val anchorAyah: Int,
    val hiddenText: Boolean, val continuous: Boolean, val assisted: Boolean,
    val succeeded: Boolean, val parentConfirmed: Boolean, val occurredAtMillis: Long,
    val stamp: SyncStamp)
/** V4 transports existing reward ledger evidence; importing it never issues a star. */
data class BackupRewardDefinition(val id: String, val childId: String, val kind: String,
    val title: String, val costStars: Int, val active: Boolean, val stamp: SyncStamp)
data class BackupRewardGrant(val grantKey: String, val childId: String, val recallEventId: String,
    val surah: Int, val ayah: Int, val reviewAlgorithmVersion: Int, val creditedRecallCount: Int,
    val occurredAtMillis: Long, val stamp: SyncStamp)
data class BackupRewardRedemption(val id: String, val childId: String, val rewardId: String,
    val kind: String, val title: String, val costStars: Int, val grantKeys: List<String>,
    val requestedAtMillis: Long, val stamp: SyncStamp)
data class BackupRewardDecision(val id: String, val childId: String, val redemptionId: String,
    val kind: String, val occurredAtMillis: Long, val approvalId: String?, val stamp: SyncStamp)
data class BackupGardenCustomization(val childId: String, val selectedRuleId: String?, val stamp: SyncStamp)
/** V6 parent audio choice is independently stamped; older settings never imply a reset. */
data class BackupAudioReader(val childId: String, val readerRef: String, val stamp: SyncStamp)
/** V1 ordinals 0..8 are wire identities. Append new kinds without reordering old entries. */
enum class SyncRecordKind {
    CHILD, PROGRESS, ATTEMPT, SESSION, UNLOCK, JOURNEY, JOURNEY_ITEM, HABIT, COMPANION,
    CHILD_SETTINGS, MEMORIZATION_PLAN, PASSAGE_ATTEMPT, EXERCISE_ATTEMPT,
    REWARD_DEFINITION, REWARD_GRANT, REWARD_REDEMPTION, REWARD_DECISION, GARDEN_CUSTOMIZATION,
    CHILD_AUDIO_READER,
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
    val memorizationPlans: List<BackupMemorizationPlan> = emptyList(),
    val passageAttempts: List<BackupPassageAttempt> = emptyList(),
    val exerciseAttempts: List<BackupExerciseAttempt> = emptyList(),
    val rewardDefinitions: List<BackupRewardDefinition> = emptyList(),
    val rewardGrants: List<BackupRewardGrant> = emptyList(),
    val rewardRedemptions: List<BackupRewardRedemption> = emptyList(),
    val rewardDecisions: List<BackupRewardDecision> = emptyList(),
    val gardenCustomizations: List<BackupGardenCustomization> = emptyList(),
    val familyChallenges: FamilyChallengeLedger? = null,
    val audioReaders: List<BackupAudioReader> = emptyList()) {
    /** Run before exporting and before ANY database mutation. */
    fun validate(): FamilySnapshot = apply {
        require(schemaVersion in LEGACY_SCHEMA_VERSION..CURRENT_SCHEMA_VERSION) { "Unsupported family backup version." }
        if (schemaVersion == LEGACY_SCHEMA_VERSION) {
            require(childSettings.isEmpty() && memorizationPlans.isEmpty() &&
                tombstones.none { it.kind.ordinal >= LEGACY_SYNC_KIND_COUNT }) {
                "Version one cannot carry version two records or deletions."
            }
        }
        if (schemaVersion < PASSAGE_SCHEMA_VERSION) {
            require(passageAttempts.isEmpty() && exerciseAttempts.isEmpty() &&
                tombstones.none { it.kind in setOf(SyncRecordKind.PASSAGE_ATTEMPT, SyncRecordKind.EXERCISE_ATTEMPT) }) {
                "Earlier versions cannot carry passage or exercise records or deletions."
            }
        }
        if (schemaVersion < REWARD_SCHEMA_VERSION) {
            require(rewardDefinitions.isEmpty() && rewardGrants.isEmpty() && rewardRedemptions.isEmpty() &&
                rewardDecisions.isEmpty() && gardenCustomizations.isEmpty() &&
                journeyItems.all { it.passageRecallTargets.isEmpty() } &&
                tombstones.none { it.kind.ordinal >= PASSAGE_SYNC_KIND_COUNT }) {
                "Earlier versions cannot carry reward records, garden customization or their deletions."
            }
        }
        canonicalUuid(familyId); canonicalUuid(deviceId)
        require(schemaVersion >= CHALLENGE_SCHEMA_VERSION || familyChallenges == null) {
            "Earlier family snapshots cannot carry private challenges."
        }
        require(schemaVersion >= AUDIO_READER_SCHEMA_VERSION || (audioReaders.isEmpty() &&
            tombstones.none { it.kind == SyncRecordKind.CHILD_AUDIO_READER })) {
            "Earlier family snapshots cannot carry independent reader choices or deletions."
        }
        require(sequence in 0..MAX_PORTABLE_SEQUENCE && createdAtMillis >= 0) {
            "Family revision clock is invalid or exhausted."
        }
        require(children.size <= MAX_CHILDREN)
        require(progress.size <= MAX_RECORDS && attempts.size <= MAX_RECORDS &&
            sessions.size <= MAX_CHILDREN && unlocks.size <= MAX_RECORDS && tombstones.size <= MAX_RECORDS &&
            journeys.size <= MAX_RECORDS && journeyItems.size <= MAX_RECORDS && habits.size <= MAX_RECORDS &&
            companions.size <= MAX_CHILDREN && childSettings.size <= MAX_CHILDREN &&
            memorizationPlans.size <= MAX_CHILDREN && passageAttempts.size <= MAX_RECORDS &&
            exerciseAttempts.size <= MAX_EXERCISE_ATTEMPTS && rewardDefinitions.size <= MAX_RECORDS &&
            rewardGrants.size <= MAX_RECORDS && rewardRedemptions.size <= MAX_RECORDS &&
            rewardDecisions.size <= MAX_RECORDS && gardenCustomizations.size <= MAX_CHILDREN &&
            audioReaders.size <= MAX_CHILDREN)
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
        require(audioReaders.map { it.childId }.distinct().size == audioReaders.size) { "Duplicate child reader choice." }
        audioReaders.forEach {
            owner(it.childId)
            require(it.stamp.updatedAtMillis >= childrenById.getValue(it.childId).createdAtMillis)
            ChildAudioReaderSelection(ChildId.parse(it.childId), requireNotNull(AudioReader.fromRef(it.readerRef)) {
                "Unsupported parent audio reader choice."
            }, Instant.ofEpochMilli(it.stamp.updatedAtMillis))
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
        require(passageAttempts.map { it.eventId }.distinct().size == passageAttempts.size)
        require(passageAttempts.none { it.eventId in attemptsById }) { "Passage and single-ayah events cannot share an identifier." }
        passageAttempts.forEach {
            owner(it.childId)
            require(it.occurredAtMillis >= childrenById.getValue(it.childId).createdAtMillis)
            require(it.stamp.updatedAtMillis >= it.occurredAtMillis)
            it.domainEvidence()
        }
        val passagesById = passageAttempts.associateBy { it.eventId }
        require(exerciseAttempts.map { it.exerciseId }.distinct().size == exerciseAttempts.size)
        exerciseAttempts.forEach {
            owner(it.childId)
            require(it.occurredAtMillis >= childrenById.getValue(it.childId).createdAtMillis)
            it.validate()
        }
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
            require(it.targetAyahs.size <= if (schemaVersion >= REWARD_SCHEMA_VERSION) MAX_JOURNEY_AYAHS else 20)
            require(it.evidenceEventIds.size <= 20)
            require(it.contentId == null || it.contentId.length <= 160)
            require(it.evidenceEventIds.distinct().size == it.evidenceEventIds.size)
            it.evidenceEventIds.forEach { id ->
                val legacy = attemptsById[id]
                val passage = passagesById[id]
                require(legacy != null || passage != null) { "Journey evidence missing from backup." }
                if (legacy != null) require(legacy.childId == it.childId && legacy.parentConfirmed &&
                    legacy.recalledWithoutText && legacy.connectedRecall)
                if (passage != null) require(passage.childId == it.childId && passage.domainEvidence().verifiedSuccess)
            }
            val kind = JourneyStepKind.valueOf(it.kind)
            val owningJourney = journeyMap.getValue(journeyKey(it.childId, it.localDate, it.journeyType))
            validateJourneyPassageTargets(it, owningJourney)
            if (it.status == JourneyItemStatus.COMPLETED.name && kind.requiresVerifiedRecall) {
                val journey = owningJourney
                require(it.targetAyahs.isNotEmpty())
                if (journey.generationAlgorithmVersion >= 2 &&
                    kind in setOf(JourneyStepKind.LINK, JourneyStepKind.CONNECTED_RECITATION)) {
                    require(it.evidenceEventIds.isNotEmpty() && it.evidenceEventIds.all { id -> id in passagesById }) {
                        "Current passage journeys require typed passage proof, never legacy per-ayah booleans."
                    }
                }
                if (it.evidenceEventIds.any { id -> id in passagesById }) {
                    require(kind in setOf(JourneyStepKind.LINK, JourneyStepKind.CONNECTED_RECITATION))
                    require(it.evidenceEventIds.all { id -> id in passagesById }) { "Passage proof cannot mix with legacy per-ayah events." }
                    validatePassageJourney(it, journey, it.evidenceEventIds.map { id -> passagesById.getValue(id).domainEvidence() })
                } else {
                    // Already completed legacy journeys remain history. The current repository
                    // requires typed passage evidence for new LINK/CONNECTED completion.
                    val evidence = it.evidenceEventIds.map { id -> requireNotNull(attemptsById[id]) }
                    require(it.targetAyahs.all { ayah -> evidence.any { attempt -> attempt.surah == ayah.surah && attempt.ayah == ayah.ayah } })
                    require(evidence.all { attempt -> AyahKey(attempt.surah, attempt.ayah) in it.targetAyahs &&
                        attempt.occurredAtMillis >= journey.generatedAtMillis &&
                        attempt.occurredAtMillis <= requireNotNull(it.completedAtMillis) })
                }
            } else require(it.evidenceEventIds.isEmpty()) { "Acknowledgement cannot manufacture recall evidence." }
            it.domainItem()
        }
        journeys.forEach {
            owner(it.childId); require(it.generatedAtMillis >= 0); ZoneId.of(it.zoneId)
            require(it.generationAlgorithmVersion in 1..JourneyGenerator.ALGORITHM_VERSION &&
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
            require(it.recordKey.isNotBlank() && it.recordKey.length <=
                if (it.kind == SyncRecordKind.REWARD_GRANT) 184 else 180)
            if (it.kind in setOf(SyncRecordKind.ATTEMPT, SyncRecordKind.PASSAGE_ATTEMPT, SyncRecordKind.EXERCISE_ATTEMPT)) require(it.recordKey.length <= 128 &&
                it.recordKey.none(Char::isISOControl))
            if (it.kind in setOf(SyncRecordKind.CHILD, SyncRecordKind.SESSION, SyncRecordKind.COMPANION,
                    SyncRecordKind.CHILD_SETTINGS, SyncRecordKind.MEMORIZATION_PLAN, SyncRecordKind.GARDEN_CUSTOMIZATION,
                    SyncRecordKind.CHILD_AUDIO_READER)) {
                require(it.recordKey == it.childId)
            }
            if (it.kind in REWARD_UUID_KINDS) canonicalUuid(it.recordKey)
            if (it.kind == SyncRecordKind.REWARD_GRANT) validateRewardGrantKey(it.childId, it.recordKey)
        }
        validateRewardRecords(this)
        validateRewardIdentities(rewardDefinitions, rewardRedemptions, rewardDecisions, tombstones)
        validateLegacyEventIdentities(attempts, tombstones)
        validatePassageEventIdentities(attempts, passageAttempts, tombstones)
        validateExerciseEventIdentities(attempts, passageAttempts, exerciseAttempts, tombstones)
        val deletedAttemptIds = tombstones.filter { it.kind == SyncRecordKind.ATTEMPT }.map { it.recordKey }.toSet()
        require(attempts.none { it.eventId in deletedAttemptIds }) { "A deleted individual-ayah event cannot be resurrected." }
        val deletedPassageIds = tombstones.filter { it.kind == SyncRecordKind.PASSAGE_ATTEMPT }.map { it.recordKey }.toSet()
        require(passageAttempts.none { it.eventId in deletedPassageIds }) { "A deleted passage event cannot be resurrected." }
        val deletedExerciseIds = tombstones.filter { it.kind == SyncRecordKind.EXERCISE_ATTEMPT }.map { it.recordKey }.toSet()
        require(exerciseAttempts.none { it.exerciseId in deletedExerciseIds }) { "A deleted exercise event cannot be resurrected." }
        val dead = tombstones.filter { it.kind == SyncRecordKind.CHILD }.map { it.childId }.toSet()
        require(childIds.none { it in dead }) { "A deleted UUID cannot be resurrected." }
        familyChallenges?.let { ledger ->
            require(ledger.familyId.toString() == familyId && ledger.challenges.all { it.ownerParentId == ledger.familyId }) {
                "Private challenge consent belongs to another family authority."
            }
            require(ledger.deletedChildren.all { it.toString() in dead } &&
                ledger.invitations.all { it.childId.toString() in owners && it.childId.toString() !in dead }) {
                "Private challenge membership requires a current child profile; deleted aliases cannot return."
            }
            ledger.invitations.forEach { invite ->
                require(invite.consentAt.toEpochMilli() >= childrenById.getValue(invite.childId.toString()).createdAtMillis)
            }
            ledger.validateAgainst(FamilyChallengeEvidenceStore(attempts.map { RecallEvidence(it.eventId,
                ProgressKey(ChildId.parse(it.childId), AyahKey(it.surah, it.ayah)), it.recalledWithoutText,
                it.connectedRecall, it.parentConfirmed, Instant.ofEpochMilli(it.occurredAtMillis)) },
                passageAttempts.map { it.domainEvidence() }, rewardGrants.map { EarnedStarGrant(ChildId.parse(it.childId),
                    it.recallEventId, AyahKey(it.surah, it.ayah), it.reviewAlgorithmVersion,
                    Instant.ofEpochMilli(it.occurredAtMillis), it.creditedRecallCount) }))
        }
        require(allStamps().all { it.counter <= sequence }) { "Snapshot sequence precedes a record revision." }
    }

    /** The caller supplies its verified publisher catalog before atomic restoration. */
    fun validateCanonicalAyahs(catalog: QuranCatalog): FamilySnapshot = apply {
        validate()
        val references = progress.map { AyahKey(it.surah, it.ayah) } + attempts.map { AyahKey(it.surah, it.ayah) } +
            sessions.flatMap { listOf(AyahKey(it.surah, it.rangeStart), AyahKey(it.surah, it.rangeEnd)) } +
            journeyItems.flatMap { it.targetAyahs } + companions.flatMap { it.ayahs } +
            rewardGrants.map { AyahKey(it.surah, it.ayah) }
        require(references.all { catalog.verse(it) != null }) { "Backup references a nonexistent canonical ayah." }
        // Check source endpoints before any range iteration; an untrusted Int.MAX_VALUE
        // endpoint must not allocate a range while validating a portable file.
        memorizationPlans.forEach { it.domainPlan().validateCanonicalAyahs(catalog) }
        passageAttempts.forEach { it.domainEvidence().validateAgainst(catalog) }
        exerciseAttempts.forEach { it.validateAgainst(catalog) }
        journeyItems.flatMap { it.passageRecallTargets }.forEach { it.validateAgainst(catalog) }
        val passageById = passageAttempts.associateBy { it.eventId }
        val journeyByKey = journeys.associateBy { journeyKey(it.childId, it.localDate, it.journeyType) }
        journeyItems.filter { item -> item.evidenceEventIds.any { it in passageById } }.forEach { item ->
            val journey = journeyByKey.getValue(journeyKey(item.childId, item.localDate, item.journeyType))
            val requirements = item.passageRecallTargets.ifEmpty {
                PassageJourneyRequirements.targets(JourneyStepKind.valueOf(item.kind), item.targetAyahs, catalog)
            }
            val evidence = item.evidenceEventIds.map { passageById.getValue(it).domainEvidence() }
            val verified = PassageJourneyRequirements.verifiedEvidence(requirements, evidence, ChildId.parse(item.childId),
                Instant.ofEpochMilli(journey.generatedAtMillis), Instant.ofEpochMilli(requireNotNull(item.completedAtMillis)))
            require(requirements.isNotEmpty() && verified.map { it.eventId }.toSet() == item.evidenceEventIds.toSet())
            require(PassageJourneyRequirements.missingRequirements(requirements, evidence, ChildId.parse(item.childId),
                Instant.ofEpochMilli(journey.generatedAtMillis), Instant.ofEpochMilli(requireNotNull(item.completedAtMillis))).isEmpty())
        }
    }

    fun allStamps(): List<SyncStamp> = children.map { it.stamp } + progress.map { it.stamp } +
        attempts.map { it.stamp } + sessions.map { it.stamp } + unlocks.map { it.stamp } + tombstones.map { it.stamp } +
        journeys.map { it.stamp } + journeyItems.map { it.stamp } + habits.map { it.stamp } + companions.map { it.stamp } +
        childSettings.map { it.stamp } + memorizationPlans.map { it.stamp } + passageAttempts.map { it.stamp } +
        exerciseAttempts.map { it.stamp } + rewardDefinitions.map { it.stamp } + rewardGrants.map { it.stamp } +
        rewardRedemptions.map { it.stamp } + rewardDecisions.map { it.stamp } + gardenCustomizations.map { it.stamp } +
        audioReaders.map { it.stamp }

    companion object {
        const val LEGACY_SCHEMA_VERSION = 1
        const val SETTINGS_SCHEMA_VERSION = 2
        const val PASSAGE_SCHEMA_VERSION = 3
        const val REWARD_SCHEMA_VERSION = 4
        const val CHALLENGE_SCHEMA_VERSION = 5
        const val AUDIO_READER_SCHEMA_VERSION = 6
        const val CURRENT_SCHEMA_VERSION = AUDIO_READER_SCHEMA_VERSION
        const val LEGACY_SYNC_KIND_COUNT = 9
        const val SETTINGS_SYNC_KIND_COUNT = 11
        const val PASSAGE_SYNC_KIND_COUNT = 13
        const val REWARD_SYNC_KIND_COUNT = 18
        const val MAX_CHILDREN = 100
        const val MAX_RECORDS = 100_000
        const val MAX_EXERCISE_ATTEMPTS = 10_000
        const val MAX_JOURNEY_AYAHS = PassageRecallTarget.MAX_PASSAGE_AYAH_COUNT
        /** Leave integer headroom; SQL also stops local writes at this bound before incrementing. */
        const val MAX_MUTATION_SEQUENCE = Long.MAX_VALUE - MAX_RECORDS
        /** Imported clocks leave at least one bounded batch of local mutations before SQL's stop. */
        const val MAX_PORTABLE_SEQUENCE = MAX_MUTATION_SEQUENCE - MAX_RECORDS
    }
}

internal val REWARD_UUID_KINDS = setOf(SyncRecordKind.REWARD_DEFINITION,
    SyncRecordKind.REWARD_REDEMPTION, SyncRecordKind.REWARD_DECISION)
internal val PERMANENT_REWARD_DELETION_KINDS = setOf(SyncRecordKind.REWARD_DEFINITION, SyncRecordKind.REWARD_GRANT,
    SyncRecordKind.REWARD_REDEMPTION, SyncRecordKind.REWARD_DECISION)

/** Request snapshots retain the definition's UUID reservation even after its editable row is erased. */
internal fun validateRewardIdentities(definitions: List<BackupRewardDefinition>,
    redemptions: List<BackupRewardRedemption>, decisions: List<BackupRewardDecision>,
    tombstones: List<SyncTombstone>) {
    val identities = definitions.map { Triple(it.id, it.childId, SyncRecordKind.REWARD_DEFINITION) } +
        redemptions.flatMap { listOf(Triple(it.id, it.childId, SyncRecordKind.REWARD_REDEMPTION),
            Triple(it.rewardId, it.childId, SyncRecordKind.REWARD_DEFINITION)) } +
        decisions.map { Triple(it.id, it.childId, SyncRecordKind.REWARD_DECISION) } +
        tombstones.filter { it.kind in REWARD_UUID_KINDS }.map { Triple(it.recordKey, it.childId, it.kind) }
    identities.forEach { canonicalUuid(it.first); canonicalUuid(it.second) }
    identities.groupBy { it.first }.values.forEach { rows ->
        require(rows.map { it.second to it.third }.distinct().size == 1) {
            "A reward UUID cannot change owning child or ledger kind, including after deletion."
        }
    }
}

internal fun validateRewardGrantKey(childId: String, key: String) {
    canonicalUuid(childId)
    val prefix = "$childId:credited-recall:"
    require(key.startsWith(prefix) && key.length <= 184)
    val eventId = key.substring(prefix.length)
    require(eventId.isNotBlank() && eventId.length <= 128 && eventId.none(Char::isISOControl))
}

private fun validateRewardTitleBytes(title: String) {
    val bytes = title.toByteArray(Charsets.UTF_8)
    require(bytes.size <= 320 && bytes.toString(Charsets.UTF_8) == title) {
        "Reward title must be bounded, valid UTF-8."
    }
}

private fun validateRewardRecords(snapshot: FamilySnapshot) {
    val children = snapshot.children.associateBy { it.id }
    fun owner(childId: String) {
        canonicalUuid(childId)
        require(childId in children) { "Reward record has no owning child." }
    }
    fun atOrAfterCreation(childId: String, time: Long) {
        require(time >= children.getValue(childId).createdAtMillis)
    }
    fun unique(keys: List<String>) { require(keys.distinct().size == keys.size) { "Duplicate reward ledger identity." } }
    unique(snapshot.rewardDefinitions.map { it.id }); unique(snapshot.rewardGrants.map { it.grantKey })
    unique(snapshot.rewardRedemptions.map { it.id }); unique(snapshot.rewardDecisions.map { it.id })
    unique(snapshot.gardenCustomizations.map { it.childId })
    require(snapshot.rewardRedemptions.sumOf { it.grantKeys.size.toLong() } <= FamilySnapshot.MAX_RECORDS)
    val attempts = snapshot.attempts.associateBy { it.eventId }
    val progress = snapshot.progress.associateBy { progressKey(it.childId, it.surah, it.ayah) }
    snapshot.rewardDefinitions.forEach {
        owner(it.childId); canonicalUuid(it.id); validateRewardTitleBytes(it.title)
        atOrAfterCreation(it.childId, it.stamp.updatedAtMillis)
        ParentRewardDefinition(UUID.fromString(it.id), ChildId.parse(it.childId), ParentRewardKind.valueOf(it.kind),
            it.title, it.costStars, it.active, Instant.ofEpochMilli(it.stamp.updatedAtMillis))
    }
    val grants = snapshot.rewardGrants.map {
        owner(it.childId); validateRewardGrantKey(it.childId, it.grantKey)
        val grant = EarnedStarGrant(ChildId.parse(it.childId), it.recallEventId, AyahKey(it.surah, it.ayah),
            it.reviewAlgorithmVersion, Instant.ofEpochMilli(it.occurredAtMillis), it.creditedRecallCount)
        require(it.grantKey == grant.key && it.reviewAlgorithmVersion == ReviewEngine.ALGORITHM_VERSION)
        require(it.stamp.updatedAtMillis >= it.occurredAtMillis)
        val attempt = requireNotNull(attempts[it.recallEventId]) { "Earned star needs its actual recall evidence." }
        require(attempt.childId == it.childId && attempt.surah == it.surah && attempt.ayah == it.ayah &&
            attempt.occurredAtMillis == it.occurredAtMillis && attempt.recalledWithoutText &&
            attempt.connectedRecall && attempt.parentConfirmed) { "Earned star disagrees with its owning verified recall." }
        val credited = requireNotNull(progress[progressKey(it.childId, it.surah, it.ayah)]) {
            "Earned star needs its stored credited progress."
        }
        require(credited.reviewAlgorithmVersion == it.reviewAlgorithmVersion &&
            it.creditedRecallCount <= credited.successfulRecallCount && it.occurredAtMillis <= credited.updatedAtMillis)
        grant
    }
    val requests = snapshot.rewardRedemptions.map {
        owner(it.childId); canonicalUuid(it.id); canonicalUuid(it.rewardId); validateRewardTitleBytes(it.title)
        require(it.grantKeys.size == it.costStars && it.grantKeys.distinct().size == it.grantKeys.size)
        it.grantKeys.forEach { key -> validateRewardGrantKey(it.childId, key) }
        atOrAfterCreation(it.childId, it.requestedAtMillis)
        require(it.stamp.updatedAtMillis >= it.requestedAtMillis)
        ParentRewardRedemption(UUID.fromString(it.id), ChildId.parse(it.childId), UUID.fromString(it.rewardId),
            ParentRewardKind.valueOf(it.kind), it.title, it.costStars, it.grantKeys.toSet(),
            Instant.ofEpochMilli(it.requestedAtMillis))
    }
    val decisions = snapshot.rewardDecisions.map {
        owner(it.childId); canonicalUuid(it.id); canonicalUuid(it.redemptionId); it.approvalId?.let(::canonicalUuid)
        atOrAfterCreation(it.childId, it.occurredAtMillis)
        require(it.stamp.updatedAtMillis >= it.occurredAtMillis)
        ParentRewardDecision(UUID.fromString(it.id), ChildId.parse(it.childId), UUID.fromString(it.redemptionId),
            ParentRewardDecisionKind.valueOf(it.kind), Instant.ofEpochMilli(it.occurredAtMillis),
            it.approvalId?.let(UUID::fromString))
    }
    // Wallet validation accepts concurrent holds, not manufactured delivery or negative balances.
    // It checks exact owned keys, distinct logical credit slots, chronology and explicit approval.
    val grantsByChild = grants.groupBy { it.childId }
    val requestsByChild = requests.groupBy { it.childId }
    val decisionsByChild = decisions.groupBy { it.childId }
    (grantsByChild.keys + requestsByChild.keys + decisionsByChild.keys).forEach { child ->
        ParentRewardWallet(child, grantsByChild[child].orEmpty(), requestsByChild[child].orEmpty(),
            decisionsByChild[child].orEmpty())
    }
    val unlocks = snapshot.unlocks.groupBy { it.childId }
    val allowedRules = setOf("verified-ayahs-1", "verified-ayahs-3", "verified-ayahs-5",
        "verified-ayahs-10", "verified-ayahs-25")
    snapshot.gardenCustomizations.forEach {
        owner(it.childId); atOrAfterCreation(it.childId, it.stamp.updatedAtMillis)
        require(it.selectedRuleId == null || (it.selectedRuleId in allowedRules &&
            unlocks[it.childId].orEmpty().any { unlock -> unlock.ruleId == it.selectedRuleId })) {
            "Garden customization requires an actually earned owning-child decoration."
        }
    }
    val erased = snapshot.tombstones.filter { it.kind in PERMANENT_REWARD_DELETION_KINDS }
        .map { it.kind to it.recordKey }.toSet()
    require(snapshot.rewardDefinitions.none { (SyncRecordKind.REWARD_DEFINITION to it.id) in erased } &&
        snapshot.rewardGrants.none { (SyncRecordKind.REWARD_GRANT to it.grantKey) in erased } &&
        snapshot.rewardRedemptions.none { (SyncRecordKind.REWARD_REDEMPTION to it.id) in erased } &&
        snapshot.rewardDecisions.none { (SyncRecordKind.REWARD_DECISION to it.id) in erased }) {
        "Deleted reward identities cannot be resurrected; archive definitions to retain editable records."
    }
}

/** Existing individual-ayah IDs retain their owner even after their payload is erased. */
internal fun validateLegacyEventIdentities(attempts: List<BackupAttempt>, tombstones: List<SyncTombstone>) {
    val owners = attempts.map { it.eventId to it.childId } + tombstones
        .filter { it.kind == SyncRecordKind.ATTEMPT }.map { it.recordKey to it.childId }
    owners.groupBy({ it.first }, { it.second }).values.forEach {
        require(it.distinct().size == 1) { "An individual-ayah event identity cannot change its owning child." }
    }
}

/** Practice event identities remain reserved after deletion, across all evidence kinds. */
internal fun validateExerciseEventIdentities(attempts: List<BackupAttempt>, passages: List<BackupPassageAttempt>,
    exercises: List<BackupExerciseAttempt>, tombstones: List<SyncTombstone>) {
    val exerciseOwners = exercises.map { it.exerciseId to it.childId } + tombstones
        .filter { it.kind == SyncRecordKind.EXERCISE_ATTEMPT }.map { it.recordKey to it.childId }
    val otherIds = attempts.map { it.eventId }.toSet() + passages.map { it.eventId } + tombstones
        .filter { it.kind in setOf(SyncRecordKind.ATTEMPT, SyncRecordKind.PASSAGE_ATTEMPT) }.map { it.recordKey }
    require(exerciseOwners.none { it.first in otherIds }) { "Exercise identity cannot be reused for another evidence kind." }
    exerciseOwners.groupBy({ it.first }, { it.second }).values.forEach { owners ->
        require(owners.distinct().size == 1) { "Exercise identity cannot change its owning child." }
    }
}

internal fun BackupPassageAttempt.domainEvidence() = PassageRecallEvidence(eventId, ChildId.parse(childId),
    PassageRecallTarget(PassageRecallKind.valueOf(kind), surah, startAyah, endAyah, anchorAyah),
    hiddenText, continuous, assisted, succeeded, parentConfirmed, Instant.ofEpochMilli(occurredAtMillis))

/** Deleting a row does not free its event identity for another child or evidence kind. */
internal fun validatePassageEventIdentities(attempts: List<BackupAttempt>, passages: List<BackupPassageAttempt>,
    tombstones: List<SyncTombstone>) {
    val passageOwners = passages.map { it.eventId to it.childId } + tombstones
        .filter { it.kind == SyncRecordKind.PASSAGE_ATTEMPT }.map { it.recordKey to it.childId }
    val legacyIds = attempts.map { it.eventId }.toSet() + tombstones
        .filter { it.kind == SyncRecordKind.ATTEMPT }.map { it.recordKey }
    require(passageOwners.none { it.first in legacyIds }) { "Passage and single-ayah events cannot reuse a deleted event identity." }
    passageOwners.groupBy({ it.first }, { it.second }).values.forEach { owners ->
        require(owners.distinct().size == 1) { "A passage event identity cannot change its owning child." }
    }
}

private fun validatePassageJourney(item: BackupJourneyItem, journey: BackupJourney,
    evidence: List<PassageRecallEvidence>) {
    val kind = JourneyStepKind.valueOf(item.kind)
    val generated = Instant.ofEpochMilli(journey.generatedAtMillis)
    val completed = Instant.ofEpochMilli(requireNotNull(item.completedAtMillis))
    if (item.passageRecallTargets.isNotEmpty()) {
        require(evidence.all { it.childId == ChildId.parse(item.childId) && it.verifiedSuccess &&
            it.occurredAt >= generated && it.occurredAt <= completed &&
            item.passageRecallTargets.any { required -> PassageJourneyRequirements.isSatisfied(required, it) }
        }) { "Exact care requirements need fresh owned typed proof of the full planned direction and range." }
        require(PassageJourneyRequirements.missingRequirements(item.passageRecallTargets, evidence,
            ChildId.parse(item.childId), generated, completed).isEmpty()) {
            "Exact passage care requirements are incomplete."
        }
        return
    }
    require(evidence.all { it.childId == ChildId.parse(item.childId) && it.verifiedSuccess &&
        it.occurredAt >= generated && it.occurredAt <= completed &&
        if (kind == JourneyStepKind.CONNECTED_RECITATION) {
            it.target.kind == PassageRecallKind.CONTINUOUS && it.target.ayahs.any { key -> key in item.targetAyahs }
        } else {
            it.target.kind in setOf(PassageRecallKind.PREVIOUS_TO_CURRENT, PassageRecallKind.CURRENT_TO_NEXT) &&
                AyahKey(it.target.surah, it.target.anchorAyah) in item.targetAyahs
        }
    }) { "Passage journey evidence is stale, unowned or irrelevant." }
    require(PassageJourneyRequirements.hasVerifiedCoverage(kind, item.targetAyahs, evidence,
        ChildId.parse(item.childId), generated, completed)) { "Passage journey evidence is incomplete." }
}

private fun validateJourneyPassageTargets(item: BackupJourneyItem, journey: BackupJourney) {
    require(item.passageRecallTargets.size <= 20 &&
        item.passageRecallTargets.distinct().size == item.passageRecallTargets.size)
    if (journey.generationAlgorithmVersion == 1) require(item.passageRecallTargets.isEmpty()) {
        "Historical generation-one journeys cannot be reclassified as exact passage care."
    }
    if (item.passageRecallTargets.isEmpty()) return
    val kind = JourneyStepKind.valueOf(item.kind)
    require(kind in setOf(JourneyStepKind.LINK, JourneyStepKind.CONNECTED_RECITATION))
    require(item.passageRecallTargets.all {
        if (kind == JourneyStepKind.CONNECTED_RECITATION) it.kind == PassageRecallKind.CONTINUOUS
        else it.kind != PassageRecallKind.CONTINUOUS
    }) { "Passage care metadata disagrees with its journey kind." }
    require(item.passageRecallTargets.flatMap { it.ayahs }.distinct() == item.targetAyahs) {
        "Passage care must retain its exact full ordered range, not a partial target subset."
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
    completedAtMillis?.let(Instant::ofEpochMilli), evidenceEventIds.toSet(), passageRecallTargets)

internal fun canonicalUuid(value: String): String = value.also {
    require(UUID.fromString(value).toString() == value) { "UUID must be canonical." }
}
fun progressKey(childId: String, surah: Int, ayah: Int) = "$childId:$surah:$ayah"
fun journeyKey(childId: String, localDate: String, journeyType: String) = "$childId:$localDate:$journeyType"
fun tombstoneKey(value: SyncTombstone) = "${value.kind.name}:${value.childId}:${value.recordKey}"

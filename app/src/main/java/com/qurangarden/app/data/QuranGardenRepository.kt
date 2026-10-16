package com.qurangarden.app.data

import androidx.room.withTransaction
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ChildSettings
import com.qurangarden.core.learning.GardenAchievements
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.model.ProgressKey
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.learning.ReviewEngine
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.SyncRecordKind
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** The caller supplies its live authorization guard, checked inside atomic mutations. */
class QuranGardenRepository(private val database: QuranGardenDatabase,
    private val automaticChallengeRecordBudget: Int = com.qurangarden.core.journey.FamilyChallenges.MAX_RECORDS) : AutoCloseable {
    private val dao = database.dao()
    private val profilePlanDao = database.childProfilePlanDao()
    private val childMutation = Mutex()
    private val mutableChildren = MutableStateFlow<List<ChildRecord>>(emptyList())
    val children: StateFlow<List<ChildRecord>> = mutableChildren.asStateFlow()

    suspend fun listChildren(): List<ChildRecord> = withContext(Dispatchers.IO) {
        childMutation.withLock { refreshChildren() }
    }

    suspend fun createChild(name: String, ageBand: AgeBand, dailyAyahs: Int = 3,
        commitGuard: () -> Unit = {}): ChildRecord =
        withContext(Dispatchers.IO) {
            val child = ChildRecord(UUID.randomUUID().toString(), validatedAlias(name), ageBand,
                System.currentTimeMillis(), dailyAyahs)
            childMutation.withLock {
                database.withTransaction {
                    checkMutation(commitGuard)
                    dao.insertChild(child.toEntity())
                    checkMutation(commitGuard)
                }
                refreshChildren()
            }
            child
        }

    /** A new draft UUID and its optional configuration commit once under one live parent grant. */
    suspend fun createChildProfileAndPlan(
        childId: String,
        name: String,
        ageBand: AgeBand,
        dailyAyahs: Int,
        settings: ChildSettings?,
        plan: MemorizationPlan?,
        catalog: QuranCatalog?,
        commitGuard: () -> Unit,
    ): ChildConfiguration = withContext(Dispatchers.IO) {
        val owner = ChildId.parse(childId)
        require(owner.toString() == childId) { "New child IDs must use their canonical lowercase UUID." }
        val alias = validatedAlias(name)
        require(dailyAyahs in 1..10) { "Daily quantity must be 1 to 10 ayahs." }
        require(settings == null || settings.childId == owner) { "Settings belong to another child." }
        require(plan == null || plan.childId == owner) { "Plan belongs to another child." }
        if (plan != null) plan.validateCanonicalAyahs(requireNotNull(catalog) {
            "Verified Quran source is required for a memorization plan."
        })
        childMutation.withLock {
            val result = database.withTransaction {
                checkMutation(commitGuard)
                check(dao.getChild(childId) == null &&
                    profilePlanDao.revisionTimestamp(SyncRecordKind.CHILD.name, childId) == null) {
                    "A child UUID cannot be used more than once."
                }
                // Creation time is storage evidence, never the time or stamp of a UI draft.
                val child = ChildRecord(childId, alias, ageBand, System.currentTimeMillis(), dailyAyahs)
                dao.insertChild(child.toEntity())
                saveSettingsInside(childId, child.createdAtMillis, settings)
                saveMemorizationPlanInside(childId, child.createdAtMillis, plan)
                checkMutation(commitGuard)
                checkNotNull(configurationInside(childId))
            }
            refreshChildren()
            result
        }
    }

    suspend fun getChild(childId: String): ChildRecord? = withContext(Dispatchers.IO) {
        validateChildId(childId)
        dao.getChild(childId)?.toRecord()
    }

    /** A coherent child-scoped read does not seed preferences or replace legacy fallback. */
    suspend fun getChildConfiguration(childId: String): ChildConfiguration? = withContext(Dispatchers.IO) {
        validateChildId(childId)
        database.withTransaction { configurationInside(childId) }
    }

    /** Metadata, quantity and optional preferences commit together under the caller's live grant. */
    suspend fun saveChildProfileAndPlan(
        childId: String,
        name: String,
        ageBand: AgeBand,
        dailyAyahs: Int,
        settings: ChildSettings?,
        plan: MemorizationPlan?,
        catalog: QuranCatalog?,
        commitGuard: () -> Unit,
    ): ChildConfiguration = withContext(Dispatchers.IO) {
        val child = ChildId.parse(childId)
        val alias = validatedAlias(name)
        require(dailyAyahs in 1..10) { "Daily quantity must be 1 to 10 ayahs." }
        require(settings == null || settings.childId == child) { "Settings belong to another child." }
        require(plan == null || plan.childId == child) { "Plan belongs to another child." }
        if (plan != null) plan.validateCanonicalAyahs(requireNotNull(catalog) {
            "Verified Quran source is required for a memorization plan."
        })
        childMutation.withLock {
            val result = database.withTransaction {
                checkMutation(commitGuard)
                val existing = checkNotNull(dao.getChild(childId)) { "Child no longer exists." }
                if (existing.name != alias || existing.ageBand != ageBand.name || existing.dailyAyahs != dailyAyahs) {
                    existing.updatedAtMillis = nextProfileTimestamp(childId, SyncRecordKind.CHILD,
                        existing.updatedAtMillis, existing.createdAtMillis)
                    existing.name = alias; existing.ageBand = ageBand.name; existing.dailyAyahs = dailyAyahs
                    dao.upsertChild(existing)
                }
                saveSettingsInside(childId, existing.createdAtMillis, settings)
                saveMemorizationPlanInside(childId, existing.createdAtMillis, plan)
                checkMutation(commitGuard)
                checkNotNull(configurationInside(childId))
            }
            refreshChildren()
            result
        }
    }

    /** Edit only metadata: Room @Upsert updates this existing parent row without FK cascades. */
    suspend fun updateChildProfile(childId: String, name: String, ageBand: AgeBand,
        commitGuard: () -> Unit = {}): ChildRecord = withContext(Dispatchers.IO) {
        validateChildId(childId)
        val alias = validatedAlias(name)
        childMutation.withLock {
            val edited = database.withTransaction {
                checkMutation(commitGuard)
                val existing = checkNotNull(dao.getChild(childId)) { "Child no longer exists." }
                if (existing.name != alias || existing.ageBand != ageBand.name) {
                    val priorUpdate = maxOf(existing.createdAtMillis, existing.updatedAtMillis)
                    existing.name = alias
                    existing.ageBand = ageBand.name
                    existing.updatedAtMillis = maxOf(System.currentTimeMillis(), Math.addExact(priorUpdate, 1L))
                    dao.upsertChild(existing)
                }
                checkMutation(commitGuard)
                existing.toRecord()
            }
            refreshChildren()
            edited
        }
    }

    suspend fun savePlan(childId: String, dailyAyahs: Int,
        commitGuard: () -> Unit = {}) = withContext(Dispatchers.IO) {
        validateChildId(childId)
        require(dailyAyahs in 1..10) { "Daily quantity must be 1 to 10 ayahs." }
        childMutation.withLock {
            database.withTransaction {
                checkMutation(commitGuard)
                val existing = checkNotNull(dao.getChild(childId)) { "Child no longer exists." }
                if (existing.dailyAyahs != dailyAyahs) {
                    existing.updatedAtMillis = nextProfileTimestamp(childId, SyncRecordKind.CHILD,
                        existing.updatedAtMillis, existing.createdAtMillis)
                    existing.dailyAyahs = dailyAyahs
                    dao.upsertChild(existing)
                }
                checkMutation(commitGuard)
            }
            refreshChildren()
        }
        Unit
    }

    /** Room cascades this child's owned learning, settings and plan rows. */
    suspend fun deleteChild(childId: String, commitGuard: () -> Unit = {}) = withContext(Dispatchers.IO) {
        validateChildId(childId)
        childMutation.withLock {
            database.withTransaction {
                checkMutation(commitGuard)
                FamilyChallengeRepository(database, database.familyChallengeDao()).purgeDeletedChildInside(childId)
                dao.deleteChild(childId)
                checkMutation(commitGuard)
            }
            refreshChildren()
        }
        Unit
    }

    suspend fun getProgress(childId: String): List<AyahProgress> = withContext(Dispatchers.IO) {
        validateChildId(childId)
        dao.listProgress(childId).map { it.toRecord() }
    }

    suspend fun getProgress(childId: String, surah: Int, ayah: Int): AyahProgress? =
        withContext(Dispatchers.IO) {
            validateChildId(childId)
            AyahKey(surah, ayah)
            dao.getProgress(childId, surah, ayah)?.toRecord()
        }

    /** Evidence, progress and unlocks commit together, including durable duplicate detection. */
    suspend fun recordRecall(evidence: RecallEvidence): RecallCommit = withContext(Dispatchers.IO) {
        require(evidence.eventId.length <= 128) { "Event identifier is too long." }
        database.withTransaction { recordRecallInTransaction(evidence) }
    }

    /** Caller requires fresh parent verification; session completion and credit are atomic. */
    suspend fun completeSession(childId: String, startedAtMillis: Long,
        completedAtMillis: Long, commitGuard: () -> Unit = {}): RecallCommit = withContext(Dispatchers.IO) {
        validateChildId(childId)
        database.withTransaction {
            checkMutation(commitGuard)
            val current = checkNotNull(dao.getSession(childId)) { "Session no longer exists." }.toRecord()
            require(current.startedAtMillis == startedAtMillis) { "Session identity has changed." }
            require(current.rangeStart == current.rangeEnd) { "Completion credits one current ayah." }
            val complete = if (current.step == "COMPLETE") current else {
                check(current.step == "VERIFY" && current.recallSuccess && current.linked && !current.textRevealed) {
                    "Recall and linking must precede parent verification."
                }
                require(completedAtMillis >= startedAtMillis) { "Completion cannot precede the session." }
                current.copy(step = "COMPLETE", parentConfirmed = true,
                    completedAtMillis = completedAtMillis)
            }
            val evidence = RecallEvidence(
                eventId = "$childId:$startedAtMillis:${current.surah}:${current.rangeStart}:complete",
                key = ProgressKey(ChildId.parse(childId), AyahKey(current.surah, current.rangeStart)),
                recalledWithoutText = true, connectedRecall = true, parentConfirmed = true,
                occurredAt = Instant.ofEpochMilli(checkNotNull(complete.completedAtMillis)),
            )
            val committed = recordRecallInTransaction(evidence)
            dao.upsertSession(complete.toEntity())
            checkMutation(commitGuard)
            committed
        }
    }

    /** A retry cannot commit failure without also advancing its durable attempt identity. */
    suspend fun recordSessionFailure(childId: String, startedAtMillis: Long,
        repeatIndex: Int, failedAtMillis: Long): RecallCommit = withContext(Dispatchers.IO) {
        validateChildId(childId)
        database.withTransaction {
            val current = checkNotNull(dao.getSession(childId)) { "Session no longer exists." }.toRecord()
            require(current.startedAtMillis == startedAtMillis && current.repeatIndex == repeatIndex) {
                "Session attempt identity has changed."
            }
            require(current.rangeStart == current.rangeEnd)
            check(current.step == "RECALL" || current.step == "CONNECT") { "No active recall to retry." }
            require(repeatIndex < Int.MAX_VALUE && failedAtMillis >= startedAtMillis)
            val evidence = RecallEvidence(
                eventId = "$childId:$startedAtMillis:${current.surah}:${current.rangeStart}:failure:$repeatIndex",
                key = ProgressKey(ChildId.parse(childId), AyahKey(current.surah, current.rangeStart)),
                recalledWithoutText = current.recallSuccess && !current.textRevealed,
                connectedRecall = false, parentConfirmed = false,
                occurredAt = Instant.ofEpochMilli(failedAtMillis),
            )
            val committed = recordRecallInTransaction(evidence)
            dao.upsertSession(current.copy(step = "RECALL", recallSuccess = false, linked = false,
                parentConfirmed = false, repeatIndex = repeatIndex + 1, textRevealed = false).toEntity())
            committed
        }
    }

    suspend fun getSession(childId: String): SessionRecord? = withContext(Dispatchers.IO) {
        validateChildId(childId)
        dao.getSession(childId)?.toRecord()
    }

    suspend fun saveSession(childId: String, session: SessionRecord) = withContext(Dispatchers.IO) {
        validateChildId(childId)
        require(session.childId == childId) { "Session belongs to another child." }
        database.withTransaction {
            check(dao.getChild(childId) != null) { "Child no longer exists." }
            dao.upsertSession(session.toEntity())
        }
    }

    suspend fun deleteSession(childId: String) = withContext(Dispatchers.IO) {
        validateChildId(childId)
        dao.deleteSession(childId)
    }

    suspend fun unlocks(childId: String): List<String> = withContext(Dispatchers.IO) {
        validateChildId(childId)
        dao.listUnlocks(childId).map { it.ruleId }
    }

    override fun close() = Unit // Database lifetime belongs to the AndroidViewModel/caller.

    private fun refreshChildren(): List<ChildRecord> = dao.listChildren().map { it.toRecord() }
        .also { mutableChildren.value = it }

    private fun validateChildId(childId: String) { ChildId.parse(childId) }

    /** Keep locally persisted aliases compatible with the portable family backup contract. */
    private fun validatedAlias(name: String): String = name.trim().also { alias ->
        require(alias.isNotBlank() && alias.length <= 40 && !alias.any(Char::isISOControl)) {
            "Alias must be 1 to 40 characters without control characters."
        }
    }

    private suspend fun checkMutation(commitGuard: () -> Unit) {
        coroutineContext.ensureActive()
        commitGuard()
        coroutineContext.ensureActive()
    }

    private fun configurationInside(childId: String): ChildConfiguration? = dao.getChild(childId)?.let {
        ChildConfiguration(it.toRecord(), profilePlanDao.getSettings(childId)?.toSettings(),
            profilePlanDao.getPlan(childId)?.toPlan(), database.childAudioReaderDao().selection(childId)?.toAudioReaderSelection())
    }

    private fun nextProfileTimestamp(childId: String, kind: SyncRecordKind, prior: Long,
        createdAt: Long): Long = maxOf(System.currentTimeMillis(), Math.addExact(maxOf(prior,
            createdAt, profilePlanDao.revisionTimestamp(kind.name, childId) ?: 0L), 1L))

    private fun saveSettingsInside(childId: String, createdAt: Long, settings: ChildSettings?) {
        val existing = profilePlanDao.getSettings(childId)
        if (settings == null) {
            if (existing != null) profilePlanDao.deleteSettings(childId)
        } else if (existing == null || existing.uiLanguageTag != settings.uiLanguage?.languageTag ||
            existing.avatarRef != settings.avatarRef) {
            profilePlanDao.upsertSettings(ChildSettingsEntity().also {
                it.childId = childId; it.uiLanguageTag = settings.uiLanguage?.languageTag
                it.avatarRef = settings.avatarRef
                it.updatedAtMillis = nextProfileTimestamp(childId, SyncRecordKind.CHILD_SETTINGS,
                    existing?.updatedAtMillis ?: 0L, createdAt)
            })
        }
    }

    private fun saveMemorizationPlanInside(childId: String, createdAt: Long, plan: MemorizationPlan?) {
        val existing = profilePlanDao.getPlan(childId)
        if (plan == null) {
            if (existing != null) profilePlanDao.deletePlan(childId)
        } else if (existing == null || existing.surah != plan.surah || existing.startAyah != plan.startAyah ||
            existing.endAyah != plan.endAyah || existing.memorizationDaysMask != plan.memorizationDaysMask ||
            existing.reviewDaysMask != plan.reviewDaysMask || existing.weeklyTargetAyahs != plan.weeklyTargetAyahs ||
            existing.planAlgorithmVersion != plan.planAlgorithmVersion) {
            profilePlanDao.upsertPlan(MemorizationPlanEntity().also {
                it.childId = childId; it.surah = plan.surah; it.startAyah = plan.startAyah; it.endAyah = plan.endAyah
                it.memorizationDaysMask = plan.memorizationDaysMask; it.reviewDaysMask = plan.reviewDaysMask
                it.weeklyTargetAyahs = plan.weeklyTargetAyahs; it.planAlgorithmVersion = plan.planAlgorithmVersion
                it.updatedAtMillis = nextProfileTimestamp(childId, SyncRecordKind.MEMORIZATION_PLAN,
                    existing?.updatedAtMillis ?: 0L, createdAt)
            })
        }
    }

    private fun recordRecallInTransaction(evidence: RecallEvidence): RecallCommit {
        val childId = evidence.key.childId.toString()
        check(dao.getChild(childId) != null) { "Child no longer exists." }
        require(!database.passageRecallDao().legacyEventIdentityConflict(evidence.eventId, childId) &&
            !database.passageRecallDao().passageEventIdentityExists(evidence.eventId) &&
            !database.exerciseAttemptDao().identityExists(evidence.eventId)) {
            "An evidence identifier cannot be reassigned, resurrected or used for a different evidence kind."
        }
        val existing = dao.getAttempt(childId, evidence.eventId)
        if (existing != null) {
            require(existing.matches(evidence)) { "Recall event identifier has different evidence." }
            val progress = checkNotNull(dao.getProgress(childId, evidence.key.ayah.surah,
                evidence.key.ayah.ayah)) { "Committed recall has no progress snapshot." }
            return RecallCommit(false, progress.toRecord(), dao.listUnlocks(childId).map { it.ruleId })
        }
        check(dao.insertAttempt(evidence.toEntity()) != -1L) {
            "Recall event identifier belongs to another child."
        }
        val prior = dao.getProgress(childId, evidence.key.ayah.surah, evidence.key.ayah.ayah)
            ?.toRecord() ?: emptyProgress(evidence)
        val result = ReviewEngine.apply(prior, evidence)
        dao.upsertProgress(result.progress.toEntity(result.reviewAlgorithmVersion))
        ParentRewardRepository(database).recordCreditedReviewInside(result)
        if (result.creditedRecall) FamilyChallengeRepository(database, database.familyChallengeDao(), automaticChallengeRecordBudget)
            .contributeStoredEvidenceInside(childId, evidence.occurredAt)
        persistEligibleUnlocks(childId, evidence.eventId)
        return RecallCommit(true, result.progress, dao.listUnlocks(childId).map { it.ruleId })
    }

    private fun persistEligibleUnlocks(childId: String, eventId: String) {
        val snapshots = dao.listProgress(childId).map { it.toRecord() }
        GardenAchievements.earned(ChildId.parse(childId), snapshots).forEach { milestone ->
            dao.insertUnlock(GardenUnlockEntity().also {
                it.childId = childId; it.ruleId = milestone.ruleId; it.eventId = eventId
            })
        }
    }
}

/** An expired foreground parent grant is an expected refusal, not storage corruption. */
class ParentOperationRejectedException : IllegalStateException("Parent authorization expired.")

private fun emptyProgress(evidence: RecallEvidence) = AyahProgress(
    childId = evidence.key.childId, ayah = evidence.key.ayah, status = MemorizationStatus.NEW,
    firstLearnedAt = null, lastRecallAt = null, lastReviewedAt = null,
    successfulRecallCount = 0, recentFailureCount = 0, difficultyScore = 0.0,
    nextReviewAt = null, updatedAt = evidence.occurredAt,
)

private fun ChildRecord.toEntity() = ChildEntity().also {
    it.id = id; it.name = name; it.ageBand = ageBand.name
    it.createdAtMillis = createdAtMillis; it.updatedAtMillis = createdAtMillis; it.dailyAyahs = dailyAyahs
}

private fun ChildEntity.toRecord() = ChildRecord(id, name, AgeBand.valueOf(ageBand),
    createdAtMillis, dailyAyahs)

private fun AyahProgress.toEntity(algorithmVersion: Int) = ProgressEntity().also {
    it.childId = childId.toString(); it.surah = ayah.surah; it.ayah = ayah.ayah; it.status = status.name
    it.firstLearnedAtMillis = firstLearnedAt?.toEpochMilli(); it.lastRecallAtMillis = lastRecallAt?.toEpochMilli()
    it.lastReviewedAtMillis = lastReviewedAt?.toEpochMilli(); it.successfulRecallCount = successfulRecallCount
    it.recentFailureCount = recentFailureCount; it.difficultyScore = difficultyScore
    it.nextReviewAtMillis = nextReviewAt?.toEpochMilli(); it.updatedAtMillis = updatedAt.toEpochMilli()
    it.reviewAlgorithmVersion = algorithmVersion
}

internal fun ProgressEntity.toRecord() = AyahProgress(ChildId.parse(childId), AyahKey(surah, ayah),
    MemorizationStatus.valueOf(status), firstLearnedAtMillis?.let(Instant::ofEpochMilli),
    lastRecallAtMillis?.let(Instant::ofEpochMilli), lastReviewedAtMillis?.let(Instant::ofEpochMilli),
    successfulRecallCount, recentFailureCount, difficultyScore, nextReviewAtMillis?.let(Instant::ofEpochMilli),
    Instant.ofEpochMilli(updatedAtMillis))

private fun RecallEvidence.toEntity() = RecallAttemptEntity().also {
    it.eventId = eventId; it.childId = key.childId.toString(); it.surah = key.ayah.surah; it.ayah = key.ayah.ayah
    it.recalledWithoutText = recalledWithoutText; it.connectedRecall = connectedRecall
    it.parentConfirmed = parentConfirmed; it.occurredAtMillis = occurredAt.toEpochMilli()
}

private fun RecallAttemptEntity.matches(evidence: RecallEvidence): Boolean =
    childId == evidence.key.childId.toString() && surah == evidence.key.ayah.surah &&
        ayah == evidence.key.ayah.ayah && recalledWithoutText == evidence.recalledWithoutText &&
        connectedRecall == evidence.connectedRecall && parentConfirmed == evidence.parentConfirmed &&
        occurredAtMillis == evidence.occurredAt.toEpochMilli()

private fun SessionRecord.toEntity() = SessionEntity().also {
    it.childId = childId; it.surah = surah; it.rangeStart = rangeStart; it.rangeEnd = rangeEnd
    it.step = step; it.repeatIndex = repeatIndex; it.recallSuccess = recallSuccess; it.linked = linked
    it.parentConfirmed = parentConfirmed; it.startedAtMillis = startedAtMillis
    it.completedAtMillis = completedAtMillis
    it.textRevealed = textRevealed
}

private fun SessionEntity.toRecord() = SessionRecord(childId, surah, rangeStart, rangeEnd, step,
    repeatIndex, recallSuccess, linked, parentConfirmed, startedAtMillis, completedAtMillis, textRevealed)

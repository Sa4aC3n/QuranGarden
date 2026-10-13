package com.qurangarden.app.data

import androidx.room.withTransaction
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Passage evidence cannot award individual-ayah mastery, progress or garden unlocks. */
class PassageRecallRepository(private val database: QuranGardenDatabase) {
    private val dao = database.passageRecallDao()

    /** True for an insert; an identical retry is harmless. Fresh UI confirmation is caller-owned. */
    suspend fun record(evidence: PassageRecallEvidence, catalog: QuranCatalog,
        commitGuard: () -> Unit = {}): Boolean = withContext(Dispatchers.IO) {
        evidence.target.validateAgainst(catalog)
        require(evidence.parentConfirmed) { "Explicit parent confirmation is required for passage evidence." }
        database.withTransaction {
            checkMutation(commitGuard)
            val child = checkNotNull(database.dao().getChild(evidence.childId.toString())) {
                "Child no longer exists."
            }
            require(evidence.occurredAt.toEpochMilli() >= child.createdAtMillis) {
                "Passage evidence cannot precede the child profile."
            }
            require(!dao.legacyEventExists(evidence.eventId) &&
                !dao.conflictingEventIdentity(evidence.eventId, evidence.childId.toString())) {
                "An individual-ayah event identifier cannot be reused for passage evidence."
            }
            val existing = dao.get(evidence.eventId)
            if (existing != null) {
                require(existing.toEvidence() == evidence) {
                    "Passage event identifier has different evidence or belongs to another child."
                }
                checkMutation(commitGuard)
                return@withTransaction false
            }
            dao.insert(evidence.toEntity())
            if (evidence.verifiedSuccess) FamilyChallengeRepository(database, database.familyChallengeDao())
                .contributeStoredEvidenceInside(evidence.childId.toString(), evidence.occurredAt)
            checkMutation(commitGuard)
            true
        }
    }

    suspend fun list(childId: String): List<PassageRecallEvidence> = withContext(Dispatchers.IO) {
        ChildId.parse(childId)
        dao.list(childId).map { it.toEvidence() }
    }

    suspend fun get(eventId: String): PassageRecallEvidence? = withContext(Dispatchers.IO) {
        require(eventId.isNotBlank() && eventId.length <= 128)
        dao.get(eventId)?.toEvidence()
    }

    private suspend fun checkMutation(commitGuard: () -> Unit) {
        coroutineContext.ensureActive()
        commitGuard()
        coroutineContext.ensureActive()
    }
}

fun PassageAttemptEntity.toEvidence() = PassageRecallEvidence(eventId, ChildId.parse(childId),
    PassageRecallTarget(PassageRecallKind.valueOf(kind), surah, startAyah, endAyah, anchorAyah),
    hiddenText, continuous, assisted, succeeded, parentConfirmed, Instant.ofEpochMilli(occurredAtMillis))

fun PassageRecallEvidence.toEntity() = PassageAttemptEntity().also {
    it.eventId = eventId; it.childId = childId.toString(); it.kind = target.kind.name
    it.surah = target.surah; it.startAyah = target.startAyah; it.endAyah = target.endAyah
    it.anchorAyah = target.anchorAyah; it.hiddenText = hiddenText; it.continuous = continuous
    it.assisted = assisted; it.succeeded = succeeded; it.parentConfirmed = parentConfirmed
    it.occurredAtMillis = occurredAt.toEpochMilli()
}

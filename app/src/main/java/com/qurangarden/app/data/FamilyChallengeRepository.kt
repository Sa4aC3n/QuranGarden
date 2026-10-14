package com.qurangarden.app.data

import androidx.room.withTransaction
import com.qurangarden.core.journey.*
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ProgressKey
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

data class StoredFamilyChallengeState(val ledger: FamilyChallengeLedger, val evidence: FamilyChallengeEvidenceStore,
    val sharingDeferred: Boolean = false)

/** Same encrypted family only. The caller supplies a live scope/PIN guard, never a claimed role. */
class FamilyChallengeRepository(private val database: QuranGardenDatabase, private val dao: FamilyChallengeDao,
    private val automaticRecordBudget: Int = FamilyChallenges.MAX_RECORDS) {
    init { require(automaticRecordBudget in 1..FamilyChallenges.MAX_RECORDS) }
    suspend fun state(familyId: UUID, childId: String, commitGuard: () -> Unit): StoredFamilyChallengeState =
        withContext(Dispatchers.IO) {
            database.withTransaction {
                checkMutation(commitGuard); requireScope(familyId, childId)
                val ledger = reconciledInside()
                val store = evidenceInside(ledger)
                ledger.validateAgainst(store)
                checkMutation(commitGuard)
                StoredFamilyChallengeState(ledger, store, dao.get(familyId.toString())?.sharingDeferred == true)
            }
        }

    suspend fun create(familyId: UUID, childId: String, id: UUID, focus: FamilyChallengeFocus,
        durationDays: Int, targetCount: Int, at: Instant, commitGuard: () -> Unit): FamilyChallengeLedger =
        mutate(familyId, childId, commitGuard) { ledger ->
            FamilyChallenges.create(ledger, parent(familyId), FamilyChallenge(id, familyId, familyId,
                focus, durationDays, targetCount, at))
        }

    suspend fun invite(familyId: UUID, childId: String, challengeId: UUID, invitationId: UUID,
        consentId: UUID, proposedAlias: String, expectedTargetCount: Int, at: Instant,
        commitGuard: () -> Unit): FamilyChallengeLedger =
        mutate(familyId, childId, commitGuard) { ledger ->
            require(ledger.target(challengeId) == expectedTargetCount) { "The approved challenge goal changed." }
            ledger.invitations.singleOrNull { it.id == invitationId }?.let { prior ->
                require(prior.challengeId == challengeId && prior.childId.toString() == childId &&
                    prior.consentId == consentId && prior.alias == proposedAlias && prior.consentAt == at)
                return@mutate ledger
            }
            val expiry = minOf(at.plus(24, ChronoUnit.HOURS), ledger.challenge(challengeId).endsAt)
            val children = database.dao().listChildren()
            FamilyChallenges.invite(ledger, parent(familyId), FamilyChallengeInvitation(invitationId,
                challengeId, familyId, ChildId.parse(childId), familyId, proposedAlias, consentId, at,
                FamilyChallenges.newInvitationCode(), expiry), children.map { ChildId.parse(it.id) }.toSet(),
                children.map { it.name }.toSet())
        }

    suspend fun updateGoal(familyId: UUID, childId: String, challengeId: UUID, updateId: UUID,
        targetCount: Int, expectedCurrentTargetCount: Int, at: Instant, commitGuard: () -> Unit): FamilyChallengeLedger =
        mutate(familyId, childId, commitGuard) { ledger ->
            require(ledger.target(challengeId) == expectedCurrentTargetCount) { "The displayed challenge goal changed." }
            FamilyChallenges.updateGoal(ledger, parent(familyId), FamilyChallengeGoalUpdate(updateId,
                challengeId, familyId, targetCount, at))
        }

    suspend fun revoke(familyId: UUID, childId: String, invitationId: UUID, exitId: UUID,
        at: Instant, commitGuard: () -> Unit): FamilyChallengeLedger = mutate(familyId, childId, commitGuard) { ledger ->
        val invitation = ledger.invitation(invitationId)
        require(invitation.childId.toString() == childId) { "Selected child changed." }
        FamilyChallenges.revoke(ledger, parent(familyId), FamilyChallengeExit(exitId, invitationId,
            invitation.childId, FamilyChallengeExitKind.REVOKED, at, familyId))
    }

    suspend fun cancel(familyId: UUID, childId: String, challengeId: UUID, cancellationId: UUID,
        at: Instant, commitGuard: () -> Unit): FamilyChallengeLedger = mutate(familyId, childId, commitGuard) { ledger ->
        FamilyChallenges.cancel(ledger, parent(familyId), FamilyChallengeCancellation(cancellationId,
            challengeId, familyId, at))
    }

    suspend fun accept(familyId: UUID, childId: String, invitationId: UUID, opaqueCode: String,
        displayedTargetCount: Int, at: Instant, commitGuard: () -> Unit): FamilyChallengeLedger =
        mutate(familyId, childId, commitGuard) { ledger ->
            FamilyChallenges.accept(ledger, participant(familyId, childId), invitationId, opaqueCode, at, displayedTargetCount)
        }

    suspend fun decline(familyId: UUID, childId: String, invitationId: UUID, exitId: UUID,
        at: Instant, commitGuard: () -> Unit): FamilyChallengeLedger = exit(familyId, childId,
        invitationId, exitId, at, FamilyChallengeExitKind.DECLINED, commitGuard)

    suspend fun leave(familyId: UUID, childId: String, invitationId: UUID, exitId: UUID,
        at: Instant, commitGuard: () -> Unit): FamilyChallengeLedger = exit(familyId, childId,
        invitationId, exitId, at, FamilyChallengeExitKind.LEFT, commitGuard)

    private suspend fun exit(familyId: UUID, childId: String, invitationId: UUID, exitId: UUID,
        at: Instant, kind: FamilyChallengeExitKind, commitGuard: () -> Unit): FamilyChallengeLedger =
        mutate(familyId, childId, commitGuard) { ledger ->
            FamilyChallenges.leave(ledger, participant(familyId, childId), FamilyChallengeExit(exitId,
                invitationId, ChildId.parse(childId), kind, at))
        }

    /** Selects owned durable verified evidence; UI cannot submit a score, timestamp or event object. */
    suspend fun submitStoredEvidence(familyId: UUID, childId: String, invitationId: UUID,
        at: Instant, commitGuard: () -> Unit): FamilyChallengeLedger = mutate(familyId, childId, commitGuard) { ledger ->
        submitInside(ledger, childId, invitationId, at)
    }

    private fun submitInside(ledger: FamilyChallengeLedger, childId: String, invitationId: UUID,
        at: Instant): FamilyChallengeLedger {
        val invitation = ledger.invitation(invitationId)
        val child = ChildId.parse(childId)
        require(invitation.childId == child)
        val acceptance = requireNotNull(ledger.acceptances.singleOrNull { it.invitationId == invitationId })
        val challenge = ledger.challenge(invitation.challengeId)
        require(!ledger.cancelled(challenge.id) && at < challenge.endsAt &&
            ledger.membership(invitationId, at) == FamilyChallengeMembershipStatus.ACTIVE)
        val actor = participant(ledger.familyId, childId)
        val store = evidenceInside(ledger)
        var result = ledger
        ledger.validateAgainst(store)
        val counted = ledger.contributions.filter { it.invitationId == invitationId && it.submittedAt <= at }
            .mapNotNull(store::scoreKey).toMutableSet()
        val target = ledger.target(challenge.id)
        if (counted.size >= target) return ledger
        if (challenge.focus == FamilyChallengeFocus.VERIFIED_RECALL) {
            for (row in dao.creditedWithin(childId, acceptance.acceptedAt.toEpochMilli(), at.toEpochMilli(), target)) {
                if (counted.size >= target) break
                val grant = row.toEarnedStarGrant()
                val evidence = database.dao().getAttempt(childId, grant.recallEventId)?.toChallengeRecallEvidence() ?: continue
                val contribution = FamilyChallengeContribution(invitationId, child,
                    FamilyChallengeEvidenceKind.SINGLE_AYAH, evidence.eventId, evidence.occurredAt, at)
                val slot = FamilyChallengeEvidenceStore(listOf(evidence), creditedRecalls = listOf(grant)).scoreKey(contribution) ?: continue
                if (counted.add(slot)) result = FamilyChallenges.submitRecall(result, actor, invitationId, evidence, at)
            }
        }
        if (counted.size >= target) return result
        for (row in dao.verifiedPassagesWithin(childId, acceptance.acceptedAt.toEpochMilli(), at.toEpochMilli(), target)) {
            if (counted.size >= target) break
            val evidence = row.toEvidence()
            if (!evidence.verifiedSuccess || evidence.occurredAt < acceptance.acceptedAt || evidence.occurredAt > at) continue
            val contribution = FamilyChallengeContribution(invitationId, child,
                FamilyChallengeEvidenceKind.PASSAGE, evidence.eventId, evidence.occurredAt, at)
            val slot = FamilyChallengeEvidenceStore(passages = listOf(evidence)).scoreKey(contribution) ?: continue
            if (counted.add(slot)) result = FamilyChallenges.submitPassage(result, actor, invitationId, evidence, at)
        }
        return result
    }

    /** Automatic contribution shares the actual credited recall/verified passage transaction. */
    internal fun contributeStoredEvidenceInside(childId: String, at: Instant) {
        check(database.inTransaction())
        if (dao.get(identity().toString()) == null) return
        try {
            var ledger = reconciledInside()
            ledger.invitations.filter { it.childId.toString() == childId &&
                ledger.membership(it.id, at) == FamilyChallengeMembershipStatus.ACTIVE &&
                !ledger.cancelled(it.challengeId) && at < ledger.challenge(it.challengeId).endsAt }
                .forEach { ledger = submitInside(ledger, childId, it.id, at) }
            if (recordCount(ledger) > automaticRecordBudget) throw FamilyChallengeCapacityException("Automatic sharing capacity reached.")
            writeInside(ledger.validateAgainst(evidenceInside(ledger)))
        } catch (_: FamilyChallengeCapacityException) {
            // No proposed ledger was written. The actual recall/progress/star transaction
            // continues; only optional sharing is held. Corruption/authority failures propagate.
            val row = dao.get(identity().toString()) ?: return
            if (!row.sharingDeferred && database.syncDao().identity().sequence < com.qurangarden.core.sync.FamilySnapshot.MAX_MUTATION_SEQUENCE) {
                row.sharingDeferred = true
                dao.upsert(row)
            }
        }
    }

    /** Export reconciliation removes aliases after a tracked direct/old-client child deletion. */
    internal fun snapshotLedgerInside(): FamilyChallengeLedger? {
        check(database.inTransaction())
        if (dao.get(identity().toString()) == null) return null
        return reconciledInside().let { it.validateAgainst(evidenceInside(it)) }
    }

    /** Called within the authorized profile-deletion transaction, before its child FK cascades. */
    internal fun purgeDeletedChildInside(childId: String) {
        check(database.inTransaction())
        val familyId = identity()
        if (dao.get(familyId.toString()) == null) return
        val current = readInside(familyId)
        if (current.invitations.none { it.childId.toString() == childId } &&
            current.deletedChildren.none { it.toString() == childId }) return
        val proposed = FamilyChallenges.forgetChildren(current, setOf(ChildId.parse(childId)))
        writeInside(proposed)
    }

    private suspend fun mutate(familyId: UUID, childId: String, commitGuard: () -> Unit,
        change: (FamilyChallengeLedger) -> FamilyChallengeLedger): FamilyChallengeLedger = withContext(Dispatchers.IO) {
        database.withTransaction {
            checkMutation(commitGuard); requireScope(familyId, childId)
            val current = reconciledInside()
            val proposed = change(current).let { it.validateAgainst(evidenceInside(it)) }
            require(proposed.familyId == familyId && proposed.invitations.all {
                database.dao().getChild(it.childId.toString()) != null
            })
            writeInside(proposed)
            checkMutation(commitGuard) // Any expiry, switch or backgrounding rolls back the whole write.
            proposed
        }
    }

    private fun requireScope(familyId: UUID, childId: String) {
        require(identity() == familyId) { "Family changed." }
        ChildId.parse(childId)
        checkNotNull(database.dao().getChild(childId)) { "Child no longer exists." }
    }

    private fun identity(): UUID {
        // Repositories also support Room instances supplied without the application callback.
        // Initializing local metadata never opts the family into a cloud account or sharing.
        if (database.syncDao().identity() == null)
            com.qurangarden.app.sync.SyncSchema.initialize(database.openHelper.writableDatabase)
        return UUID.fromString(checkNotNull(database.syncDao().identity()).familyId)
    }

    private fun readInside(familyId: UUID): FamilyChallengeLedger = dao.get(familyId.toString())?.let {
        FamilyChallengeCodec.decode(it.ledger).also { ledger -> require(ledger.familyId == familyId) }
    } ?: FamilyChallengeLedger(familyId)

    /** An older client/direct SQL child delete cannot leave their alias in the family aggregate. */
    private fun reconciledInside(): FamilyChallengeLedger {
        val current = readInside(identity())
        val deleted = database.syncDao().revisions().filter { it.kind == "CHILD" && it.deleted }
            .map { ChildId.parse(it.childId) }.toSet()
        val relevant = current.invitations.map { it.childId }.toSet() + current.deletedChildren
        val proposed = FamilyChallenges.forgetChildren(current, deleted.intersect(relevant))
        require(proposed.invitations.all { database.dao().getChild(it.childId.toString()) != null })
        if (proposed != current) writeInside(proposed)
        return proposed
    }

    private fun writeInside(ledger: FamilyChallengeLedger) {
        FamilyChallengeSchema.initialize(database.openHelper.writableDatabase)
        val bytes = FamilyChallengeCodec.encode(ledger)
        val existing = dao.get(ledger.familyId.toString())
        if (existing?.ledger?.contentEquals(bytes) == true) return
        dao.upsert(FamilyChallengeLedgerEntity().also { it.familyId = ledger.familyId.toString(); it.ledger = bytes; it.sharingDeferred = false })
    }

    private fun recordCount(ledger: FamilyChallengeLedger): Long = ledger.challenges.size.toLong() +
        ledger.invitations.size + ledger.acceptances.size + ledger.exits.size + ledger.cancellations.size +
        ledger.contributions.size + ledger.goalUpdates.size + ledger.deletedChildren.size

    /** Resolve only immutable referenced evidence. Long failed/practice history cannot block learning. */
    private fun evidenceInside(ledger: FamilyChallengeLedger): FamilyChallengeEvidenceStore {
        val references = ledger.contributions.distinctBy { it.childId to it.evidenceEventId }
        val recalls = references.filter { it.kind == FamilyChallengeEvidenceKind.SINGLE_AYAH }.mapNotNull {
            database.dao().getAttempt(it.childId.toString(), it.evidenceEventId)?.toChallengeRecallEvidence()
        }
        val passages = references.filter { it.kind == FamilyChallengeEvidenceKind.PASSAGE }.mapNotNull {
            database.passageRecallDao().get(it.evidenceEventId)?.toEvidence()
        }
        val grants = references.filter { it.kind == FamilyChallengeEvidenceKind.SINGLE_AYAH }.mapNotNull {
            database.parentRewardDao().grant("${it.childId}:credited-recall:${it.evidenceEventId}")?.toEarnedStarGrant()
        }
        return FamilyChallengeEvidenceStore(recalls, passages, grants)
    }

    private fun parent(familyId: UUID) = FamilyChallengeActor.Parent(familyId, familyId)
    private fun participant(familyId: UUID, childId: String) = FamilyChallengeActor.Child(familyId, ChildId.parse(childId))
    private suspend fun checkMutation(commitGuard: () -> Unit) {
        coroutineContext.ensureActive(); commitGuard(); coroutineContext.ensureActive()
    }
}

fun RecallAttemptEntity.toChallengeRecallEvidence() = RecallEvidence(eventId,
    ProgressKey(ChildId.parse(childId), AyahKey(surah, ayah)), recalledWithoutText, connectedRecall,
    parentConfirmed, Instant.ofEpochMilli(occurredAtMillis))

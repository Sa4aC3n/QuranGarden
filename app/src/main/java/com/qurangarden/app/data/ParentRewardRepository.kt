package com.qurangarden.app.data

import androidx.room.withTransaction
import com.qurangarden.core.learning.*
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import java.time.Instant
import java.util.Collections
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.coroutines.coroutineContext

data class ParentRewardInventory(val wallet: ParentRewardWallet, val definitions: List<ParentRewardDefinition>)

/** Guarded optional rewards. Learning truth is read as evidence and is never rewritten here. */
class ParentRewardRepository(private val database: QuranGardenDatabase) {
    private val dao get() = database.parentRewardDao()

    suspend fun wallet(childId: String): ParentRewardWallet = inventory(childId).wallet

    suspend fun inventory(childId: String, commitGuard: () -> Unit = {}): ParentRewardInventory =
        withContext(Dispatchers.IO) {
            ChildId.parse(childId)
            database.withTransaction {
                checkMutation(commitGuard)
                childInside(childId)
                val inventory = ParentRewardInventory(walletInside(childId), dao.definitions(childId).map { it.toRewardDefinition() })
                checkMutation(commitGuard)
                inventory
            }
        }

    suspend fun saveDefinition(childId: String, rewardId: UUID, draft: ParentRewardDraft, at: Instant,
        commitGuard: () -> Unit): ParentRewardDefinition = withContext(Dispatchers.IO) {
        val owner = ChildId.parse(childId); val timestamp = portableRewardTime(at)
        database.withTransaction {
            checkMutation(commitGuard); require(timestamp >= childInside(childId).createdAtMillis)
            requireIdentity(rewardId, childId, "REWARD_DEFINITION")
            val existing = dao.definition(rewardId.toString())?.toRewardDefinition()
            val proposed = ParentRewardDefinition(rewardId, owner, draft.kind, draft.title, draft.costStars, true, at)
            if (existing != null) {
                require(timestamp >= existing.updatedAt.toEpochMilli()) { "A definition edit cannot replace newer work." }
                require(timestamp != existing.updatedAt.toEpochMilli() || proposed == existing) {
                    "The same definition revision cannot identify different payloads."
                }
                if (existing != proposed) check(dao.updateDefinition(childId, rewardId.toString(), draft.kind.name,
                    draft.title, draft.costStars, true, timestamp) == 1)
            } else {
                require(dao.definitionCount() < ParentRewards.MAX_LEDGER_RECORDS)
                dao.insertDefinition(proposed.toRewardEntity())
            }
            checkMutation(commitGuard)
            proposed
        }
    }

    suspend fun archive(childId: String, rewardId: UUID, at: Instant,
        commitGuard: () -> Unit): ParentRewardDefinition = withContext(Dispatchers.IO) {
        ChildId.parse(childId); val timestamp = portableRewardTime(at)
        database.withTransaction {
            checkMutation(commitGuard); childInside(childId); requireIdentity(rewardId, childId, "REWARD_DEFINITION")
            val existing = checkNotNull(dao.definition(rewardId.toString())) { "Reward no longer exists." }.toRewardDefinition()
            if (!existing.active) { checkMutation(commitGuard); return@withTransaction existing }
            require(timestamp > existing.updatedAt.toEpochMilli()) { "Archiving needs a later definition revision." }
            val archived = existing.copy(active = false, updatedAt = at)
            check(dao.updateDefinition(childId, rewardId.toString(), existing.kind.name, existing.title,
                existing.costStars, false, timestamp) == 1)
            checkMutation(commitGuard)
            archived
        }
    }

    /** A child may request, but the caller must guard the same child, epoch and foreground at commit. */
    suspend fun request(childId: String, rewardId: UUID, requestId: UUID, at: Instant,
        commitGuard: () -> Unit): ParentRewardWallet = withContext(Dispatchers.IO) {
        ChildId.parse(childId); val timestamp = portableRewardTime(at)
        database.withTransaction {
            checkMutation(commitGuard); require(timestamp >= childInside(childId).createdAtMillis)
            requireIdentity(requestId, childId, "REWARD_REDEMPTION")
            val wallet = walletInside(childId)
            // The immutable request stores its original option snapshot. A later parent edit
            // or archive cannot turn an identical screen callback into a second spend.
            val previous = wallet.redemptions.firstOrNull { it.id == requestId }
            if (previous != null) {
                require(previous.rewardId == rewardId && previous.requestedAt == at) { "Request identity has changed." }
                checkMutation(commitGuard)
                return@withTransaction wallet
            }
            val reward = checkNotNull(dao.definition(rewardId.toString())) { "Reward no longer exists." }.toRewardDefinition()
            require(reward.childId.toString() == childId)
            require(dao.redemptionCount() < ParentRewards.MAX_LEDGER_RECORDS)
            require(dao.claimCount() <= ParentRewards.MAX_LEDGER_RECORDS.toLong() - reward.costStars)
            val proposed = ParentRewards.request(wallet, reward, requestId, at)
            dao.insertRedemption(proposed.redemptions.single { it.id == requestId }.toRewardEntity())
            checkMutation(commitGuard)
            proposed
        }
    }

    suspend fun approve(childId: String, redemptionId: UUID, decisionId: UUID, at: Instant,
        commitGuard: () -> Unit): ParentRewardWallet = decide(childId, redemptionId, decisionId, at,
            ParentRewardDecisionKind.APPROVE, commitGuard)

    suspend fun cancel(childId: String, redemptionId: UUID, decisionId: UUID, at: Instant,
        commitGuard: () -> Unit): ParentRewardWallet = decide(childId, redemptionId, decisionId, at,
            ParentRewardDecisionKind.CANCEL, commitGuard)

    /** Explicit parent report only. Calling this never happens as an import/merge side effect. */
    suspend fun deliver(childId: String, redemptionId: UUID, decisionId: UUID, at: Instant,
        commitGuard: () -> Unit): ParentRewardWallet = decide(childId, redemptionId, decisionId, at,
            ParentRewardDecisionKind.DELIVER, commitGuard)

    private suspend fun decide(childId: String, redemptionId: UUID, decisionId: UUID, at: Instant,
        kind: ParentRewardDecisionKind, commitGuard: () -> Unit): ParentRewardWallet = withContext(Dispatchers.IO) {
        ChildId.parse(childId); val timestamp = portableRewardTime(at)
        database.withTransaction {
            checkMutation(commitGuard); require(timestamp >= childInside(childId).createdAtMillis)
            requireIdentity(decisionId, childId, "REWARD_DECISION")
            val current = walletInside(childId)
            val proposed = when (kind) {
                ParentRewardDecisionKind.APPROVE -> ParentRewards.approve(current, redemptionId, decisionId, at)
                ParentRewardDecisionKind.CANCEL -> ParentRewards.cancel(current, redemptionId, decisionId, at)
                ParentRewardDecisionKind.DELIVER -> ParentRewards.deliver(current, redemptionId, decisionId, at)
            }
            val decision = proposed.decisions.single { it.id == decisionId }
            val existing = dao.decision(decisionId.toString())
            if (existing == null) {
                require(dao.decisionCount() < ParentRewards.MAX_LEDGER_RECORDS)
                dao.insertDecision(decision.toRewardEntity())
            } else require(existing.toRewardDecision() == decision) { "Decision identity has different evidence." }
            checkMutation(commitGuard)
            proposed
        }
    }

    /** Root calls this only after actual ReviewEngine credit and the progress write in the same transaction. */
    internal fun recordCreditedReviewInside(result: ReviewResult): Boolean {
        check(database.inTransaction()) { "Star issuance must share the credited review transaction." }
        val grant = ParentRewards.grantFor(result) ?: return false
        val childId = grant.childId.toString()
        childInside(childId)
        require(grant.reviewAlgorithmVersion == ReviewEngine.ALGORITHM_VERSION)
        portableRewardTime(grant.occurredAt)
        val attempt = checkNotNull(database.dao().getAttempt(childId, grant.recallEventId)) { "Earned star needs its durable recall." }
        val progress = checkNotNull(database.dao().getProgress(childId, grant.ayah.surah, grant.ayah.ayah))
        require(attempt.surah == grant.ayah.surah && attempt.ayah == grant.ayah.ayah && attempt.recalledWithoutText &&
            attempt.connectedRecall && attempt.parentConfirmed && attempt.occurredAtMillis == grant.occurredAt.toEpochMilli())
        require(progress.reviewAlgorithmVersion == grant.reviewAlgorithmVersion &&
            progress.successfulRecallCount == grant.creditedRecallCount &&
            progress.updatedAtMillis == grant.occurredAt.toEpochMilli() &&
            progress.lastRecallAtMillis == grant.occurredAt.toEpochMilli()) { "Grant must be the actual just-credited review result." }
        require(!dao.grantIdentityConflict(grant.key, childId)) { "A deleted grant identity cannot be reused." }
        val existing = dao.grant(grant.key)
        if (existing != null) {
            require(existing.toEarnedStarGrant() == grant) { "Grant identity has different credit evidence." }
            return false
        }
        require(dao.grantCount() < ParentRewards.MAX_LEDGER_RECORDS)
        dao.insertGrant(grant.toRewardEntity())
        return true
    }

    private fun walletInside(childId: String) = ParentRewardWallet(ChildId.parse(childId),
        dao.grants(childId).map { it.toEarnedStarGrant() }, dao.redemptions(childId).map { it.toRewardRedemption() },
        dao.decisions(childId).map { it.toRewardDecision() })

    private fun childInside(childId: String) = checkNotNull(database.dao().getChild(childId)) { "Child no longer exists." }

    private fun requireIdentity(id: UUID, childId: String, kind: String) {
        require(!dao.identityConflict(id.toString(), childId, kind)) { "Reward identity belongs to another kind, owner or deletion history." }
    }

    private suspend fun checkMutation(commitGuard: () -> Unit) {
        coroutineContext.ensureActive(); commitGuard(); coroutineContext.ensureActive()
    }
}

fun ParentRewardDefinitionEntity.toRewardDefinition() = ParentRewardDefinition(rewardUuid(id), ChildId.parse(childId),
    ParentRewardKind.valueOf(kind), title, costStars, active, rewardInstant(updatedAtMillis))
fun ParentRewardGrantEntity.toEarnedStarGrant(): EarnedStarGrant = EarnedStarGrant(ChildId.parse(childId), recallEventId,
    AyahKey(surah, ayah), reviewAlgorithmVersion, rewardInstant(occurredAtMillis), creditedRecallCount).also {
    require(grantKey == it.key) { "Stored grant key disagrees with its immutable source event." }
}
fun ParentRewardRedemptionEntity.toRewardRedemption() = ParentRewardRedemption(rewardUuid(id), ChildId.parse(childId),
    rewardUuid(rewardId), ParentRewardKind.valueOf(kind), title, costStars, readRewardGrantKeys(grantKeys), rewardInstant(requestedAtMillis))
fun ParentRewardDecisionEntity.toRewardDecision() = ParentRewardDecision(rewardUuid(id), ChildId.parse(childId),
    rewardUuid(redemptionId), ParentRewardDecisionKind.valueOf(kind), rewardInstant(occurredAtMillis), approvalId?.let(::rewardUuid))

fun ParentRewardDefinition.toRewardEntity() = ParentRewardDefinitionEntity().also {
    it.id = id.toString(); it.childId = childId.toString(); it.kind = kind.name; it.title = title
    it.costStars = costStars; it.active = active; it.updatedAtMillis = portableRewardTime(updatedAt)
}
fun EarnedStarGrant.toRewardEntity() = ParentRewardGrantEntity().also {
    it.grantKey = key; it.childId = childId.toString(); it.recallEventId = recallEventId
    it.surah = ayah.surah; it.ayah = ayah.ayah; it.reviewAlgorithmVersion = reviewAlgorithmVersion
    it.creditedRecallCount = creditedRecallCount; it.occurredAtMillis = portableRewardTime(occurredAt)
}
fun ParentRewardRedemption.toRewardEntity() = ParentRewardRedemptionEntity().also {
    it.id = id.toString(); it.childId = childId.toString(); it.rewardId = rewardId.toString()
    it.kind = kind.name; it.title = title; it.costStars = costStars; it.grantKeys = writeRewardGrantKeys(grantKeys)
    it.requestedAtMillis = portableRewardTime(requestedAt)
}
fun ParentRewardDecision.toRewardEntity() = ParentRewardDecisionEntity().also {
    it.id = id.toString(); it.childId = childId.toString(); it.redemptionId = redemptionId.toString()
    it.kind = kind.name; it.occurredAtMillis = portableRewardTime(occurredAt); it.approvalId = approvalId?.toString()
}

fun readRewardGrantKeys(serialized: String): Set<String> {
    require(serialized.length <= ParentRewards.MAX_REWARD_COST * 200 + 2)
    val array = JSONArray(serialized); require(array.length() in 1..ParentRewards.MAX_REWARD_COST)
    val values = LinkedHashSet<String>()
    for (index in 0 until array.length()) {
        val value = array.get(index)
        require(value is String && value.isNotBlank() && value.length <= 184 && value.none(Char::isISOControl))
        require(values.add(value)) { "Reward claims cannot repeat a grant key." }
    }
    return Collections.unmodifiableSet(values)
}
fun writeRewardGrantKeys(values: Set<String>): String {
    require(values.size in 1..ParentRewards.MAX_REWARD_COST)
    require(values.all { it.isNotBlank() && it.length <= 184 && it.none(Char::isISOControl) })
    return JSONArray(values.sorted()).toString()
}
private fun rewardUuid(value: String): UUID = UUID.fromString(value).also { require(it.toString() == value) }
private fun rewardInstant(value: Long): Instant { require(value >= 0); return Instant.ofEpochMilli(value) }
private fun portableRewardTime(value: Instant): Long {
    require(value >= Instant.EPOCH && value <= Instant.ofEpochMilli(Long.MAX_VALUE) && value.nano % 1_000_000 == 0)
    return value.toEpochMilli()
}

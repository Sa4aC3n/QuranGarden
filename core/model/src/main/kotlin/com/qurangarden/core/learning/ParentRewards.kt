package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import java.time.Instant
import java.util.Collections
import java.util.UUID

enum class ParentRewardKind { GIFT, FAMILY_TIME, CUSTOM }

data class ParentRewardDraft(val kind: ParentRewardKind, val title: String, val costStars: Int) {
    init { validateRewardTitle(title); require(costStars in 1..ParentRewards.MAX_REWARD_COST) }
}

/** Optional family reward. No financial value or personal details are required. */
data class ParentRewardDefinition(
    val id: UUID,
    val childId: ChildId,
    val kind: ParentRewardKind,
    val title: String,
    val costStars: Int,
    val active: Boolean,
    val updatedAt: Instant,
) {
    init {
        validateRewardTitle(title)
        require(costStars in 1..ParentRewards.MAX_REWARD_COST)
        validateRewardTimestamp(updatedAt)
    }
}

data class ParentRewardCreditSlot(val childId: ChildId, val ayah: AyahKey, val creditedRecallCount: Int) {
    init { require(creditedRecallCount > 0) }
}

/** Issued only with a newly credited review, in the same repository transaction. */
data class EarnedStarGrant(
    val childId: ChildId,
    val recallEventId: String,
    val ayah: AyahKey,
    val reviewAlgorithmVersion: Int,
    val occurredAt: Instant,
    val creditedRecallCount: Int = 1,
) {
    init {
        require(recallEventId.isNotBlank() && recallEventId.length <= 128 && recallEventId.none(Char::isISOControl))
        require(reviewAlgorithmVersion > 0)
        require(creditedRecallCount > 0)
        validateRewardTimestamp(occurredAt)
    }
    val key: String get() = "${childId.value}:credited-recall:$recallEventId"
    val creditSlot: ParentRewardCreditSlot get() = ParentRewardCreditSlot(childId, ayah, creditedRecallCount)
}

/** A request reserves exact grants, rather than subtracting a mutable balance. */
data class ParentRewardRedemption(
    val id: UUID,
    val childId: ChildId,
    val rewardId: UUID,
    val kind: ParentRewardKind,
    val title: String,
    val costStars: Int,
    val grantKeys: Set<String>,
    val requestedAt: Instant,
) {
    init {
        validateRewardTitle(title)
        require(costStars in 1..ParentRewards.MAX_REWARD_COST && grantKeys.size == costStars)
        require(grantKeys.all { it.isNotBlank() && it.length <= 184 })
        validateRewardTimestamp(requestedAt)
    }
}

enum class ParentRewardDecisionKind { APPROVE, CANCEL, DELIVER }

/** Append-only parent action; DELIVER references the approval it explicitly follows. */
data class ParentRewardDecision(
    val id: UUID,
    val childId: ChildId,
    val redemptionId: UUID,
    val kind: ParentRewardDecisionKind,
    val occurredAt: Instant,
    val approvalId: UUID? = null,
) {
    init {
        require((kind == ParentRewardDecisionKind.DELIVER) == (approvalId != null))
        validateRewardTimestamp(occurredAt)
    }
}

enum class ParentRewardRedemptionStatus { PENDING_PARENT, APPROVED, DELIVERED, CANCELLED, NEEDS_PARENT_REVIEW }

/** Immutable child ledger. Child deletion and authenticated access belong to the repository. */
class ParentRewardWallet(
    val childId: ChildId,
    grants: List<EarnedStarGrant> = emptyList(),
    redemptions: List<ParentRewardRedemption> = emptyList(),
    decisions: List<ParentRewardDecision> = emptyList(),
) {
    val grants: List<EarnedStarGrant> = Collections.unmodifiableList(ArrayList(grants))
    val redemptions: List<ParentRewardRedemption> = Collections.unmodifiableList(redemptions.map {
        it.copy(grantKeys = Collections.unmodifiableSet(LinkedHashSet(it.grantKeys)))
    })
    val decisions: List<ParentRewardDecision> = Collections.unmodifiableList(ArrayList(decisions))
    private val grantsByKey = this.grants.associateBy { it.key }
    private val requestsById = this.redemptions.associateBy { it.id }
    private val decisionsByRequest = this.decisions.groupBy { it.redemptionId }

    init {
        require(this.grants.size <= ParentRewards.MAX_LEDGER_RECORDS &&
            this.redemptions.size <= ParentRewards.MAX_LEDGER_RECORDS &&
            this.decisions.size <= ParentRewards.MAX_LEDGER_RECORDS)
        require(this.redemptions.sumOf { it.grantKeys.size.toLong() } <= ParentRewards.MAX_LEDGER_RECORDS)
        require(this.grants.all { it.childId == childId } && this.redemptions.all { it.childId == childId } &&
            this.decisions.all { it.childId == childId }) { "Rewards cannot cross child profiles." }
        require(this.grants.distinctBy { it.key }.size == this.grants.size &&
            this.redemptions.distinctBy { it.id }.size == this.redemptions.size &&
            this.decisions.distinctBy { it.id }.size == this.decisions.size) { "Ledger identities must be unique." }
        require(this.redemptions.map { it.id }.toSet().intersect(this.decisions.map { it.id }.toSet()).isEmpty())
        val decisionsById = this.decisions.associateBy { it.id }
        this.redemptions.forEach { request ->
            val slots = mutableSetOf<ParentRewardCreditSlot>()
            request.grantKeys.forEach { key ->
                val grant = requireNotNull(grantsByKey[key]) { "A reward request needs its earned grants." }
                require(!request.requestedAt.isBefore(grant.occurredAt))
                require(slots.add(grant.creditSlot)) { "Different events cannot spend the same recall-credit slot twice." }
            }
        }
        this.decisions.forEach { decision ->
            val request = requireNotNull(requestsById[decision.redemptionId]) { "Parent decision needs its request." }
            require(!decision.occurredAt.isBefore(request.requestedAt))
            if (decision.kind == ParentRewardDecisionKind.DELIVER) {
                val approval = requireNotNull(decisionsById[decision.approvalId]) { "Delivery needs explicit approval." }
                require(approval.childId == childId && approval.redemptionId == request.id &&
                    approval.kind == ParentRewardDecisionKind.APPROVE && !decision.occurredAt.isBefore(approval.occurredAt))
            }
        }
    }

    private val canonicalGrants: List<EarnedStarGrant> = this.grants.groupBy { it.creditSlot }.values.map {
        it.minWith(compareBy<EarnedStarGrant> { grant -> grant.occurredAt }.thenBy { grant -> grant.key })
    }.sortedWith(compareBy<EarnedStarGrant> { it.occurredAt }.thenBy { it.key })

    val totalEarnedStars: Int get() = canonicalGrants.size
    val availableStars: Int get() = canonicalGrants.count { it.creditSlot !in reservationsBySlot }

    private val reservationsBySlot: Map<ParentRewardCreditSlot, Set<UUID>> = buildMap<ParentRewardCreditSlot, MutableSet<UUID>> {
        this@ParentRewardWallet.redemptions.filterNot { released(it.id) }.forEach { request ->
            request.grantKeys.forEach { key ->
                getOrPut(checkNotNull(grantsByKey[key]).creditSlot) { mutableSetOf() }.add(request.id)
            }
        }
    }

    fun status(redemptionId: UUID): ParentRewardRedemptionStatus {
        val request = requireNotNull(requestsById[redemptionId])
        val own = decisionsByRequest[redemptionId].orEmpty()
        val cancelled = own.any { it.kind == ParentRewardDecisionKind.CANCEL }
        val delivered = own.any { it.kind == ParentRewardDecisionKind.DELIVER }
        if (cancelled && delivered) return ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW
        if (cancelled) return ParentRewardRedemptionStatus.CANCELLED
        val overlap = request.grantKeys.any { key ->
            reservationsBySlot[checkNotNull(grantsByKey[key]).creditSlot].orEmpty().any { owner -> owner != redemptionId }
        }
        if (overlap) return ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW
        if (delivered) return ParentRewardRedemptionStatus.DELIVERED
        if (own.any { it.kind == ParentRewardDecisionKind.APPROVE }) return ParentRewardRedemptionStatus.APPROVED
        return ParentRewardRedemptionStatus.PENDING_PARENT
    }

    internal fun availableGrants(): List<EarnedStarGrant> {
        return canonicalGrants.filterNot { it.creditSlot in reservationsBySlot }
    }

    private fun released(id: UUID): Boolean = decisionsByRequest[id].orEmpty().any { it.kind == ParentRewardDecisionKind.CANCEL } &&
        decisionsByRequest[id].orEmpty().none { it.kind == ParentRewardDecisionKind.DELIVER }
}

/** No method changes learning truth. All parent mutations require an external fresh authorization guard. */
object ParentRewards {
    const val MAX_REWARD_COST = 10_000
    const val MAX_LEDGER_RECORDS = 100_000

    fun grantFor(result: ReviewResult): EarnedStarGrant? {
        if (!result.creditedRecall) return null
        require(result.progress.successfulRecallCount > 0 && result.progress.lastRecallAt == result.progress.updatedAt)
        require(!result.progress.updatedAt.isBefore(Instant.EPOCH) && result.progress.updatedAt <= Instant.ofEpochMilli(Long.MAX_VALUE))
        // Native recall time may carry clock nanos; only this actual-credit factory normalizes source time.
        // Imported grant constructors stay strict so altered portable precision cannot silently change identity.
        val committedAt = Instant.ofEpochMilli(result.progress.updatedAt.toEpochMilli())
        return EarnedStarGrant(result.progress.childId, result.eventId, result.progress.ayah,
            result.reviewAlgorithmVersion, committedAt, result.progress.successfulRecallCount)
    }

    fun credit(wallet: ParentRewardWallet, result: ReviewResult): ParentRewardWallet {
        require(result.progress.childId == wallet.childId)
        val grant = grantFor(result) ?: return wallet
        val existing = wallet.grants.find { it.key == grant.key }
        if (existing != null) { require(existing == grant) { "Changed reward event payload." }; return wallet }
        return ParentRewardWallet(wallet.childId, wallet.grants + grant, wallet.redemptions, wallet.decisions)
    }

    fun request(wallet: ParentRewardWallet, reward: ParentRewardDefinition, requestId: UUID, at: Instant): ParentRewardWallet {
        require(reward.childId == wallet.childId)
        require(wallet.decisions.none { it.id == requestId })
        val existing = wallet.redemptions.find { it.id == requestId }
        if (existing != null) {
            require(existing.rewardId == reward.id && existing.kind == reward.kind && existing.title == reward.title &&
                existing.costStars == reward.costStars && existing.requestedAt == at) { "Changed reward request payload." }
            return wallet
        }
        require(reward.active && !at.isBefore(reward.updatedAt))
        val available = wallet.availableGrants()
        require(available.size >= reward.costStars) { "Not enough unreserved earned stars." }
        val selected = available.take(reward.costStars)
        require(selected.all { !at.isBefore(it.occurredAt) })
        val request = ParentRewardRedemption(requestId, wallet.childId, reward.id, reward.kind, reward.title,
            reward.costStars, selected.map { it.key }.toSet(), at)
        return ParentRewardWallet(wallet.childId, wallet.grants, wallet.redemptions + request, wallet.decisions)
    }

    fun approve(wallet: ParentRewardWallet, redemptionId: UUID, decisionId: UUID, at: Instant): ParentRewardWallet =
        decide(wallet, redemptionId, decisionId, ParentRewardDecisionKind.APPROVE, at)

    fun cancel(wallet: ParentRewardWallet, redemptionId: UUID, decisionId: UUID, at: Instant): ParentRewardWallet =
        decide(wallet, redemptionId, decisionId, ParentRewardDecisionKind.CANCEL, at)

    /** Records a parent's explicit report of physical delivery; never called as a merge side effect. */
    fun deliver(wallet: ParentRewardWallet, redemptionId: UUID, decisionId: UUID, at: Instant): ParentRewardWallet =
        decide(wallet, redemptionId, decisionId, ParentRewardDecisionKind.DELIVER, at)

    private fun decide(wallet: ParentRewardWallet, redemptionId: UUID, decisionId: UUID,
        kind: ParentRewardDecisionKind, at: Instant): ParentRewardWallet {
        val request = requireNotNull(wallet.redemptions.find { it.id == redemptionId })
        require(wallet.redemptions.none { it.id == decisionId } && !at.isBefore(request.requestedAt))
        val previous = wallet.decisions.find { it.id == decisionId }
        if (previous != null) {
            require(previous.redemptionId == redemptionId && previous.kind == kind && previous.occurredAt == at)
            return wallet
        }
        val status = wallet.status(redemptionId)
        val approval = when (kind) {
            ParentRewardDecisionKind.APPROVE -> { require(status == ParentRewardRedemptionStatus.PENDING_PARENT); null }
            ParentRewardDecisionKind.CANCEL -> {
                require(wallet.decisions.none { it.redemptionId == redemptionId && it.kind == ParentRewardDecisionKind.DELIVER })
                require(status != ParentRewardRedemptionStatus.CANCELLED); null
            }
            ParentRewardDecisionKind.DELIVER -> {
                require(status == ParentRewardRedemptionStatus.APPROVED)
                wallet.decisions.filter { it.redemptionId == redemptionId && it.kind == ParentRewardDecisionKind.APPROVE }
                    .minWith(compareBy<ParentRewardDecision> { it.occurredAt }.thenBy { it.id.toString() }).also {
                        require(!at.isBefore(it.occurredAt))
                    }.id
            }
        }
        val decision = ParentRewardDecision(decisionId, wallet.childId, redemptionId, kind, at, approval)
        return ParentRewardWallet(wallet.childId, wallet.grants, wallet.redemptions, wallet.decisions + decision)
    }

    /** Exact replay is harmless. Conflicting immutable payloads fail; overlapping spends remain held for parent review. */
    fun merge(local: ParentRewardWallet, remote: ParentRewardWallet): ParentRewardWallet {
        require(local.childId == remote.childId)
        fun <T, K> union(a: List<T>, b: List<T>, key: (T) -> K): List<T> {
            val entries = linkedMapOf<K, T>()
            (a + b).forEach { record ->
                val id = key(record)
                val prior = entries[id]
                require(prior == null || prior == record) { "Conflicting immutable reward payload." }
                entries[id] = record
            }
            return entries.values.toList()
        }
        return ParentRewardWallet(local.childId,
            union(local.grants, remote.grants) { it.key }.sortedBy { it.key },
            union(local.redemptions, remote.redemptions) { it.id }.sortedBy { it.id.toString() },
            union(local.decisions, remote.decisions) { it.id }.sortedBy { it.id.toString() })
    }
}

private fun validateRewardTitle(title: String) {
    require(title.isNotBlank() && title.length <= 80 && title == title.trim() && title.none(Char::isISOControl))
}

private fun validateRewardTimestamp(at: Instant) {
    require(at.nano % 1_000_000 == 0 && !at.isBefore(Instant.EPOCH) &&
        at <= Instant.ofEpochMilli(Long.MAX_VALUE)) { "Reward timestamps must have exact, nonnegative millisecond precision." }
}

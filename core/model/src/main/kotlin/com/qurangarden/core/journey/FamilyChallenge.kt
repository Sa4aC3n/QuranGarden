package com.qurangarden.core.journey

import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.learning.EarnedStarGrant
import com.qurangarden.core.learning.ReviewEngine
import com.qurangarden.core.model.ChildId
import java.security.SecureRandom
import java.text.Normalizer
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import java.util.Collections

enum class FamilyChallengeFocus { VERIFIED_RECALL, CONNECTED_PASSAGE }
enum class FamilyChallengeEvidenceKind { SINGLE_AYAH, PASSAGE }
enum class FamilyChallengeExitKind { DECLINED, LEFT, REVOKED }
enum class FamilyChallengeMembershipStatus { INVITED, ACTIVE, DECLINED, LEFT, REVOKED, EXPIRED }

/** Optional sharing capacity must not be confused with corrupt proof or revoked authority. */
class FamilyChallengeCapacityException(message: String) : IllegalStateException(message)

/** Actor identity is not authorization. A repository must recheck its fresh PIN/epoch guard. */
sealed interface FamilyChallengeActor {
    val familyId: UUID
    data class Parent(override val familyId: UUID, val parentId: UUID) : FamilyChallengeActor
    data class Child(override val familyId: UUID, val childId: ChildId) : FamilyChallengeActor
}

/** References only. No custom challenge name or child personal-data fields are stored. */
data class FamilyChallenge(
    val id: UUID,
    val familyId: UUID,
    val ownerParentId: UUID,
    val focus: FamilyChallengeFocus,
    val durationDays: Int,
    val targetCount: Int,
    val createdAt: Instant,
) {
    init {
        require(durationDays == 7 || durationDays == 14)
        require(targetCount in 1..FamilyChallenges.MAX_TARGET)
        challengeTime(createdAt)
        challengeTime(createdAt.plus(durationDays.toLong(), ChronoUnit.DAYS))
    }
    val endsAt: Instant get() = createdAt.plus(durationDays.toLong(), ChronoUnit.DAYS)
}

/** Immutable parent adjustment; a goal cannot be changed after anyone accepts an invitation. */
data class FamilyChallengeGoalUpdate(
    val id: UUID, val challengeId: UUID, val parentId: UUID, val targetCount: Int, val occurredAt: Instant,
) {
    init { require(targetCount in 1..FamilyChallenges.MAX_TARGET); challengeTime(occurredAt) }
}

/** Consent authorizes this alias and this challenge only, following a fresh parent confirmation. */
data class FamilyChallengeInvitation(
    val id: UUID,
    val challengeId: UUID,
    val familyId: UUID,
    val childId: ChildId,
    val parentId: UUID,
    val alias: String,
    val consentId: UUID,
    val consentAt: Instant,
    val code: String,
    val expiresAt: Instant,
) {
    init {
        FamilyChallenges.validateAlias(alias)
        require(code.matches(Regex("[0-9a-f]{64}"))) { "An invitation needs a 256-bit opaque code." }
        challengeTime(consentAt); challengeTime(expiresAt)
        require(expiresAt > consentAt && expiresAt <= consentAt.plus(24, ChronoUnit.HOURS))
    }
}

data class FamilyChallengeAcceptance(
    val invitationId: UUID, val childId: ChildId, val acceptedAt: Instant, val acceptedTargetCount: Int,
) {
    init { challengeTime(acceptedAt); require(acceptedTargetCount in 1..FamilyChallenges.MAX_TARGET) }
}

/** Terminal membership tombstone. Re-inviting after any exit is deliberately disallowed. */
data class FamilyChallengeExit(
    val id: UUID, val invitationId: UUID, val childId: ChildId, val kind: FamilyChallengeExitKind,
    val occurredAt: Instant, val parentId: UUID? = null,
) {
    init {
        challengeTime(occurredAt)
        require((kind == FamilyChallengeExitKind.REVOKED) == (parentId != null))
    }
}

/** Cancellation is append-only; import or merge cannot resume a cancelled challenge. */
data class FamilyChallengeCancellation(
    val id: UUID, val challengeId: UUID, val parentId: UUID, val occurredAt: Instant,
) { init { challengeTime(occurredAt) } }

/** A reference to immutable actual learning evidence, never a self-reported score or duration. */
data class FamilyChallengeContribution(
    val invitationId: UUID,
    val childId: ChildId,
    val kind: FamilyChallengeEvidenceKind,
    val evidenceEventId: String,
    val evidenceOccurredAt: Instant,
    val submittedAt: Instant,
) {
    init {
        require(evidenceEventId.isNotBlank() && evidenceEventId.length <= 128 &&
            evidenceEventId.none(Char::isISOControl))
        challengeTime(evidenceOccurredAt); challengeTime(submittedAt)
        require(submittedAt >= evidenceOccurredAt)
    }
    val key: String get() = "$invitationId:${childId.value}:$evidenceEventId"
}

/** The repository builds this from stored records, independently of participant input. */
class FamilyChallengeEvidenceStore(
    recalls: List<RecallEvidence> = emptyList(),
    passages: List<PassageRecallEvidence> = emptyList(),
    creditedRecalls: List<EarnedStarGrant> = emptyList(),
) {
    private val recallById = recalls.associateBy { it.eventId }
    private val passageById = passages.associateBy { it.eventId }
    private val creditByEvent = creditedRecalls.associateBy { it.recallEventId }
    init {
        require(recalls.size <= FamilyChallenges.MAX_RECORDS && passages.size <= FamilyChallenges.MAX_RECORDS)
        require(recallById.size == recalls.size && passageById.size == passages.size)
        require(recallById.keys.intersect(passageById.keys).isEmpty()) { "Evidence identities cannot change kind." }
        require(creditedRecalls.size <= FamilyChallenges.MAX_RECORDS && creditByEvent.size == creditedRecalls.size)
    }
    fun validates(record: FamilyChallengeContribution): Boolean = when (record.kind) {
        FamilyChallengeEvidenceKind.SINGLE_AYAH -> recallById[record.evidenceEventId]?.let {
            val grant = creditByEvent[record.evidenceEventId]
            it.key.childId == record.childId && it.successful && it.occurredAt == record.evidenceOccurredAt &&
                grant != null && grant.childId == it.key.childId && grant.ayah == it.key.ayah && grant.occurredAt == it.occurredAt
                && grant.reviewAlgorithmVersion == ReviewEngine.ALGORITHM_VERSION
        } == true
        FamilyChallengeEvidenceKind.PASSAGE -> passageById[record.evidenceEventId]?.let {
            it.childId == record.childId && it.verifiedSuccess && it.occurredAt == record.evidenceOccurredAt
        } == true
    }
    /** Concurrent devices may credit the same due-review slot under different event IDs. */
    fun scoreKey(record: FamilyChallengeContribution): String? {
        if (!validates(record)) return null
        return when (record.kind) {
            FamilyChallengeEvidenceKind.SINGLE_AYAH -> creditByEvent.getValue(record.evidenceEventId).let {
                "recall:${it.childId}:${it.ayah.surah}:${it.ayah.ayah}:${it.creditedRecallCount}"
            }
            FamilyChallengeEvidenceKind.PASSAGE -> "passage:${record.evidenceEventId}"
        }
    }
}

/** A bounded family aggregate. Snapshot import must additionally call validateAgainst(store). */
class FamilyChallengeLedger(
    val familyId: UUID,
    challenges: List<FamilyChallenge> = emptyList(),
    invitations: List<FamilyChallengeInvitation> = emptyList(),
    acceptances: List<FamilyChallengeAcceptance> = emptyList(),
    exits: List<FamilyChallengeExit> = emptyList(),
    cancellations: List<FamilyChallengeCancellation> = emptyList(),
    contributions: List<FamilyChallengeContribution> = emptyList(),
    goalUpdates: List<FamilyChallengeGoalUpdate> = emptyList(),
    deletedChildren: Set<ChildId> = emptySet(),
) {
    val challenges: List<FamilyChallenge> = Collections.unmodifiableList(challenges.toList())
    val invitations: List<FamilyChallengeInvitation> = Collections.unmodifiableList(invitations.toList())
    val acceptances: List<FamilyChallengeAcceptance> = Collections.unmodifiableList(acceptances.toList())
    val exits: List<FamilyChallengeExit> = Collections.unmodifiableList(exits.toList())
    val cancellations: List<FamilyChallengeCancellation> = Collections.unmodifiableList(cancellations.toList())
    val contributions: List<FamilyChallengeContribution> = Collections.unmodifiableList(contributions.toList())
    val goalUpdates: List<FamilyChallengeGoalUpdate> = Collections.unmodifiableList(goalUpdates.toList())
    /** UUIDs only. A deleted participant's alias and evidence references must never return. */
    val deletedChildren: Set<ChildId> = Collections.unmodifiableSet(deletedChildren.toSet())
    private val challengeById = this.challenges.associateBy { it.id }
    private val invitationById = this.invitations.associateBy { it.id }
    private val acceptanceById = this.acceptances.associateBy { it.invitationId }

    init {
        val lists = listOf(this.challenges, this.invitations, this.acceptances, this.exits,
            this.cancellations, this.contributions, this.goalUpdates)
        if (lists.sumOf { it.size.toLong() } + this.deletedChildren.size + requiredTerminalSlots() > FamilyChallenges.MAX_RECORDS) {
            throw FamilyChallengeCapacityException("Private challenge record capacity reached.")
        }
        require(this.invitations.none { it.childId in this.deletedChildren }) {
            "Deleted participants cannot retain private aliases or membership."
        }
        require(challengeById.size == this.challenges.size && invitationById.size == this.invitations.size &&
            acceptanceById.size == this.acceptances.size)
        require(this.exits.distinctBy { it.id }.size == this.exits.size &&
            this.cancellations.distinctBy { it.id }.size == this.cancellations.size &&
            this.goalUpdates.distinctBy { it.id }.size == this.goalUpdates.size &&
            this.contributions.distinctBy { it.key }.size == this.contributions.size)
        val immutableIds = this.challenges.map { it.id } + this.invitations.map { it.id } +
            this.invitations.map { it.consentId } + this.exits.map { it.id } +
            this.cancellations.map { it.id } + this.goalUpdates.map { it.id }
        require(immutableIds.distinct().size == immutableIds.size) { "Challenge record IDs must be unique." }
        require(this.challenges.all { it.familyId == familyId }) { "Challenges cannot cross families." }
        this.invitations.forEach { invite ->
            val challenge = challenge(invite.challengeId)
            require(invite.familyId == familyId && invite.parentId == challenge.ownerParentId)
            require(invite.consentAt >= challenge.createdAt && invite.expiresAt <= challenge.endsAt)
        }
        this.invitations.groupBy { it.challengeId }.values.forEach { group ->
            require(group.distinctBy { it.childId }.size == group.size) { "An exited child cannot be re-invited." }
            require(group.distinctBy { normalizedAlias(it.alias) }.size == group.size) { "Private aliases must be unique." }
            require(group.distinctBy { it.code }.size == group.size)
        }
        this.acceptances.forEach { accepted ->
            val invite = invitation(accepted.invitationId)
            require(accepted.childId == invite.childId && accepted.acceptedAt >= invite.consentAt &&
                accepted.acceptedAt < invite.expiresAt)
        }
        this.exits.forEach { exit ->
            val invite = invitation(exit.invitationId)
            require(exit.childId == invite.childId && exit.occurredAt >= invite.consentAt)
            if (exit.kind == FamilyChallengeExitKind.REVOKED) require(exit.parentId == invite.parentId)
            if (exit.kind == FamilyChallengeExitKind.LEFT) {
                val accepted = requireNotNull(acceptanceById[invite.id])
                require(exit.occurredAt >= accepted.acceptedAt)
            }
        }
        this.cancellations.forEach { cancel ->
            val challenge = challenge(cancel.challengeId)
            require(cancel.parentId == challenge.ownerParentId && cancel.occurredAt >= challenge.createdAt)
        }
        this.goalUpdates.forEach { update ->
            val challenge = challenge(update.challengeId)
            require(update.parentId == challenge.ownerParentId && update.occurredAt >= challenge.createdAt &&
                update.occurredAt < challenge.endsAt)
        }
        this.contributions.forEach { contribution ->
            val invite = invitation(contribution.invitationId)
            val challenge = challenge(invite.challengeId)
            val accepted = requireNotNull(acceptanceById[invite.id]) { "Contribution needs accepted participation." }
            require(contribution.childId == invite.childId && contribution.evidenceOccurredAt >= accepted.acceptedAt &&
                contribution.submittedAt < challenge.endsAt)
            require(challenge.focus == FamilyChallengeFocus.VERIFIED_RECALL ||
                contribution.kind == FamilyChallengeEvidenceKind.PASSAGE)
            // Concurrent offline submissions can arrive after a terminal action. Preserve the
            // immutable reference for reconciliation; terminal membership still prevents access
            // and privateProgress excludes evidence submitted after cancellation.
        }
    }

    fun challenge(id: UUID): FamilyChallenge = requireNotNull(challengeById[id]) { "Challenge does not belong to this family." }
    fun invitation(id: UUID): FamilyChallengeInvitation = requireNotNull(invitationById[id]) { "Invitation is unavailable." }
    fun cancelled(id: UUID): Boolean { challenge(id); return cancellations.any { it.challengeId == id } }
    fun target(id: UUID): Int {
        val accepted = acceptances.filter { invitation(it.invitationId).challengeId == id }
        val proposed = goalUpdates.filter { update -> update.challengeId == id &&
            accepted.none { it.acceptedAt <= update.occurredAt } }
            .maxWithOrNull(compareBy<FamilyChallengeGoalUpdate> { it.occurredAt }.thenBy { it.id.toString() })?.targetCount
            ?: challenge(id).targetCount
        // An offline participant may have accepted without seeing an earlier remote edit.
        // The common goal must never exceed a target anyone explicitly agreed to.
        return minOf(proposed, accepted.minOfOrNull { it.acceptedTargetCount } ?: proposed)
    }

    fun membership(id: UUID, at: Instant): FamilyChallengeMembershipStatus {
        val invite = invitation(id)
        val ownExits = exits.filter { it.invitationId == id }
        return when {
            ownExits.any { it.kind == FamilyChallengeExitKind.REVOKED } -> FamilyChallengeMembershipStatus.REVOKED
            ownExits.any { it.kind == FamilyChallengeExitKind.LEFT } -> FamilyChallengeMembershipStatus.LEFT
            ownExits.isNotEmpty() -> FamilyChallengeMembershipStatus.DECLINED
            acceptanceById[id]?.acceptedAt?.let { it <= at } == true -> FamilyChallengeMembershipStatus.ACTIVE
            at >= invite.expiresAt -> FamilyChallengeMembershipStatus.EXPIRED
            else -> FamilyChallengeMembershipStatus.INVITED
        }
    }

    fun validateAgainst(store: FamilyChallengeEvidenceStore): FamilyChallengeLedger {
        require(contributions.all(store::validates)) { "A challenge score requires its actual stored verified evidence." }
        return this
    }

    /** Privacy withdrawal always has reserved space before optional setup/proof is accepted. */
    fun requiredTerminalSlots(): Int = reservedCounts().let { it[0] + it[1] + it[2] }

    /** Largest exit wire form includes the parent UUID; cancellation and child UUID are fixed. */
    fun requiredTerminalBytes(): Long = reservedCounts().let { it[0] * 77L + it[1] * 56L + it[2] * 16L }

    private fun reservedCounts(): IntArray {
        val ended = exits.map { it.invitationId }.toSet()
        val cancelled = cancellations.map { it.challengeId }.toSet()
        return intArrayOf(invitations.count { it.id !in ended }, challenges.count { it.id !in cancelled },
            invitations.map { it.childId }.distinct().count { it !in deletedChildren })
    }

    internal fun changed(
        challenges: List<FamilyChallenge> = this.challenges,
        invitations: List<FamilyChallengeInvitation> = this.invitations,
        acceptances: List<FamilyChallengeAcceptance> = this.acceptances,
        exits: List<FamilyChallengeExit> = this.exits,
        cancellations: List<FamilyChallengeCancellation> = this.cancellations,
        contributions: List<FamilyChallengeContribution> = this.contributions,
        goalUpdates: List<FamilyChallengeGoalUpdate> = this.goalUpdates,
        deletedChildren: Set<ChildId> = this.deletedChildren,
    ) = FamilyChallengeLedger(familyId, challenges, invitations, acceptances, exits, cancellations,
        contributions, goalUpdates, deletedChildren)

    override fun equals(other: Any?): Boolean = other is FamilyChallengeLedger && familyId == other.familyId &&
        challenges == other.challenges && invitations == other.invitations && acceptances == other.acceptances &&
        exits == other.exits && cancellations == other.cancellations && contributions == other.contributions &&
        goalUpdates == other.goalUpdates && deletedChildren == other.deletedChildren

    override fun hashCode(): Int = listOf(familyId, challenges, invitations, acceptances, exits,
        cancellations, contributions, goalUpdates, deletedChildren).hashCode()
}

data class FamilyChallengePrivateProgress(
    val familyId: UUID, val challengeId: UUID,
    val invitationId: UUID, val childId: ChildId, val alias: String,
    val completed: Int, val target: Int, val membership: FamilyChallengeMembershipStatus,
) { init { FamilyChallenges.validateAlias(alias); require(completed in 0..target && target in 1..FamilyChallenges.MAX_TARGET) } }

/** Cooperative, alias-only progress; no public ranks, winner/loser flags, ages or real-name fields. */
object FamilyChallenges {
    const val MAX_TARGET = 28
    const val MAX_RECORDS = 100_000

    fun validateAlias(alias: String, realChildNames: Set<String> = emptySet()) {
        require(alias == alias.trim() && alias.length in 2..24 && alias.any(Char::isLetter))
        require(alias.all { it.isLetter() || it == ' ' || it == '-' || it == '\'' }) {
            "Use a private alias without email, phone, address or other personal details."
        }
        val normalized = normalizedAlias(alias)
        val words = normalized.split(' ', '-', '\'').filter { it.length >= 2 }.toSet()
        require(realChildNames.none { realName ->
            val name = normalizedAlias(realName)
            normalized == name || name.split(' ', '-', '\'').filter { it.length >= 2 }.any { it in words }
        }) { "A private alias cannot reveal a supplied real child name." }
    }

    /** Random local-family code, never automatically delivered or accepted by a remote account. */
    fun newInvitationCode(): String = ByteArray(32).also(SecureRandom()::nextBytes)
        .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }

    fun create(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Parent, definition: FamilyChallenge): FamilyChallengeLedger {
        require(actor.familyId == ledger.familyId && definition.familyId == ledger.familyId &&
            definition.ownerParentId == actor.parentId)
        ledger.challenges.find { it.id == definition.id }?.let { require(it == definition); return ledger }
        return ledger.changed(challenges = ledger.challenges + definition)
    }

    fun updateGoal(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Parent, update: FamilyChallengeGoalUpdate): FamilyChallengeLedger {
        requireOwner(ledger, actor, update.challengeId)
        require(update.parentId == actor.parentId)
        ledger.goalUpdates.find { it.id == update.id }?.let { require(it == update); return ledger }
        requireOpen(ledger, update.challengeId, update.occurredAt)
        require(ledger.acceptances.none { ledger.invitation(it.invitationId).challengeId == update.challengeId })
        return ledger.changed(goalUpdates = ledger.goalUpdates + update)
    }

    fun invite(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Parent,
        invitation: FamilyChallengeInvitation, existingChildren: Set<ChildId>, realChildNames: Set<String>): FamilyChallengeLedger {
        requireOwner(ledger, actor, invitation.challengeId)
        require(invitation.childId in existingChildren && invitation.familyId == ledger.familyId && invitation.parentId == actor.parentId)
        validateAlias(invitation.alias, realChildNames)
        ledger.invitations.find { it.id == invitation.id }?.let { require(it == invitation); return ledger }
        requireOpen(ledger, invitation.challengeId, invitation.consentAt)
        return ledger.changed(invitations = ledger.invitations + invitation)
    }

    fun accept(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Child,
        invitationId: UUID, opaqueCode: String, at: Instant, acceptedTargetCount: Int): FamilyChallengeLedger {
        val invite = requireChild(ledger, actor, invitationId)
        require(opaqueCode == invite.code) { "The local invitation code does not match this child." }
        val accepted = FamilyChallengeAcceptance(invitationId, actor.childId, at, acceptedTargetCount)
        ledger.acceptances.find { it.invitationId == invitationId }?.let { require(it == accepted); return ledger }
        requireOpen(ledger, invite.challengeId, at)
        require(acceptedTargetCount == ledger.target(invite.challengeId)) { "The displayed goal changed; show it before accepting." }
        require(ledger.membership(invitationId, at) == FamilyChallengeMembershipStatus.INVITED && at >= invite.consentAt)
        return ledger.changed(acceptances = ledger.acceptances + accepted)
    }

    fun leave(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Child, exit: FamilyChallengeExit): FamilyChallengeLedger {
        val invite = requireChild(ledger, actor, exit.invitationId)
        require(exit.childId == actor.childId && exit.kind != FamilyChallengeExitKind.REVOKED && exit.parentId == null)
        ledger.exits.find { it.id == exit.id }?.let { require(it == exit); return ledger }
        val status = ledger.membership(invite.id, exit.occurredAt)
        require(if (exit.kind == FamilyChallengeExitKind.LEFT) status == FamilyChallengeMembershipStatus.ACTIVE
            else status == FamilyChallengeMembershipStatus.INVITED || status == FamilyChallengeMembershipStatus.EXPIRED)
        return ledger.changed(exits = ledger.exits + exit)
    }

    fun revoke(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Parent, exit: FamilyChallengeExit): FamilyChallengeLedger {
        val invite = ledger.invitation(exit.invitationId)
        requireOwner(ledger, actor, invite.challengeId)
        require(exit.childId == invite.childId && exit.kind == FamilyChallengeExitKind.REVOKED && exit.parentId == actor.parentId)
        ledger.exits.find { it.id == exit.id }?.let { require(it == exit); return ledger }
        require(ledger.exits.none { it.invitationId == exit.invitationId }) { "Participation already ended." }
        return ledger.changed(exits = ledger.exits + exit)
    }

    fun cancel(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Parent,
        cancellation: FamilyChallengeCancellation): FamilyChallengeLedger {
        requireOwner(ledger, actor, cancellation.challengeId)
        require(cancellation.parentId == actor.parentId)
        ledger.cancellations.find { it.id == cancellation.id }?.let { require(it == cancellation); return ledger }
        require(!ledger.cancelled(cancellation.challengeId)) { "The challenge was already cancelled." }
        return ledger.changed(cancellations = ledger.cancellations + cancellation)
    }

    fun submitRecall(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Child, invitationId: UUID,
        evidence: RecallEvidence, at: Instant): FamilyChallengeLedger {
        require(evidence.key.childId == actor.childId && evidence.successful) { "Only the child's stored verified recall can contribute." }
        return submit(ledger, actor, FamilyChallengeContribution(invitationId, actor.childId,
            FamilyChallengeEvidenceKind.SINGLE_AYAH, evidence.eventId, evidence.occurredAt, at))
    }

    fun submitPassage(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Child, invitationId: UUID,
        evidence: PassageRecallEvidence, at: Instant): FamilyChallengeLedger {
        require(evidence.childId == actor.childId && evidence.verifiedSuccess) { "Only the child's stored verified passage can contribute." }
        return submit(ledger, actor, FamilyChallengeContribution(invitationId, actor.childId,
            FamilyChallengeEvidenceKind.PASSAGE, evidence.eventId, evidence.occurredAt, at))
    }

    private fun submit(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Child,
        contribution: FamilyChallengeContribution): FamilyChallengeLedger {
        val invite = requireChild(ledger, actor, contribution.invitationId)
        val existing = ledger.contributions.find { it.key == contribution.key }
        if (existing != null) {
            require(existing.kind == contribution.kind && existing.evidenceOccurredAt == contribution.evidenceOccurredAt)
            return ledger // A later retry cannot count the same immutable evidence twice.
        }
        requireOpen(ledger, invite.challengeId, contribution.submittedAt)
        require(ledger.membership(invite.id, contribution.submittedAt) == FamilyChallengeMembershipStatus.ACTIVE)
        return ledger.changed(contributions = ledger.contributions + contribution)
    }

    /** Call after fresh scoped authorization. Historical contributions remain private after exit. */
    fun privateProgress(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor, challengeId: UUID,
        at: Instant, store: FamilyChallengeEvidenceStore): List<FamilyChallengePrivateProgress> {
        require(actor.familyId == ledger.familyId)
        if (actor is FamilyChallengeActor.Parent) requireOwner(ledger, actor, challengeId)
        else {
            actor as FamilyChallengeActor.Child
            require(!ledger.cancelled(challengeId) && ledger.invitations.any { it.challengeId == challengeId && it.childId == actor.childId &&
                ledger.membership(it.id, at) == FamilyChallengeMembershipStatus.ACTIVE }) { "Only active participants can see private family progress." }
        }
        ledger.validateAgainst(store)
        val target = ledger.target(challengeId)
        return ledger.invitations.filter { it.challengeId == challengeId && ledger.acceptances.any { accepted -> accepted.invitationId == it.id } }
            .filter { ledger.membership(it.id, at) == FamilyChallengeMembershipStatus.ACTIVE }
            .sortedBy { normalizedAlias(it.alias) }.map { invite ->
                FamilyChallengePrivateProgress(ledger.familyId, challengeId, invite.id, invite.childId, invite.alias,
                    ledger.contributions.filter { contribution -> contribution.invitationId == invite.id &&
                        contribution.submittedAt <= at &&
                        ledger.cancellations.none { it.challengeId == challengeId && it.occurredAt <= contribution.submittedAt } }
                        .mapNotNull(store::scoreKey).distinct().size.coerceAtMost(target), target,
                    ledger.membership(invite.id, at))
            }
    }

    /** Union of immutable events. An exit or cancellation is never removed by a stale device. */
    fun merge(left: FamilyChallengeLedger, right: FamilyChallengeLedger): FamilyChallengeLedger {
        require(left.familyId == right.familyId)
        val deleted = left.deletedChildren + right.deletedChildren
        val a = forgetChildren(left, deleted)
        val b = forgetChildren(right, deleted)
        return FamilyChallengeLedger(a.familyId,
            union(a.challenges, b.challenges) { it.id },
            union(a.invitations, b.invitations) { it.id },
            unionAcceptances(a.acceptances, b.acceptances),
            union(a.exits, b.exits) { it.id },
            union(a.cancellations, b.cancellations) { it.id },
            unionContributions(a.contributions, b.contributions),
            union(a.goalUpdates, b.goalUpdates) { it.id }, deleted)
    }

    /** A family-owned challenge survives deletion of one child; their personal rows do not. */
    fun forgetChildren(ledger: FamilyChallengeLedger, children: Set<ChildId>): FamilyChallengeLedger {
        val deleted = ledger.deletedChildren + children
        val invitations = ledger.invitations.filter { it.childId !in deleted }
        val remaining = invitations.map { it.id }.toSet()
        return ledger.changed(invitations = invitations,
            acceptances = ledger.acceptances.filter { it.invitationId in remaining },
            exits = ledger.exits.filter { it.invitationId in remaining },
            contributions = ledger.contributions.filter { it.invitationId in remaining },
            deletedChildren = deleted)
    }

    /** Private aliases and tied verified completion only; no public profile or negative score. */
    fun privateLeaderboard(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor, challengeId: UUID,
        at: Instant, store: FamilyChallengeEvidenceStore): List<FamilyChallengePrivateProgress> =
        privateProgress(ledger, actor, challengeId, at, store).sortedWith(
            compareByDescending<FamilyChallengePrivateProgress> { it.completed }
                .thenBy { normalizedAlias(it.alias) })

    private fun requireOwner(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Parent, id: UUID) {
        require(actor.familyId == ledger.familyId && ledger.challenge(id).ownerParentId == actor.parentId) {
            "Only the owner parent can manage this private challenge."
        }
    }
    private fun requireChild(ledger: FamilyChallengeLedger, actor: FamilyChallengeActor.Child, id: UUID): FamilyChallengeInvitation {
        val invite = ledger.invitation(id)
        require(actor.familyId == ledger.familyId && invite.childId == actor.childId) { "A child cannot act for another participant." }
        return invite
    }
    private fun requireOpen(ledger: FamilyChallengeLedger, id: UUID, at: Instant) {
        val challenge = ledger.challenge(id)
        require(!ledger.cancelled(id) && at >= challenge.createdAt && at < challenge.endsAt) { "The challenge is not open." }
    }
    private fun <T, K> union(left: List<T>, right: List<T>, key: (T) -> K): List<T> {
        val records = left.associateBy(key).toMutableMap()
        right.forEach { record ->
            val previous = records[key(record)]
            require(previous == null || previous == record) { "Immutable challenge payload changed." }
            records[key(record)] = record
        }
        return records.entries.sortedBy { it.key.toString() }.map { it.value }
    }
    private fun unionContributions(left: List<FamilyChallengeContribution>, right: List<FamilyChallengeContribution>): List<FamilyChallengeContribution> {
        val records = left.associateBy { it.key }.toMutableMap()
        right.forEach { record ->
            val previous = records[record.key]
            if (previous != null) {
                require(previous.invitationId == record.invitationId && previous.childId == record.childId &&
                    previous.kind == record.kind && previous.evidenceEventId == record.evidenceEventId &&
                    previous.evidenceOccurredAt == record.evidenceOccurredAt) { "Immutable challenge evidence changed." }
                records[record.key] = if (previous.submittedAt <= record.submittedAt) previous else record
            } else records[record.key] = record
        }
        return records.toSortedMap().values.toList()
    }
    private fun unionAcceptances(left: List<FamilyChallengeAcceptance>, right: List<FamilyChallengeAcceptance>): List<FamilyChallengeAcceptance> {
        val records = left.associateBy { it.invitationId }.toMutableMap()
        right.forEach { record ->
            val previous = records[record.invitationId]
            require(previous == null || previous.childId == record.childId) { "Accepted participant identity changed." }
            // Acceptance is a membership fact, not immutable score evidence. Concurrent local
            // acknowledgements agree on the earliest valid start; exits still dominate them.
            records[record.invitationId] = if (previous == null) record else record.copy(
                acceptedAt = minOf(previous.acceptedAt, record.acceptedAt),
                acceptedTargetCount = minOf(previous.acceptedTargetCount, record.acceptedTargetCount))
        }
        return records.entries.sortedBy { it.key.toString() }.map { it.value }
    }
}

private fun normalizedAlias(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
    .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
    .lowercase(Locale.ROOT).trim().replace(Regex("\\s+"), " ")

private fun challengeTime(value: Instant) {
    require(value >= Instant.EPOCH && value <= Instant.ofEpochMilli(Long.MAX_VALUE) && value.nano % 1_000_000 == 0)
}

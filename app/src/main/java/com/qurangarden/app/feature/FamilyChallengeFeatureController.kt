package com.qurangarden.app.feature

import android.os.SystemClock
import com.qurangarden.app.data.FamilyChallengeRepository
import com.qurangarden.app.data.ParentOperationRejectedException
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.core.journey.FamilyChallenges
import com.qurangarden.core.journey.FamilyChallengeCapacityException
import com.qurangarden.core.model.ChildId
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Parent PIN requests are immutable; repository guards recheck the live family and child at commit. */
class FamilyChallengeFeatureController(
    private val database: QuranGardenDatabase,
    private val repository: FamilyChallengeRepository,
    private val coroutineScope: CoroutineScope,
    private val appState: () -> AppState,
    private val isForeground: () -> Boolean,
    private val isParentAuthorized: () -> Boolean,
    private val parentAuthorizationDeadline: () -> Long,
    private val requestParentConfirmation: (FamilyChallengeConfirmationRequest) -> Unit,
    private val notice: (UiNotice) -> Unit,
    private val clock: Clock = Clock.systemUTC(),
) : FamilyChallengePanelActions {
    private val mutable = MutableStateFlow(FamilyChallengeFeatureState())
    val state: StateFlow<FamilyChallengeFeatureState> = mutable.asStateFlow()
    private val mutationMutex = Mutex()
    @Volatile private var familyEpoch = 0L
    @Volatile private var familyId: UUID? = null

    /** Called before background, child switch, restore/sync and revoked parent authorization. */
    fun invalidate() {
        familyEpoch = Math.addExact(familyEpoch, 1)
        familyId = null
        mutable.value = FamilyChallengeFeatureState()
    }

    suspend fun refresh() {
        val current = appState()
        val child = current.child ?: run { mutable.value = FamilyChallengeFeatureState(); return }
        if (!isForeground() || current.loading || current.fatalStorageError || !current.pinReady) return
        val epoch = familyEpoch
        val identity = withContext(Dispatchers.IO) { UUID.fromString(database.syncDao().identity().familyId) }
        if (epoch != familyEpoch || current.securityEpoch != appState().securityEpoch ||
            child.id != appState().selectedChildId || !isForeground()) return
        familyId = identity
        val scope = FamilyChallengePanelScope(identity, ChildId.parse(child.id), current.securityEpoch, epoch)
        val guard = readGuard(scope)
        val stored = repository.state(identity, child.id, guard)
        guard()
        val parent = appState().parentOpen && isParentAuthorized()
        val projected = FamilyChallengeProjection.prepare(stored, scope, clock.instant(), parent,
            appState().profiles.map { it.name }.toSet())
        guard()
        val parentPanel = projected.parent
        mutable.update { previous ->
            projected.copy(busy = previous.busy, confirmation = previous.confirmation?.takeIf {
                it.scope == scope && parent && parentPanel != null && it.command.matches(parentPanel, parentPanel.now)
            })
        }
    }

    private fun currentItem(scope: FamilyChallengePanelScope, id: UUID): FamilyChallengePanelItem? =
        mutable.value.parent?.takeIf { it.scope == scope }?.items?.singleOrNull { it.challenge.id == id }

    private fun request(scope: FamilyChallengePanelScope, command: FamilyChallengeParentCommand) {
        val current = appState()
        if (current.busy || mutable.value.busy || !FamilyChallengeAccess.canManage(current, scope, isForeground(), isParentAuthorized())) return
        val panel = mutable.value.parent?.takeIf { it.scope == scope } ?: return
        if (!command.matches(panel, clock.instant())) { notice(UiNotice.CHALLENGE_UNAVAILABLE); return }
        val request = FamilyChallengeConfirmationRequest(scope, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            command, minOf(parentAuthorizationDeadline(), SystemClock.elapsedRealtime() + 180_000))
        mutable.update { it.copy(confirmation = request) }
        requestParentConfirmation(request)
    }

    override fun requestCreateFamilyChallenge(scope: FamilyChallengePanelScope, draft: FamilyChallengeDraft) =
        request(scope, FamilyChallengeParentCommand.Create(draft))

    override fun requestFamilyChallengeInviteConsent(scope: FamilyChallengePanelScope, challengeId: UUID, proposedAlias: String) {
        val item = currentItem(scope, challengeId) ?: return
        if (runCatching { FamilyChallenges.validateAlias(proposedAlias, appState().profiles.map { it.name }.toSet()) }.isFailure) {
            notice(UiNotice.CHALLENGE_UNAVAILABLE); return
        }
        request(scope, FamilyChallengeParentCommand.Invite(item.challenge, item.targetCount, proposedAlias))
    }

    override fun requestFamilyChallengeGoalUpdate(scope: FamilyChallengePanelScope, challengeId: UUID, targetCount: Int) {
        val item = currentItem(scope, challengeId) ?: return
        if (targetCount !in 1..FamilyChallenges.MAX_TARGET) return
        request(scope, FamilyChallengeParentCommand.UpdateGoal(item.challenge, item.targetCount, targetCount))
    }

    override fun requestFamilyChallengeRevoke(scope: FamilyChallengePanelScope, invitationId: UUID) {
        val item = mutable.value.parent?.takeIf { it.scope == scope }?.items?.singleOrNull { it.invitation?.id == invitationId } ?: return
        request(scope, FamilyChallengeParentCommand.Revoke(item.challenge, checkNotNull(item.invitation)))
    }

    override fun requestFamilyChallengeCancel(scope: FamilyChallengePanelScope, challengeId: UUID) {
        currentItem(scope, challengeId)?.let { request(scope, FamilyChallengeParentCommand.Cancel(it.challenge)) }
    }

    /** Only the fresh PIN owner calls this; its gate/nonce/deadline guard runs inside the transaction. */
    suspend fun commitParent(request: FamilyChallengeConfirmationRequest, verifiedUntil: Long, gateGuard: () -> Unit) {
        val scope = request.scope
        val guard = {
            gateGuard()
            if (familyId != scope.familyId || familyEpoch != scope.familyEpoch ||
                SystemClock.elapsedRealtime() >= verifiedUntil ||
                !request.canCommit(appState(), isForeground(), isParentAuthorized(), SystemClock.elapsedRealtime(), clock.instant()))
                throw ParentOperationRejectedException()
        }
        guard()
        val at = Instant.ofEpochMilli(clock.millis())
        when (val command = request.command) {
            is FamilyChallengeParentCommand.Create -> repository.create(scope.familyId, scope.childId.toString(), request.mutationId,
                command.draft.focus, command.draft.durationDays, command.draft.targetCount, at, guard)
            is FamilyChallengeParentCommand.Invite -> repository.invite(scope.familyId, scope.childId.toString(), command.challenge.id,
                request.mutationId, request.consentId, command.alias, command.displayedTarget, at, guard)
            is FamilyChallengeParentCommand.UpdateGoal -> repository.updateGoal(scope.familyId, scope.childId.toString(), command.challenge.id,
                request.mutationId, command.target, command.displayedTarget, at, guard)
            is FamilyChallengeParentCommand.Revoke -> repository.revoke(scope.familyId, scope.childId.toString(), command.invitation.id,
                request.mutationId, at, guard)
            is FamilyChallengeParentCommand.Cancel -> repository.cancel(scope.familyId, scope.childId.toString(), command.challenge.id,
                request.mutationId, at, guard)
        }
        mutable.update { if (it.confirmation == request) it.copy(confirmation = null) else it }
    }

    override fun acceptFamilyChallenge(scope: FamilyChallengePanelScope, invitationId: UUID,
        localOpaqueCode: String, displayedTargetCount: Int) {
        if (mutable.value.child?.items?.singleOrNull { it.invitation?.id == invitationId }?.aliasNeedsParentReview != false) return
        mutate(scope) { guard, at ->
            repository.accept(scope.familyId, scope.childId.toString(), invitationId, localOpaqueCode, displayedTargetCount, at, guard)
        }
    }
    override fun declineFamilyChallenge(scope: FamilyChallengePanelScope, invitationId: UUID) = mutate(scope) { guard, at ->
        repository.decline(scope.familyId, scope.childId.toString(), invitationId, UUID.randomUUID(), at, guard)
    }
    override fun leaveFamilyChallenge(scope: FamilyChallengePanelScope, invitationId: UUID) = mutate(scope) { guard, at ->
        repository.leave(scope.familyId, scope.childId.toString(), invitationId, UUID.randomUUID(), at, guard)
    }
    override fun submitStoredFamilyChallengeEvidence(scope: FamilyChallengePanelScope, invitationId: UUID) = mutate(scope) { guard, at ->
        repository.submitStoredEvidence(scope.familyId, scope.childId.toString(), invitationId, at, guard)
    }

    private fun mutate(scope: FamilyChallengePanelScope, block: suspend (() -> Unit, Instant) -> Unit) {
        if (appState().busy || mutable.value.busy || !FamilyChallengeAccess.canParticipate(appState(), scope, isForeground())) return
        coroutineScope.launch {
            mutationMutex.withLock {
                mutable.update { it.copy(busy = true) }
                val guard = {
                    if (familyId != scope.familyId || familyEpoch != scope.familyEpoch ||
                        !FamilyChallengeAccess.canParticipate(appState(), scope, isForeground())) throw ParentOperationRejectedException()
                }
                try {
                    guard(); block(guard, Instant.ofEpochMilli(clock.millis())); refresh(); notice(UiNotice.SAVED)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: ParentOperationRejectedException) { invalidate(); notice(UiNotice.CHALLENGE_UNAVAILABLE) }
                catch (_: FamilyChallengeCapacityException) { refresh(); notice(UiNotice.CHALLENGE_SHARING_DEFERRED) }
                catch (_: IllegalArgumentException) { refresh(); notice(UiNotice.CHALLENGE_UNAVAILABLE) }
                catch (_: IllegalStateException) { invalidate(); notice(UiNotice.SOURCE_ERROR) }
                finally { mutable.update { it.copy(busy = false) } }
            }
        }
    }

    private fun readGuard(scope: FamilyChallengePanelScope): () -> Unit = {
        val current = appState()
        if (!isForeground() || current.loading || current.fatalStorageError || !current.pinReady ||
            familyId != scope.familyId || familyEpoch != scope.familyEpoch ||
            current.child?.id != scope.childId.toString() || current.selectedChildId != scope.childId.toString() ||
            current.securityEpoch != scope.securityEpoch)
            throw ParentOperationRejectedException()
    }
}

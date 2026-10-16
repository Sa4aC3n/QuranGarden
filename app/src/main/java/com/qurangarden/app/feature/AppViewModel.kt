package com.qurangarden.app.feature

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qurangarden.app.BuildConfig
import com.qurangarden.app.data.AppDatabase
import com.qurangarden.app.data.ChildRecord
import com.qurangarden.app.data.PinVault
import com.qurangarden.app.data.PinVaultException
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.app.data.ParentOperationRejectedException
import com.qurangarden.app.data.SessionRecord
import com.qurangarden.app.data.PassageRecallRepository
import com.qurangarden.app.data.ParentReportRepository
import com.qurangarden.app.data.ExerciseAttemptRepository
import com.qurangarden.app.data.ParentRewardRepository
import com.qurangarden.app.data.FamilyChallengeRepository
import com.qurangarden.app.data.GardenCustomizationWriteResult
import com.qurangarden.app.data.GardenCustomizationRepository
import com.qurangarden.app.data.ChildAudioReaderRepository
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.AndroidAyahAudio
import com.qurangarden.app.quran.AudioAvailability
import com.qurangarden.app.quran.AudioPlaybackError
import com.qurangarden.app.quran.AyahAudioState
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.learning.ParentPinGate
import com.qurangarden.core.learning.ParentPinHasher
import com.qurangarden.core.learning.PinCredential
import com.qurangarden.core.learning.PinThrottle
import com.qurangarden.core.learning.PinThrottleState
import com.qurangarden.core.learning.QgmmStep
import com.qurangarden.core.learning.SessionEvidence
import com.qurangarden.core.learning.SessionMachine
import com.qurangarden.core.learning.SessionState
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.ChildSettings
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.learning.GardenMap
import com.qurangarden.core.learning.GardenMilestoneEvents
import com.qurangarden.core.learning.GardenSourceSections
import com.qurangarden.core.learning.LearningExerciseKind
import com.qurangarden.core.learning.LearningExerciseResult
import com.qurangarden.core.learning.LearningExercisePreparation
import com.qurangarden.core.learning.LearningExercises
import com.qurangarden.core.learning.ParentRewardDraft
import com.qurangarden.core.learning.ParentRewardDecisionKind
import com.qurangarden.core.learning.ParentRewardRedemptionStatus
import com.qurangarden.core.learning.GardenCustomizationRequest
import com.qurangarden.core.learning.GardenCustomizationSelection
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.audio.RepetitionMode
import com.qurangarden.core.settings.ReadingPreferences
import com.qurangarden.core.settings.InlineMeaningPreferences
import com.qurangarden.core.content.ReviewedContentUse
import com.qurangarden.core.journey.FamilyChallengeCapacityException
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.journey.HabitAnchorType
import com.qurangarden.core.journey.JourneyType
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Authorization, lifecycle and persisted child flows; composables only request actions. */
class AppViewModel(application: Application) : AndroidViewModel(application), AppActions {
    private val database = AppDatabase.create(application)
    private val repository = QuranGardenRepository(database)
    private val passageRepository = PassageRecallRepository(database)
    private val exerciseRepository = ExerciseAttemptRepository(database)
    private val parentReports = ParentReportRepository(database)
    private val parentRewards = ParentRewardRepository(database)
    private val gardenCustomization = GardenCustomizationRepository(database)
    private val childAudioReaders = ChildAudioReaderRepository(database)
    private val vault = PinVault(application)
    private val preferences = AppPreferences(application)
    private val provider = AndroidQuranProvider(application.assets)
    private val audio = AndroidAyahAudio(application)
    private val pinHasher = ParentPinHasher()
    private val pinGate = ParentPinGate(pinHasher)
    private val clock: Clock = Clock.systemUTC()
    private val actionMutex = Mutex()
    private val pinMutex = Mutex()
    private val mutableState = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = mutableState.asStateFlow()

    private var credential: PinCredential? = null
    private var throttle = PinThrottleState()
    @Volatile private var securityGeneration = 0L
    @Volatile private var parentAuthorizedUntil = 0L
    @Volatile private var gateRequest: GateRequest? = null
    @Volatile private var foreground = false
    @Volatile private var parentReportGeneration = 0L
    private var parentExpiryJob: Job? = null
    private var gardenSections: GardenSourceSections? = null
    private val contentFeatures: ContentFeatureController = ContentFeatureController(application, database, viewModelScope,
        { mutableState.value }, audio, ::extendedParentAuthorized, { foreground }, ::startSession,
        { notice(UiNotice.SOURCE_ERROR) }, ::openParent, ::startPassage)
    private val familyChallenges = FamilyChallengeFeatureController(database,
        FamilyChallengeRepository(database, database.familyChallengeDao()), viewModelScope,
        { mutableState.value }, { foreground }, ::extendedParentAuthorized, { parentAuthorizedUntil },
        { confirmation ->
            mutableState.update { it.copy(familyChallenges = it.familyChallenges.copy(confirmation = confirmation)) }
            requestGate(GateRequest(GateAction.VERIFY_FAMILY_CHALLENGE,
                childId = confirmation.scope.childId.toString(), generation = securityGeneration,
                familyChallengeNonce = confirmation.nonce))
        }, ::notice, clock)
    private val backups: BackupFeatureController = BackupFeatureController(application, database, viewModelScope,
        { mutableState.value.catalog }, ::extendedParentAuthorized, ::openParent,
        { actionMutex.withLock {
            val profiles = repository.listChildren()
            val selected = mutableState.value.selectedChildId?.takeIf { id -> profiles.any { it.id == id } }
                ?: profiles.firstOrNull()?.id
            preferences.selectChild(selected)
            refreshSelected(profiles, selected, false)
            contentFeatures.refreshReminderSchedules()
        } }, { mutableState.value.securityEpoch })
    val documentRequests = backups.documentRequests

    init {
        viewModelScope.launch {
            actionMutex.withLock {
                try {
                    loadLocalState()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    failStorage(failure)
                }
            }
        }
        viewModelScope.launch {
            contentFeatures.state.collect { content -> mutableState.update { it.copy(content = content) } }
        }
        viewModelScope.launch {
            familyChallenges.state.collect { challenges -> mutableState.update { it.copy(familyChallenges = challenges) } }
        }
        viewModelScope.launch {
            backups.state.collect { backup -> mutableState.update { it.copy(backup = backup) } }
        }
        viewModelScope.launch {
            backups.authState.collect { auth -> mutableState.update { it.copy(cloudAuth = auth) } }
        }
        viewModelScope.launch {
            audio.state.collect { playback -> mutableState.update {
                it.copy(audio = if (it.sourceUnavailable) unavailableAudio() else playback)
            } }
        }
        viewModelScope.launch {
            while (true) {
                delay(60_000)
                updateTime()
            }
        }
    }

    /** Called only under actionMutex; one authoritative reload, without recreating collectors. */
    private suspend fun loadLocalState() {
        credential = null
        throttle = PinThrottleState()
        // Await Room and the authenticated existing vault before considering onboarding.
        val profiles = repository.listChildren()
        val preference = preferences.read()
        val encryptedMetadata = withContext(Dispatchers.IO) { vault.read() }
        if (encryptedMetadata == null && profiles.isNotEmpty()) {
            throw PinVaultException("Existing family data has no parent credential.")
        }
        encryptedMetadata?.let(::loadCredential)
        val source = provider.load()
        mutableState.update { current -> current.copy(
            profiles = profiles, language = preference.language,
            readingPreferences = preference.readingPreferences,
            inlineMeaningPreferences = preference.inlineMeaningPreferences,
            pinReady = credential != null,
            catalog = (source as? QuranLoadResult.Available)?.catalog,
            sourceUnavailable = source is QuranLoadResult.Unavailable,
        ) }
        if (source is QuranLoadResult.Available) {
            gardenSections = source.sections
            contentFeatures.initialize(source.catalog, source.sections)
        }
        backups.initialize()
        val selected = preference.selectedChildId?.takeIf { id -> profiles.any { it.id == id } }
            ?: profiles.firstOrNull()?.id
        if (selected != preference.selectedChildId) preferences.selectChild(selected)
        refreshSelected(profiles, selected, false)
        // All authoritative family, credential and selected configuration reads succeeded.
        // Neither startup nor recovery restores a parent grant or resumes child playback.
        mutableState.update { it.copy(loading = false, fatalStorageError = false,
            storageDiagnostic = null, parentOpen = false, notice = null) }
        familyChallenges.refresh()
    }

    override fun retryLocalStorage() {
        val current = mutableState.value
        if (!foreground || !current.fatalStorageError || current.busy || current.loading) return
        if (!mutableState.compareAndSet(current, current.copy(loading = true, busy = true))) return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            actionMutex.withLock {
                if (!foreground) {
                    mutableState.update { it.copy(loading = false, busy = false) }
                    return@withLock
                }
                try {
                    invalidateParent()
                    mutableState.update { it.copy(settingsOpen = false, sessionVisible = false,
                        content = ContentFeatureState(), backup = BackupSyncPanelModel(), cloudAuth = SupabaseAuthPanelModel()) }
                    loadLocalState()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    failStorage(failure)
                } finally {
                    mutableState.update { it.copy(busy = false) }
                }
            }
        }
    }

    override fun setLanguage(language: String) = action {
        if (language != "ar" && language != "en") return@action
        preferences.setLanguage(language)
        mutableState.update { it.copy(language = language) }
        contentFeatures.refreshChild()
    }

    override fun advanceFirstRun() {
        if (!foreground || !canNavigate() || credential != null || mutableState.value.pinReady) return
        mutableState.update { it.copy(firstRunStep = when (it.firstRunStep) {
            FirstRunStep.WELCOME -> FirstRunStep.PARENT_INTRO
            FirstRunStep.PARENT_INTRO -> FirstRunStep.PIN
            FirstRunStep.PIN -> FirstRunStep.PIN
        }) }
    }

    override fun backFirstRun() {
        if (!foreground || !canNavigate() || credential != null || mutableState.value.pinReady) return
        mutableState.update { it.copy(firstRunStep = when (it.firstRunStep) {
            FirstRunStep.WELCOME -> FirstRunStep.WELCOME
            FirstRunStep.PARENT_INTRO -> FirstRunStep.WELCOME
            FirstRunStep.PIN -> FirstRunStep.PARENT_INTRO
        }) }
    }

    override fun openReadingSettings() {
        if (!canNavigate() || !foreground || mutableState.value.gateAction != null) return
        if (!mutableState.value.pinReady || mutableState.value.profileCreate != null) return
        val current = mutableState.value
        if (current.passageRecall != null) return
        if (current.practice != null) return
        if (current.sessionVisible && current.session?.step in setOf(QgmmStep.RECALL.name, QgmmStep.CONNECT.name)) return
        contentFeatures.closeGuidedAudio()
        contentFeatures.closeCompanion()
        audio.stop()
        mutableState.update { it.copy(settingsOpen = true) }
    }

    override fun updateReadingPreferences(preferences: ReadingPreferences) = action {
        if (!mutableState.value.settingsOpen || !foreground) return@action
        this@AppViewModel.preferences.setReadingPreferences(preferences)
        mutableState.update { it.copy(readingPreferences = preferences) }
    }

    override fun updateInlineMeaningPreferences(scope: InlineMeaningScope, preferences: InlineMeaningPreferences) = action {
        if (!InlineMeaningAccess.canShow(mutableState.value, scope, foreground)) return@action
        this@AppViewModel.preferences.setInlineMeaningPreferences(preferences) {
            if (!InlineMeaningAccess.canShow(mutableState.value, scope, foreground))
                throw ParentOperationRejectedException()
        }
        mutableState.update { it.copy(inlineMeaningPreferences = preferences) }
    }

    override fun retryInlineMeanings(scope: InlineMeaningScope) {
        if (!canNavigate() || !InlineMeaningAccess.canShow(mutableState.value, scope, foreground)) return
        contentFeatures.retryInlineMeanings(scope)
    }

    override fun isInlineMeaningSourceAllowed(scope: InlineMeaningScope, url: String): Boolean =
        InlineMeaningAccess.canOpenSource(mutableState.value, scope, url, foreground)

    override fun openSourceMeaning(scope: InlineMeaningScope) {
        if (!canNavigate() || !InlineMeaningAccess.canShow(mutableState.value, scope, foreground)) return
        mutableState.update { it.copy(sourceMeaningOverlay = scope) }
        contentFeatures.showMeaning(scope.ayah)
    }

    override fun closeSourceMeaning(scope: InlineMeaningScope) {
        mutableState.update { if (it.sourceMeaningOverlay == scope) it.copy(sourceMeaningOverlay = null) else it }
        contentFeatures.refreshInlineMeanings()
    }

    override fun isSourceMeaningLinkAllowed(scope: InlineMeaningScope, url: String): Boolean {
        val current = mutableState.value
        if (current.sourceMeaningOverlay != scope ||
            !InlineMeaningAccess.canShow(current.copy(sourceMeaningOverlay = null), scope, foreground)) return false
        val panel = contentFeatures.inlineMeaningFor(scope) ?: return false
        return listOfNotNull(panel.arabicOriginal.provenance, panel.englishTranslation.provenance)
            .any { url == it.sourceUrl || url == it.rightsUrl }
    }

    override fun saveParentReward(scope: RewardsScope, draft: ParentRewardDraft) = rewardAction {
        if (!mayManageRewards(scope)) return@rewardAction
        parentRewards.saveDefinition(scope.childId.toString(), UUID.randomUUID(), draft,
            Instant.ofEpochMilli(clock.millis()), rewardParentGuard(scope))
        refreshRewards()
        notice(UiNotice.SAVED)
    }

    override fun archiveParentReward(scope: RewardsScope, rewardId: UUID) = rewardAction {
        if (!mayManageRewards(scope)) return@rewardAction
        parentRewards.archive(scope.childId.toString(), rewardId, Instant.ofEpochMilli(clock.millis()), rewardParentGuard(scope))
        refreshRewards()
        notice(UiNotice.SAVED)
    }

    override fun requestReward(scope: RewardsScope, rewardId: UUID) = rewardAction {
        if (!ParentRewardAccess.canRequest(mutableState.value, scope, foreground)) return@rewardAction
        val wallet = mutableState.value.rewards?.wallet ?: return@rewardAction
        // A delayed repeat callback cannot reserve a second copy of the same pending option.
        if (wallet.redemptions.any { it.rewardId == rewardId && wallet.status(it.id) in setOf(
                ParentRewardRedemptionStatus.PENDING_PARENT, ParentRewardRedemptionStatus.APPROVED,
                ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW) }) return@rewardAction
        parentRewards.request(scope.childId.toString(), rewardId, UUID.randomUUID(), Instant.ofEpochMilli(clock.millis())) {
            if (!ParentRewardAccess.canRequest(mutableState.value, scope, foreground))
                throw ParentOperationRejectedException()
        }
        refreshRewards()
        notice(UiNotice.SAVED)
    }

    override fun requestParentRewardConfirmation(scope: RewardsScope, redemptionId: UUID) =
        openRewardGate(scope, redemptionId, ParentRewardDecisionKind.APPROVE)

    override fun requestParentRewardDelivery(scope: RewardsScope, redemptionId: UUID) =
        openRewardGate(scope, redemptionId, ParentRewardDecisionKind.DELIVER)

    override fun cancelReward(scope: RewardsScope, redemptionId: UUID) = rewardAction {
        if (!mayManageRewards(scope)) return@rewardAction
        parentRewards.cancel(scope.childId.toString(), redemptionId, UUID.randomUUID(),
            Instant.ofEpochMilli(clock.millis()), rewardParentGuard(scope))
        refreshRewards()
        notice(UiNotice.SAVED)
    }

    private fun openRewardGate(scope: RewardsScope, redemptionId: UUID, kind: ParentRewardDecisionKind) {
        if (!canNavigate() || !mayManageRewards(scope)) return
        val wallet = mutableState.value.rewards?.wallet ?: return
        val redemption = wallet.redemptions.firstOrNull { it.id == redemptionId } ?: return
        val required = if (kind == ParentRewardDecisionKind.APPROVE) ParentRewardRedemptionStatus.PENDING_PARENT
            else ParentRewardRedemptionStatus.APPROVED
        if (wallet.status(redemptionId) != required) { notice(UiNotice.REWARD_UNAVAILABLE); return }
        val request = RewardConfirmationRequest(scope, UUID.randomUUID(), UUID.randomUUID(), redemption, kind,
            minOf(parentAuthorizedUntil, SystemClock.elapsedRealtime() + PARENT_SESSION_MILLIS))
        mutableState.update { it.copy(rewardConfirmation = request) }
        requestGate(GateRequest(request.gateAction, childId = scope.childId.toString(), generation = securityGeneration,
            rewardNonce = request.nonce))
    }

    private fun mayManageRewards(scope: RewardsScope): Boolean =
        extendedParentAuthorized() && ParentRewardAccess.canManage(mutableState.value, scope, foreground)

    private fun rewardParentGuard(scope: RewardsScope): () -> Unit = {
        if (!mayManageRewards(scope)) throw ParentOperationRejectedException()
    }

    private fun rewardAction(block: suspend () -> Unit) = action {
        try { block() }
        catch (rejected: ParentOperationRejectedException) { throw rejected }
        catch (_: IllegalArgumentException) { refreshRewards(); notice(UiNotice.REWARD_UNAVAILABLE) }
        catch (_: IllegalStateException) { refreshRewards(); notice(UiNotice.REWARD_UNAVAILABLE) }
    }

    override fun chooseGardenCustomization(request: GardenCustomizationRequest) = action {
        val current = mutableState.value
        if (!mayCustomizeGarden(current, request)) return@action
        val selection = request.selectionFor(current.child?.id?.let(ChildId::parse), current.securityEpoch,
            current.gardenMap, foreground)
        val written = gardenCustomization.trySelectCustomization(request.childId.toString(), selection.selectedRuleId,
            Instant.ofEpochMilli(clock.millis())) {
            if (!mayCustomizeGarden(mutableState.value, request)) throw ParentOperationRejectedException()
        }
        val persisted = GardenCustomizationSelection(request.childId, written.selectedRuleId)
        mutableState.update { if (it.selectedChildId == request.childId.toString() && it.securityEpoch == request.securityEpoch)
            it.copy(gardenCustomizationSelection = persisted) else it }
        notice(if (written is GardenCustomizationWriteResult.Saved) UiNotice.SAVED else UiNotice.CUSTOMIZATION_UNAVAILABLE)
    }

    override fun chooseAudioReader(request: ParentAudioReaderRequest) = action {
        fun allowed(): Boolean = extendedParentAuthorized() && ParentAudioReaderAccess.maySelect(
            mutableState.value, request, foreground, contentFeatures.availableReaders())
        if (!allowed()) return@action
        val current = mutableState.value.selectedConfiguration?.audioReaderSelection?.reader
            ?: com.qurangarden.core.audio.AudioReader.DEFAULT
        if (current == request.reader) return@action
        // Revoke all old playback continuations before persisting this explicit parent choice.
        audio.stop()
        contentFeatures.stop()
        val prepared = commitParentAudioReaderChange(request, childAudioReaders, clock.instant(), {
            if (!allowed()) throw ParentOperationRejectedException()
        }, { saved ->
            mutableState.update { it.withSavedAudioReader(request, saved) }
        }, { contentFeatures.refreshSelectedAudioReader() })
        // No full family refresh is needed for one reader preference. Optional source
        // preparation cannot turn this action into an unrelated storage fatal screen.
        if (allowed()) notice(if (prepared) UiNotice.SAVED else UiNotice.SOURCE_ERROR)
    }

    private fun mayCustomizeGarden(current: AppState, request: GardenCustomizationRequest): Boolean =
        !current.parentOpen && current.gateAction == null && !current.settingsOpen && !current.sessionVisible &&
            current.passageRecall == null && current.practice == null && current.content.guidedAudio == null &&
            current.content.companion == null && current.content.journeyMeanings == null &&
            current.content.reviewedCard == null &&
            current.tab in setOf(ChildTab.BAG, ChildTab.GARDEN) &&
            request.canApply(current.child?.id?.let(ChildId::parse), current.securityEpoch, current.gardenMap, foreground)

    override fun setupPin(pin: String, confirmation: String) = action {
        if (credential != null || mutableState.value.pinReady) return@action
        if (!foreground || mutableState.value.firstRunStep != FirstRunStep.PIN) return@action
        if (!validPin(pin) || !validPin(confirmation)) { notice(UiNotice.INVALID_PIN); return@action }
        if (pin != confirmation) { notice(UiNotice.PIN_MISMATCH); return@action }
        val generation = securityGeneration
        val characters = pin.toCharArray()
        val newCredential = try {
            withContext(Dispatchers.IO) { pinMutex.withLock { pinHasher.hash(characters) } }
        } finally { characters.fill('\u0000') }
        if (generation != securityGeneration) return@action
        withContext(Dispatchers.IO) { vault.write(serializeCredential(newCredential, PinThrottleState())) }
        credential = newCredential
        throttle = PinThrottleState()
        mutableState.update { it.copy(pinReady = true) }
        if (generation == securityGeneration) grantParent()
    }

    override fun addChild(name: String, age: AgeBand) = action {
        if (!guardParent()) return@action
        if (name.trim().isEmpty() || name.trim().length > 40 || name.trim().any(Char::isISOControl)) { notice(UiNotice.INVALID_PROFILE); return@action }
        val child = repository.createChild(name, age, commitGuard = parentCommitGuard())
        preferences.selectChild(child.id)
        refreshSelected(repository.listChildren(), child.id, false)
        invalidateParent()
        notice(UiNotice.SAVED)
    }

    override fun requestAddChild() = action {
        if (!guardParent()) return@action
        audio.stop()
        contentFeatures.stop()
        mutableState.update { it.copy(profileCreate = newChildRequest(it.securityEpoch),
            profileEdit = null, deleteChildId = null, settingsOpen = false, notice = null) }
    }

    override fun cancelAddChild(requestId: String) {
        // Deliberately remains available while a save is busy; its live guard then rejects commit.
        mutableState.update { if (it.profileCreate?.requestId == requestId) it.copy(profileCreate = null) else it }
    }

    override fun createChildProfileAndPlan(childId: String, name: String, age: AgeBand, dailyAyahs: Int,
        uiLanguage: AppLanguage?, avatarRef: String?, plan: MemorizationPlan?, securityEpoch: Int,
        requestId: String) = action {
        val request = mutableState.value.activeChildCreation ?: return@action
        if (!request.canCommit(mutableState.value, childId, securityEpoch, requestId) || !guardParent()) return@action
        val catalog = mutableState.value.catalog
        if (plan != null && catalog == null) { notice(UiNotice.SOURCE_ERROR); return@action }
        if (name.trim().isEmpty() || name.trim().length > 40 || name.trim().any(Char::isISOControl) ||
            dailyAyahs !in 1..10 || avatarRef != null && avatarRef !in ChildSettings.SUPPORTED_AVATAR_REFS ||
            plan != null && plan.childId.toString() != childId) {
            notice(UiNotice.INVALID_PROFILE); return@action
        }
        try { plan?.validateCanonicalAyahs(checkNotNull(catalog)) }
        catch (_: IllegalArgumentException) { notice(UiNotice.INVALID_PROFILE); return@action }
        val settings = if (uiLanguage == null && avatarRef == null) null
            else ChildSettings(ChildId.parse(childId), uiLanguage, avatarRef, clock.instant())
        val liveGuard = parentCommitGuard()
        val created = repository.createChildProfileAndPlan(childId, name, age, dailyAyahs, settings, plan, catalog) {
            liveGuard()
            if (!request.canCommit(mutableState.value, childId, securityEpoch, requestId)) {
                throw CancellationException("Child setup was cancelled.")
            }
        }
        // The UUID is now occupied; retrying this draft can never insert a duplicate profile.
        mutableState.update { if (it.profileCreate == request) it.copy(profileCreate = null) else it }
        preferences.selectChild(created.child.id)
        refreshSelected(repository.listChildren(), created.child.id, false)
        invalidateParent()
        mutableState.update { it.copy(tab = ChildTab.GARDEN, selectedSurah = null) }
        notice(UiNotice.SAVED)
    }

    override fun selectChild(id: String) = action {
        audio.stop()
        val profiles = repository.listChildren()
        if (profiles.none { it.id == id }) { notice(UiNotice.INVALID_PROFILE); return@action }
        invalidateParent()
        preferences.selectChild(id)
        refreshSelected(profiles, id, false)
        mutableState.update { it.copy(tab = ChildTab.GARDEN, selectedSurah = null) }
    }

    override fun selectTab(tab: ChildTab) {
        if (!canNavigate()) return
        discardPractice()
        discardPassage()
        contentFeatures.closeGuidedAudio()
        contentFeatures.closeCompanion()
        audio.stop()
        mutableState.update { it.copy(tab = tab, selectedSurah = null, sessionVisible = false, settingsOpen = false) }
    }

    override fun openParent() {
        if (!canNavigate() || !mutableState.value.pinReady) return
        expireParent()
        if (parentAuthorized() && mutableState.value.parentOpen) return
        requestGate(GateRequest(GateAction.OPEN_PARENT, generation = securityGeneration))
    }

    override fun confirmPin(pin: String, parentConfirmed: Boolean) = action {
        val request = gateRequest ?: return@action
        val savedCredential = credential ?: return@action
        if (request.action != GateAction.OPEN_PARENT && !parentConfirmed) return@action
        if (!validPin(pin)) { notice(UiNotice.INVALID_PIN); return@action }
        val characters = pin.toCharArray()
        val result = try {
            withContext(Dispatchers.IO) {
                pinMutex.withLock {
                    val verified = pinGate.attempt(characters, savedCredential, throttle, clock)
                    // Attempt limits commit before any parent grant or verified progress mutation.
                    vault.write(serializeCredential(savedCredential, verified.throttle))
                    verified
                }
            }
        } finally { characters.fill('\u0000') }
        throttle = result.throttle
        if (request.generation != securityGeneration || gateRequest != request) return@action
        if (!result.authenticated) {
            notice(if (!PinThrottle.canAttempt(throttle, clock)) UiNotice.PIN_LOCKED else UiNotice.WRONG_PIN)
            return@action
        }
        val verifiedUntil = SystemClock.elapsedRealtime() + PARENT_SESSION_MILLIS
        if (request.action == GateAction.OPEN_PARENT) {
            grantParent()
            return@action
        }
        if (request.action == GateAction.VERIFY_FAMILY_CHALLENGE) {
            val confirmation = mutableState.value.familyChallenges.confirmation ?: return@action
            if (request.familyChallengeNonce != confirmation.nonce || request.childId != confirmation.scope.childId.toString() ||
                !confirmation.canCommit(mutableState.value, foreground, extendedParentAuthorized(),
                    SystemClock.elapsedRealtime(), clock.instant())) {
                closeGate(); return@action
            }
            try {
                familyChallenges.commitParent(confirmation, verifiedUntil) {
                    if (request.generation != securityGeneration || gateRequest != request)
                        throw ParentOperationRejectedException()
                }
                gateRequest = null
                mutableState.update { it.copy(gateAction = null,
                    familyChallenges = it.familyChallenges.copy(confirmation = null)) }
                familyChallenges.refresh()
                notice(UiNotice.SAVED)
            } catch (rejected: ParentOperationRejectedException) { throw rejected }
            catch (_: FamilyChallengeCapacityException) { closeGate(); notice(UiNotice.CHALLENGE_SHARING_DEFERRED) }
            catch (_: IllegalArgumentException) { closeGate(); notice(UiNotice.CHALLENGE_UNAVAILABLE) }
            return@action
        }
        if (request.action in setOf(GateAction.VERIFY_REWARD_APPROVAL, GateAction.VERIFY_REWARD_DELIVERY)) {
            val confirmation = mutableState.value.rewardConfirmation ?: return@action
            if (request.rewardNonce != confirmation.nonce || request.childId != confirmation.scope.childId.toString() ||
                !confirmation.canCommit(mutableState.value, foreground, SystemClock.elapsedRealtime()) ||
                !extendedParentAuthorized()) {
                closeGate()
                return@action
            }
            val liveGuard = {
                if (!confirmation.canCommit(mutableState.value, foreground, SystemClock.elapsedRealtime()) ||
                    request.generation != securityGeneration || gateRequest != request ||
                    !extendedParentAuthorized() || SystemClock.elapsedRealtime() >= verifiedUntil)
                    throw ParentOperationRejectedException()
            }
            try {
                val at = Instant.ofEpochMilli(clock.millis())
                if (confirmation.kind == ParentRewardDecisionKind.APPROVE)
                    parentRewards.approve(confirmation.scope.childId.toString(), confirmation.redemption.id,
                        confirmation.decisionId, at, liveGuard)
                else parentRewards.deliver(confirmation.scope.childId.toString(), confirmation.redemption.id,
                    confirmation.decisionId, at, liveGuard)
                gateRequest = null
                mutableState.update { it.copy(gateAction = null, rewardConfirmation = null) }
                refreshRewards()
                notice(UiNotice.SAVED)
            } catch (rejected: ParentOperationRejectedException) { throw rejected }
            catch (_: IllegalArgumentException) { closeGate(); refreshRewards(); notice(UiNotice.REWARD_UNAVAILABLE) }
            catch (_: IllegalStateException) { closeGate(); refreshRewards(); notice(UiNotice.REWARD_UNAVAILABLE) }
            return@action
        }
        if (request.action == GateAction.VERIFY_PASSAGE) {
            val draft = mutableState.value.passageRecall ?: return@action
            val eventId = request.passageEventId ?: return@action
            val catalog = mutableState.value.catalog ?: return@action
            if (!draft.canCommit(mutableState.value, eventId, foreground) || request.childId != draft.childId) {
                closeGate()
                return@action
            }
            passageRepository.record(draft.evidence(parentConfirmed, Instant.ofEpochMilli(clock.millis())), catalog) {
                if (!draft.canCommit(mutableState.value, eventId, foreground) ||
                    request.generation != securityGeneration || gateRequest != request ||
                    SystemClock.elapsedRealtime() >= verifiedUntil) throw ParentOperationRejectedException()
            }
            gateRequest = null
            mutableState.update { it.copy(gateAction = null, passageRecall = null, parentOpen = false) }
            refreshSelected(visible = false)
            notice(if (draft.succeeded == true) UiNotice.PASSAGE_SAVED else UiNotice.PASSAGE_NEEDS_PRACTICE)
            return@action
        }
        val childId = request.childId ?: return@action
        val current = repository.getSession(childId) ?: return@action
        if (mutableState.value.selectedChildId != childId || current.startedAtMillis != request.startedAtMillis ||
            AyahKey(current.surah, current.rangeStart) != request.key || !canonicalSession(current) ||
            current.step != QgmmStep.VERIFY.name || !current.recallSuccess || !current.linked || current.textRevealed) {
            closeGate()
            notice(UiNotice.SOURCE_ERROR)
            return@action
        }
        if (request.generation != securityGeneration || gateRequest != request) return@action
        repository.completeSession(childId, current.startedAtMillis, clock.millis()) {
            if (!foreground || request.generation != securityGeneration || gateRequest != request ||
                mutableState.value.selectedChildId != childId || SystemClock.elapsedRealtime() >= verifiedUntil) {
                throw ParentOperationRejectedException()
            }
        }
        gateRequest = null
        mutableState.update { it.copy(gateAction = null, parentOpen = false) }
        refreshSelected(visible = true)
        notice(UiNotice.COMPLETED)
    }

    override fun closeGate() {
        familyChallenges.invalidate()
        gateRequest = null
        securityGeneration++
        mutableState.update { it.copy(gateAction = null, notice = null, profileEdit = null, profileCreate = null,
            parentReport = null, rewardConfirmation = null, rewards = null, sourceMeaningOverlay = null,
            passageRecall = null, practice = null, familyChallenges = FamilyChallengeFeatureState(), securityEpoch = it.securityEpoch + 1) }
        refreshContentSoon()
    }

    override fun lockParent() { invalidateParent() }

    override fun openSurah(number: Int) {
        if (!canNavigate()) return
        if (mutableState.value.catalog?.surah(number) == null) { notice(UiNotice.SOURCE_ERROR); return }
        contentFeatures.closeGuidedAudio()
        audio.stop()
        discardPassage()
        discardPractice()
        mutableState.update { it.copy(selectedSurah = number, tab = ChildTab.LEARN, sessionVisible = false) }
        refreshContentSoon()
    }

    override fun startSession(key: AyahKey): Unit = action {
        if (!foreground || mutableState.value.gateAction != null) return@action
        discardPractice()
        discardPassage()
        contentFeatures.closeGuidedAudio()
        contentFeatures.closeCompanion()
        audio.stop()
        val childId = mutableState.value.selectedChildId ?: return@action
        if (mutableState.value.catalog?.verse(key) == null) { notice(UiNotice.SOURCE_ERROR); return@action }
        val previous = repository.getSession(childId)
        if (previous != null && previous.step != QgmmStep.COMPLETE.name &&
            (previous.surah != key.surah || previous.rangeStart != key.ayah)) {
            refreshSelected(visible = true)
            notice(UiNotice.SESSION_IN_PROGRESS)
            return@action
        }
        val session = if (previous != null && canonicalSession(previous) && previous.surah == key.surah &&
            previous.rangeStart == key.ayah) previous else SessionRecord(childId, key.surah, key.ayah,
                key.ayah, QgmmStep.WHY.name, startedAtMillis = clock.millis())
        if (session !== previous) repository.saveSession(childId, session)
        refreshSelected(visible = true)
        mutableState.update { it.copy(parentOpen = false, selectedSurah = key.surah) }
    }

    override fun resumeSession() = action {
        if (!foreground || mutableState.value.gateAction != null) return@action
        discardPractice()
        discardPassage()
        contentFeatures.closeGuidedAudio()
        contentFeatures.closeCompanion()
        audio.stop()
        val childId = mutableState.value.selectedChildId ?: return@action
        val session = repository.getSession(childId) ?: return@action
        if (!canonicalSession(session)) { notice(UiNotice.SOURCE_ERROR); return@action }
        refreshSelected(visible = true)
    }

    override fun revealSessionText() = action {
        val current = currentSession() ?: return@action
        if (current.step !in setOf(QgmmStep.RECALL.name, QgmmStep.CONNECT.name)) return@action
        repository.saveSession(current.childId, current.copy(textRevealed = true))
        refreshSelected(visible = true)
    }

    override fun playAudio(key: AyahKey) {
        if (!contentFeatures.hasSelectedReader()) return
        val current = mutableState.value
        val session = current.session ?: return
        if (!foreground || !canNavigate() || !current.sessionVisible || current.child == null ||
            current.parentOpen || current.gateAction != null || !canonicalSession(session) ||
            key != AyahKey(session.surah, session.rangeStart) ||
            session.step !in setOf(QgmmStep.LISTEN.name, QgmmStep.SEE.name)) return
        audio.play(key)
    }

    override fun pauseAudio() { audio.pause() }

    override fun advanceSession(success: Boolean) = action {
        contentFeatures.closeGuidedAudio()
        audio.stop()
        val current = currentSession() ?: return@action
        val step = QgmmStep.valueOf(current.step)
        if (step == QgmmStep.COMPLETE) return@action
        if (step == QgmmStep.VERIFY) {
            if (!current.recallSuccess || !current.linked || current.textRevealed) return@action
            requestGate(GateRequest(GateAction.VERIFY_SESSION, current.childId,
                current.startedAtMillis, AyahKey(current.surah, current.rangeStart), securityGeneration))
            return@action
        }
        if (step == QgmmStep.RECALL || step == QgmmStep.CONNECT) {
            if (success && current.textRevealed) return@action
            if (!success) {
                repository.recordSessionFailure(current.childId, current.startedAtMillis,
                    current.repeatIndex, clock.millis())
                refreshSelected(visible = true)
                notice(UiNotice.REVIEW_FAILED)
                return@action
            }
        }
        val hasMeaning = contentFeatures.hasMeaning(AyahKey(current.surah, current.rangeStart))
        if (step == QgmmStep.UNDERSTAND && !hasMeaning) {
            repository.saveSession(current.childId, current.copy(step = QgmmStep.REPEAT.name))
            refreshSelected(visible = true)
            notice(UiNotice.SOURCE_ERROR)
            return@action
        }
        val domain = SessionState(ChildId.parse(current.childId), AyahKey(current.surah, current.rangeStart),
            step, hasMeaning, current.recallSuccess, current.linked, current.parentConfirmed)
        val next = SessionMachine.advance(domain, SessionEvidence(recallSuccess = success,
            connectedRecall = success, parentConfirmed = false))
        repository.saveSession(current.childId, current.copy(step = next.step.name,
            recallSuccess = next.recallSuccess, linked = next.connectedRecall,
            parentConfirmed = next.parentConfirmed, textRevealed = false))
        refreshSelected(visible = true)
    }

    override fun finishSession() = action {
        contentFeatures.closeGuidedAudio()
        audio.stop()
        val current = currentSession() ?: return@action
        if (current.step != QgmmStep.COMPLETE.name) return@action
        repository.deleteSession(current.childId)
        refreshSelected(visible = false)
        mutableState.update { it.copy(tab = ChildTab.GARDEN, selectedSurah = null) }
    }

    override fun startPassage(target: PassageRecallTarget) = action {
        val current = mutableState.value
        val childId = current.child?.id ?: return@action
        val catalog = current.catalog ?: return@action
        if (!foreground || current.parentOpen || current.gateAction != null || current.settingsOpen) return@action
        try { target.validateAgainst(catalog) }
        catch (_: IllegalArgumentException) { notice(UiNotice.SOURCE_ERROR); return@action }
        discardPractice()
        contentFeatures.closeGuidedAudio()
        contentFeatures.closeCompanion()
        audio.stop()
        mutableState.update { it.copy(passageRecall = PassageRecallDraft(UUID.randomUUID().toString(),
            childId, it.securityEpoch, target), sessionVisible = false, selectedSurah = target.surah,
            notice = null) }
    }

    override fun hidePassageText(eventId: String) {
        val draft = livePassage(eventId) ?: return
        if (!canNavigate() || draft.stage != PassageRecallStage.REHEARSE) return
        contentFeatures.stop()
        audio.stop()
        mutableState.update { if (it.passageRecall == draft) it.copy(passageRecall = draft.hide()) else it }
    }

    override fun revealPassageHelp(eventId: String) {
        val draft = livePassage(eventId) ?: return
        if (!canNavigate() || draft.stage != PassageRecallStage.HIDDEN) return
        mutableState.update { if (it.passageRecall == draft) it.copy(passageRecall = draft.revealHelp()) else it }
    }

    override fun assessPassage(eventId: String, success: Boolean) {
        val draft = livePassage(eventId) ?: return
        if (!canNavigate() || draft.stage !in setOf(PassageRecallStage.HIDDEN, PassageRecallStage.ASSISTED) ||
            success && draft.assisted) return
        contentFeatures.stop()
        audio.stop()
        mutableState.update { if (it.passageRecall == draft) it.copy(passageRecall = draft.assess(success)) else it }
        requestGate(GateRequest(GateAction.VERIFY_PASSAGE, childId = draft.childId,
            generation = securityGeneration, passageEventId = eventId))
    }

    override fun restartPassage(eventId: String) {
        val draft = livePassage(eventId) ?: return
        if (!canNavigate()) return
        audio.stop()
        mutableState.update { if (it.passageRecall == draft) it.copy(passageRecall = PassageRecallDraft(
            UUID.randomUUID().toString(), draft.childId, it.securityEpoch, draft.target)) else it }
    }

    override fun cancelPassage(eventId: String) {
        // Remains available while PIN verification/storage is busy; the transaction guard sees revocation.
        if (mutableState.value.passageRecall?.eventId != eventId) return
        audio.stop()
        if (mutableState.value.gateAction == GateAction.VERIFY_PASSAGE) closeGate() else discardPassage()
    }

    private fun livePassage(eventId: String): PassageRecallDraft? {
        val current = mutableState.value
        return current.passageRecall?.takeIf { foreground && it.eventId == eventId &&
            it.childId == current.selectedChildId && it.securityEpoch == current.securityEpoch &&
            !current.parentOpen && !current.settingsOpen && current.gateAction == null &&
            current.profiles.any { child -> child.id == it.childId } }
    }

    private fun discardPassage() {
        mutableState.update { it.copy(passageRecall = null, sourceMeaningOverlay = null) }
    }

    override fun requestExercise(key: AyahKey) {
        val current = mutableState.value
        val child = current.child ?: return
        if (!foreground || !canNavigate() || current.parentOpen || current.gateAction != null ||
            current.settingsOpen || current.passageRecall != null || current.catalog?.verse(key) == null) return
        if (current.sessionVisible && (current.session?.step != QgmmStep.PRACTICE.name ||
            current.session.surah != key.surah || current.session.rangeStart != key.ayah)) return
        contentFeatures.stop()
        audio.stop()
        mutableState.update { it.copy(practice = LearningPracticeRequest(UUID.randomUUID(),
            ChildId.parse(child.id), it.securityEpoch, key, child.ageBand,
            Instant.ofEpochMilli(clock.millis())), notice = null) }
    }

    override fun chooseExercise(requestId: String, kind: LearningExerciseKind) {
        val current = mutableState.value
        val request = current.practice ?: return
        val catalog = current.catalog ?: return
        if (!canNavigate() || request.requestId.toString() != requestId ||
            !request.belongsTo(current, foreground) || request.target != null) return
        val chosen = runCatching { request.choose(kind, catalog) }.getOrNull() ?: return
        if (LearningExercises.prepare(checkNotNull(chosen.target), catalog, request.ageBand) !is
            LearningExercisePreparation.Ready) return
        mutableState.update { if (it.practice == request) it.copy(practice = chosen) else it }
    }

    override fun recordExerciseResult(result: LearningExerciseResult) = action {
        val current = mutableState.value
        val request = current.practice ?: return@action
        val catalog = current.catalog ?: return@action
        if (!request.canSave(result, current, foreground, clock.instant())) return@action
        audio.stop()
        exerciseRepository.record(result, catalog) {
            if (!request.canSave(result, mutableState.value, foreground, clock.instant()))
                throw ParentOperationRejectedException()
        }
        mutableState.update { if (it.practice == request) it.copy(practice = request.copy(saved = true)) else it }
    }

    override fun playExerciseAudio(requestId: String, key: AyahKey) {
        if (!contentFeatures.hasSelectedReader()) return
        val current = mutableState.value
        val request = current.practice ?: return
        if (!canNavigate() || !request.belongsTo(current, foreground) || request.saved ||
            request.requestId.toString() != requestId || request.target?.kind != LearningExerciseKind.AUDIO_MATCH ||
            request.target.ayah != key) return
        audio.play(key)
    }

    override fun cancelExercise(requestId: String) {
        // Revocation remains available during asynchronous persistence.
        if (mutableState.value.practice?.requestId.toString() != requestId) return
        audio.stop()
        discardPractice()
    }

    private fun discardPractice() { mutableState.update { it.copy(practice = null) } }

    override fun startPassageCare(childId: String, securityEpoch: Int, eventId: String) {
        val current = mutableState.value
        if (!foreground || !canNavigate() || current.selectedChildId != childId ||
            current.securityEpoch != securityEpoch || !current.review.belongsTo(childId)) return
        val recommendation = current.review.passageCare.firstOrNull { it.eventId == eventId } ?: return
        startPassage(recommendation.target)
    }

    override fun jumpToGardenAyah(childId: String, securityEpoch: Int, key: AyahKey) {
        val current = mutableState.value
        if (!foreground || !canNavigate() || current.selectedChildId != childId ||
            current.securityEpoch != securityEpoch || current.gardenMap?.childId?.toString() != childId ||
            current.catalog?.verse(key) == null || current.parentOpen || current.gateAction != null) return
        startSession(key)
    }

    override fun goBack() {
        if (mutableState.value.content.reviewedCard != null) {
            contentFeatures.closeReviewedContent()
            return
        }
        if (mutableState.value.familyChallenges.confirmation != null) {
            closeGate()
            return
        }
        mutableState.value.sourceMeaningOverlay?.let {
            closeSourceMeaning(it)
            return
        }
        if (mutableState.value.rewardConfirmation != null) {
            closeGate()
            return
        }
        if (mutableState.value.practice != null) {
            cancelExercise(checkNotNull(mutableState.value.practice).requestId.toString())
            return
        }
        // Back must revoke an outstanding passage confirmation even during its asynchronous save.
        if (mutableState.value.passageRecall != null) {
            cancelPassage(checkNotNull(mutableState.value.passageRecall).eventId)
            return
        }
        if (!canNavigate()) return
        audio.stop()
        when {
            mutableState.value.gateAction != null -> closeGate()
            mutableState.value.activeChildCreation != null ->
                cancelAddChild(checkNotNull(mutableState.value.activeChildCreation).requestId)
            !mutableState.value.pinReady -> backFirstRun()
            mutableState.value.settingsOpen -> mutableState.update { it.copy(settingsOpen = false) }
            mutableState.value.parentOpen -> invalidateParent()
            mutableState.value.content.guidedAudio != null -> contentFeatures.closeGuidedAudio()
            mutableState.value.content.companion != null -> contentFeatures.closeCompanion()
            mutableState.value.sessionVisible -> mutableState.update { it.copy(sessionVisible = false) }
            mutableState.value.selectedSurah != null -> mutableState.update { it.copy(selectedSurah = null) }
            else -> mutableState.update { it.copy(tab = ChildTab.GARDEN) }
        }
    }

    override fun dismissNotice() { mutableState.update { it.copy(notice = null) } }

    override fun savePlan(childId: String, dailyAyahs: Int) = action {
        if (!guardParent()) return@action
        if (dailyAyahs !in 1..10 || mutableState.value.profiles.none { it.id == childId }) {
            notice(UiNotice.INVALID_PROFILE); return@action
        }
        repository.savePlan(childId, dailyAyahs, parentCommitGuard())
        refreshSelected()
        notice(UiNotice.SAVED)
    }

    override fun requestEditChild(childId: String) = action {
        if (!guardParent()) return@action
        val current = mutableState.value
        if (current.profiles.none { it.id == childId }) { notice(UiNotice.INVALID_PROFILE); return@action }
        val configuration = repository.getChildConfiguration(childId)
            ?: run { notice(UiNotice.INVALID_PROFILE); return@action }
        if (mutableState.value.securityEpoch != current.securityEpoch || !guardParent()) return@action
        mutableState.update { it.copy(profileEdit = ChildProfileEditRequest(childId, current.securityEpoch,
            UUID.randomUUID().toString(), configuration),
            deleteChildId = null, profileCreate = null) }
    }

    override fun saveChildProfile(childId: String, name: String, age: AgeBand, securityEpoch: Int,
        requestId: String) = action {
        val request = mutableState.value.profileEdit ?: return@action
        if (request.requestId != requestId || request.childId != childId || request.securityEpoch != securityEpoch ||
            mutableState.value.securityEpoch != securityEpoch || !guardParent()) return@action
        if (name.trim().isEmpty() || name.trim().length > 40 || name.trim().any(Char::isISOControl) ||
            mutableState.value.profiles.none { it.id == childId }) {
            notice(UiNotice.INVALID_PROFILE); return@action
        }
        val liveGuard = parentCommitGuard()
        repository.updateChildProfile(childId, name, age) {
            liveGuard()
            if (mutableState.value.profileEdit != request) throw ParentOperationRejectedException()
        }
        refreshSelected()
        mutableState.update { it.copy(profileEdit = null) }
        notice(UiNotice.SAVED)
    }

    override fun cancelEditChild(requestId: String) {
        mutableState.update { if (it.profileEdit?.requestId == requestId) it.copy(profileEdit = null) else it }
    }

    override fun saveChildProfileAndPlan(childId: String, name: String, age: AgeBand, dailyAyahs: Int,
        uiLanguage: AppLanguage?, avatarRef: String?, plan: MemorizationPlan?, securityEpoch: Int,
        requestId: String) = action {
        val request = mutableState.value.profileEdit ?: return@action
        if (request.requestId != requestId || request.childId != childId || request.securityEpoch != securityEpoch ||
            mutableState.value.securityEpoch != securityEpoch || !guardParent()) return@action
        val catalog = mutableState.value.catalog
        if (plan != null && catalog == null) { notice(UiNotice.SOURCE_ERROR); return@action }
        if (name.trim().isEmpty() || name.trim().length > 40 || name.trim().any(Char::isISOControl) ||
            dailyAyahs !in 1..10 || mutableState.value.profiles.none { it.id == childId } ||
            avatarRef != null && avatarRef !in ChildSettings.SUPPORTED_AVATAR_REFS ||
            plan != null && plan.childId.toString() != childId) {
            notice(UiNotice.INVALID_PROFILE); return@action
        }
        try { plan?.validateCanonicalAyahs(checkNotNull(catalog)) }
        catch (_: IllegalArgumentException) { notice(UiNotice.INVALID_PROFILE); return@action }
        val settings = if (uiLanguage == null && avatarRef == null) null
            else ChildSettings(ChildId.parse(childId), uiLanguage, avatarRef, clock.instant())
        val liveGuard = parentCommitGuard()
        repository.saveChildProfileAndPlan(childId, name, age, dailyAyahs, settings, plan, catalog) {
            liveGuard()
            if (mutableState.value.profileEdit != request) throw ParentOperationRejectedException()
        }
        refreshSelected()
        mutableState.update { it.copy(profileEdit = null) }
        notice(UiNotice.SAVED)
    }

    override fun requestDeleteChild(childId: String) {
        if (!canNavigate() || !guardParent()) return
        if (mutableState.value.profiles.any { it.id == childId }) {
            mutableState.update { it.copy(deleteChildId = childId, profileEdit = null, profileCreate = null) }
        }
    }

    override fun confirmDeleteChild() = action {
        if (!guardParent()) return@action
        val childId = mutableState.value.deleteChildId ?: return@action
        if (mutableState.value.profiles.none { it.id == childId }) return@action
        repository.deleteChild(childId, parentCommitGuard())
        contentFeatures.cancelChildReminders(childId)
        val profiles = repository.listChildren()
        val selected = mutableState.value.selectedChildId?.takeIf { id -> profiles.any { it.id == id } }
            ?: profiles.firstOrNull()?.id
        preferences.selectChild(selected)
        refreshSelected(profiles, selected, false)
        mutableState.update { it.copy(deleteChildId = null, selectedSurah = null) }
        notice(UiNotice.SAVED)
    }

    override fun cancelDeleteChild() { mutableState.update { it.copy(deleteChildId = null) } }

    fun onForeground() {
        foreground = true
        contentFeatures.onAudioForeground()
        updateTime()
        viewModelScope.launch {
            if (mutableState.value.loading || mutableState.value.fatalStorageError) return@launch
            try { contentFeatures.refreshReminderSchedules(); familyChallenges.refresh() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { notice(UiNotice.SOURCE_ERROR) }
        }
    }

    private fun updateTime() {
        val now = clock.instant()
        val current = mutableState.value
        viewModelScope.launch {
            if (current.loading || current.fatalStorageError) return@launch
            val presentation = withContext(Dispatchers.Default) {
                val history = current.review.takeIf { it.belongsTo(current.selectedChildId) }?.passageHistory.orEmpty()
                Triple(ReviewPanelModel.prepare(current.selectedChildId, current.progress, now, history, current.catalog),
                    current.selectedConfiguration?.plan?.weeklyProgress(current.progress, now, ZoneId.systemDefault()),
                    current.selectedChildId?.let { childId -> current.catalog?.let { catalog ->
                        GardenMap.overview(ChildId.parse(childId), current.progress, current.gardenUnlocks,
                            catalog, now, plannedNextAyah(current, now), gardenSections)
                    } })
            }
            mutableState.update { if (it.selectedChildId == current.selectedChildId && it.progress == current.progress &&
                it.review === current.review && it.childConfiguration == current.childConfiguration &&
                it.gardenUnlocks == current.gardenUnlocks && it.securityEpoch == current.securityEpoch)
                it.copy(now = now, review = presentation.first, weeklyProgress = presentation.second,
                    gardenMap = presentation.third) else it }
        }
        expireParent()
    }

    fun onBackground() {
        foreground = false
        contentFeatures.onAudioBackground()
        invalidateParent(preservePassiveListening = true)
    }

    private fun action(block: suspend () -> Unit) {
        if (mutableState.value.loading || mutableState.value.busy || mutableState.value.fatalStorageError) return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            actionMutex.withLock {
                mutableState.update { it.copy(busy = true) }
                try { block() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: ParentOperationRejectedException) {
                    invalidateParent()
                    notice(UiNotice.PARENT_ACCESS_EXPIRED)
                }
                catch (failure: Exception) { failStorage(failure) }
                finally { mutableState.update { it.copy(busy = false) } }
            }
        }
    }

    private suspend fun refreshSelected(profiles: List<ChildRecord>? = null,
        selectedId: String? = mutableState.value.selectedChildId, visible: Boolean = mutableState.value.sessionVisible) {
        val currentProfiles = profiles ?: repository.listChildren()
        val selected = selectedId?.takeIf { id -> currentProfiles.any { it.id == id } }
        val session = selected?.let { repository.getSession(it) }
        if (session != null && mutableState.value.catalog != null && !canonicalSession(session, selected)) {
            throw IllegalStateException("Stored session is outside the verified catalog.")
        }
        val progress = selected?.let { repository.getProgress(it) } ?: emptyList()
        val unlocks = selected?.let { repository.unlocks(it) } ?: emptyList()
        val configuration = selected?.let { repository.getChildConfiguration(it) }
        configuration?.plan?.let { plan -> mutableState.value.catalog?.let(plan::validateCanonicalAyahs) }
        val now = clock.instant()
        val catalog = mutableState.value.catalog
        val passageHistory = selected?.let { passageRepository.list(it) }.orEmpty()
        val review = withContext(Dispatchers.Default) {
            ReviewPanelModel.prepare(selected, progress, now, passageHistory, catalog)
        }
        val weeklyProgress = configuration?.plan?.weeklyProgress(progress, now, ZoneId.systemDefault())
        val garden = withContext(Dispatchers.Default) { selected?.let { childId -> catalog?.let {
            val planned = configuration?.plan?.proposedNewAyahs(it, progress,
                now.atZone(ZoneId.systemDefault()).toLocalDate(), configuration.child.dailyAyahs)?.firstOrNull()
            GardenMap.overview(ChildId.parse(childId), progress, unlocks, it, now, planned, gardenSections)
        } } }
        val childChanged = mutableState.value.selectedChildId != selected
        mutableState.update { it.copy(profiles = currentProfiles, selectedChildId = selected, progress = progress,
            review = review, childConfiguration = configuration, weeklyProgress = weeklyProgress,
            gardenUnlocks = unlocks, session = session, sessionVisible = visible && session != null,
            gardenMap = garden, practice = if (childChanged) null else it.practice,
            sourceMeaningOverlay = if (childChanged) null else it.sourceMeaningOverlay,
            rewards = null, gardenCustomizationSelection = null,
            now = now) }
        refreshRewards()
        val customization = selected?.let { gardenCustomization.customization(it) }
        mutableState.update { if (it.selectedChildId == selected) it.copy(gardenCustomizationSelection =
            selected?.let { id -> GardenCustomizationSelection(ChildId.parse(id), customization) }) else it }
        contentFeatures.refreshChild()
        refreshParentReport()
        familyChallenges.refresh()
    }

    private suspend fun refreshParentReport() {
        val current = mutableState.value
        val reportGeneration = parentReportGeneration
        val childId = current.selectedChildId
        val catalog = current.catalog
        if (!extendedParentAuthorized() || childId == null || catalog == null) {
            mutableState.update { it.copy(parentReport = null) }
            return
        }
        val report = parentReports.report(childId, catalog, clock.instant(), ZoneId.systemDefault())
        mutableState.update { if (extendedParentAuthorized() && it.securityEpoch == current.securityEpoch &&
            it.selectedChildId == childId && parentReportGeneration == reportGeneration)
            it.copy(parentReport = report) else it }
    }

    private suspend fun currentSession(): SessionRecord? {
        val childId = mutableState.value.selectedChildId ?: return null
        val current = repository.getSession(childId) ?: return null
        if (!canonicalSession(current)) { notice(UiNotice.SOURCE_ERROR); return null }
        return current
    }

    private fun canonicalSession(session: SessionRecord, expectedChildId: String? = mutableState.value.selectedChildId): Boolean =
        session.childId == expectedChildId && session.rangeStart == session.rangeEnd &&
            mutableState.value.catalog?.verse(AyahKey(session.surah, session.rangeStart)) != null

    private fun validPin(pin: String) = pin.length == ParentPinHasher.PIN_LENGTH && pin.all { it in '0'..'9' }

    private fun parentAuthorized(): Boolean = parentAuthorizedUntil > SystemClock.elapsedRealtime()
    private fun extendedParentAuthorized(): Boolean = foreground && parentAuthorized() && mutableState.value.parentOpen

    private fun parentCommitGuard(): () -> Unit {
        val expectedEpoch = mutableState.value.securityEpoch
        return {
            if (!extendedParentAuthorized() || expectedEpoch != mutableState.value.securityEpoch) {
                throw ParentOperationRejectedException()
            }
        }
    }

    private fun guardParent(): Boolean {
        if (!foreground) return false
        expireParent()
        if (parentAuthorized() && mutableState.value.parentOpen) return true
        if (credential == null || !mutableState.value.pinReady) return false
        requestGate(GateRequest(GateAction.OPEN_PARENT, generation = securityGeneration))
        return false
    }

    private fun grantParent() {
        parentAuthorizedUntil = SystemClock.elapsedRealtime() + PARENT_SESSION_MILLIS
        parentExpiryJob?.cancel()
        val deadline = parentAuthorizedUntil
        parentExpiryJob = viewModelScope.launch {
            awaitParentGrantExpiry(deadline, { parentAuthorizedUntil }, SystemClock::elapsedRealtime, { invalidateParent() })
        }
        gateRequest = null
        mutableState.update { it.copy(parentOpen = true, gateAction = null, notice = null, profileEdit = null,
            passageRecall = null, practice = null, sourceMeaningOverlay = null,
            settingsOpen = false,
            profileCreate = if (it.profiles.isEmpty()) newChildRequest(it.securityEpoch) else null) }
        backups.onParentUnlocked()
        refreshContentSoon()
    }

    private fun expireParent() {
        if (parentAuthorizedUntil != 0L && !parentAuthorized()) invalidateParent()
    }

    private fun invalidateParent(preservePassiveListening: Boolean = false) {
        revokeParentState()
        familyChallenges.invalidate()
        contentFeatures.stop(preservePassiveListening)
        backups.onBackground()
        refreshContentSoon()
    }

    /** Revoke authority before calling controllers whose platform cleanup may fail. */
    private fun revokeParentState() {
        parentExpiryJob?.cancel()
        parentExpiryJob = null
        parentAuthorizedUntil = 0
        securityGeneration++
        parentReportGeneration++
        gateRequest = null
        mutableState.update { it.copy(parentOpen = false, gateAction = null, deleteChildId = null, profileEdit = null, profileCreate = null,
            passageRecall = null, practice = null, parentReport = null, rewardConfirmation = null, rewards = null,
            sourceMeaningOverlay = null,
            familyChallenges = FamilyChallengeFeatureState(),
            securityEpoch = it.securityEpoch + 1) }
    }

    private fun requestGate(request: GateRequest) {
        contentFeatures.stop()
        audio.stop()
        gateRequest = request
        mutableState.update { it.copy(gateAction = request.action, notice = null, profileEdit = null, profileCreate = null,
            practice = null, sourceMeaningOverlay = null,
            passageRecall = if (request.action == GateAction.VERIFY_PASSAGE) it.passageRecall else null,
            rewardConfirmation = if (request.action in setOf(GateAction.VERIFY_REWARD_APPROVAL,
                GateAction.VERIFY_REWARD_DELIVERY)) it.rewardConfirmation else null,
            familyChallenges = it.familyChallenges.copy(confirmation = if (request.action == GateAction.VERIFY_FAMILY_CHALLENGE)
                it.familyChallenges.confirmation else null)) }
    }

    private fun newChildRequest(epoch: Int) = ChildProfileCreateRequest(UUID.randomUUID().toString(),
        epoch, UUID.randomUUID().toString())

    private fun canNavigate() = !mutableState.value.loading && !mutableState.value.busy && !mutableState.value.fatalStorageError
    private fun plannedNextAyah(state: AppState, now: Instant): AyahKey? {
        val configuration = state.selectedConfiguration ?: return null
        val catalog = state.catalog ?: return null
        return configuration.plan?.proposedNewAyahs(catalog, state.progress,
            now.atZone(ZoneId.systemDefault()).toLocalDate(), configuration.child.dailyAyahs)?.firstOrNull()
    }
    private var latestRewardsRefresh: Any? = null

    private fun refreshContentSoon() {
        viewModelScope.launch {
            if (mutableState.value.loading || mutableState.value.fatalStorageError) return@launch
            try { contentFeatures.refreshChild() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (!mutableState.value.fatalStorageError) notice(UiNotice.SOURCE_ERROR)
            }
            try { refreshParentReport() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutableState.update { it.copy(parentReport = null) } }
            try { refreshRewards() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* The current refresh clears only its own scoped state. */ }
            try { familyChallenges.refresh() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: ParentOperationRejectedException) { }
            catch (_: Exception) { familyChallenges.invalidate() }
        }
    }

    private suspend fun refreshRewards() {
        val request = Any()
        latestRewardsRefresh = request
        val current = mutableState.value
        val childId = current.child?.id
        if (childId == null) {
            mutableState.update { it.copy(rewards = null) }
            return
        }
        fun stillCurrent(state: AppState) = latestRewardsRefresh === request &&
            state.child?.id == childId && state.selectedChildId == childId &&
            state.securityEpoch == current.securityEpoch
        try {
            val inventory = parentRewards.inventory(childId)
            val milestones = withContext(Dispatchers.Default) {
                current.catalog?.let { GardenMilestoneEvents.project(inventory.wallet, it, gardenSections) }
            }
            mutableState.update { if (stillCurrent(it))
                it.copy(rewards = ParentRewardsPanelState(RewardsScope(ChildId.parse(childId), current.securityEpoch),
                    inventory.wallet, inventory.definitions, milestones = milestones)) else it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!stillCurrent(mutableState.value)) return
            mutableState.update { if (stillCurrent(it)) it.copy(rewards = null) else it }
            throw failure
        }
    }
    private fun notice(notice: UiNotice) { mutableState.update { it.copy(notice = notice) } }

    private fun failStorage(failure: Exception) {
        // Record the original failure and revoke authority before best-effort playback cleanup.
        // A second player/platform failure must not hide this screen or retain a parent grant.
        revokeParentState()
        mutableState.update { it.copy(loading = false, busy = false, fatalStorageError = true,
            storageDiagnostic = if (BuildConfig.DEBUG) sanitizedStorageDiagnostic(failure) else null,
            settingsOpen = false, sessionVisible = false,
            notice = UiNotice.STORAGE_ERROR) }
        val cleanup = listOf<() -> Unit>(
            { familyChallenges.invalidate() }, { contentFeatures.stop() },
            { audio.stop() }, { backups.onBackground() },
        )
        cleanup.forEach { stop ->
            try { stop() } catch (_: Exception) { /* Keep the original storage diagnostic. */ }
        }
    }

    private fun loadCredential(serialized: String) {
        val record = JSONObject(serialized)
        require(record.has("lockedUntil")) { "Incomplete parent throttle metadata." }
        credential = PinCredential(record.getString("saltBase64"), record.getString("hashBase64"),
            record.getInt("iterations"))
        throttle = PinThrottleState(record.getInt("failedAttempts"),
            if (record.isNull("lockedUntil")) null else Instant.parse(record.getString("lockedUntil")))
    }

    private fun serializeCredential(credential: PinCredential, throttle: PinThrottleState): String = JSONObject()
        .put("saltBase64", credential.saltBase64).put("hashBase64", credential.hashBase64)
        .put("iterations", credential.iterations).put("failedAttempts", throttle.failedAttempts)
        .put("lockedUntil", throttle.lockedUntil?.toString() ?: JSONObject.NULL).toString()

    override fun onCleared() {
        foreground = false
        familyChallenges.invalidate()
        contentFeatures.detachPassiveListening()
        backups.close()
        audio.release()
        repository.close()
        database.close()
        super.onCleared()
    }

    private data class GateRequest(val action: GateAction, val childId: String? = null,
        val startedAtMillis: Long? = null, val key: AyahKey? = null, val generation: Long,
        val passageEventId: String? = null, val rewardNonce: UUID? = null, val familyChallengeNonce: UUID? = null)

    companion object { private const val PARENT_SESSION_MILLIS = 5 * 60_000L }

    private fun unavailableAudio() = AyahAudioState(availability = AudioAvailability.UNAVAILABLE,
        error = AudioPlaybackError.IO_ERROR)

    override fun requestParentAccess() = openParent()
    override fun reloadMeanings() = contentFeatures.reloadMeanings()
    override fun showMeaning(key: AyahKey) = contentFeatures.showMeaning(key)
    override fun startPassiveListening(childId: String, securityEpoch: Int, timerMinutes: Int) =
        contentFeatures.startPassiveListening(childId, securityEpoch, timerMinutes)
    override fun pausePassiveListening(childId: String, securityEpoch: Int) =
        contentFeatures.pausePassiveListening(childId, securityEpoch)
    override fun resumePassiveListening(childId: String, securityEpoch: Int) =
        contentFeatures.resumePassiveListening(childId, securityEpoch)
    override fun stopPassiveListening(childId: String, securityEpoch: Int) =
        contentFeatures.stopPassiveListening(childId, securityEpoch)
    override fun openReviewedContent(use: ReviewedContentUse, ayah: AyahKey?) = contentFeatures.openReviewedContent(use, ayah)
    override fun selectReviewedCard(requestId: String, position: Int) = contentFeatures.selectReviewedCard(requestId, position)
    override fun acknowledgeReviewedCard(requestId: String) = contentFeatures.acknowledgeReviewedCard(requestId)
    override fun closeReviewedContent() = contentFeatures.closeReviewedContent()
    override fun requestCreateFamilyChallenge(scope: FamilyChallengePanelScope, draft: FamilyChallengeDraft) =
        familyChallenges.requestCreateFamilyChallenge(scope, draft)
    override fun requestFamilyChallengeInviteConsent(scope: FamilyChallengePanelScope, challengeId: UUID, proposedAlias: String) =
        familyChallenges.requestFamilyChallengeInviteConsent(scope, challengeId, proposedAlias)
    override fun requestFamilyChallengeGoalUpdate(scope: FamilyChallengePanelScope, challengeId: UUID, targetCount: Int) =
        familyChallenges.requestFamilyChallengeGoalUpdate(scope, challengeId, targetCount)
    override fun requestFamilyChallengeRevoke(scope: FamilyChallengePanelScope, invitationId: UUID) =
        familyChallenges.requestFamilyChallengeRevoke(scope, invitationId)
    override fun requestFamilyChallengeCancel(scope: FamilyChallengePanelScope, challengeId: UUID) =
        familyChallenges.requestFamilyChallengeCancel(scope, challengeId)
    override fun acceptFamilyChallenge(scope: FamilyChallengePanelScope, invitationId: UUID, localOpaqueCode: String, displayedTargetCount: Int) =
        familyChallenges.acceptFamilyChallenge(scope, invitationId, localOpaqueCode, displayedTargetCount)
    override fun declineFamilyChallenge(scope: FamilyChallengePanelScope, invitationId: UUID) =
        familyChallenges.declineFamilyChallenge(scope, invitationId)
    override fun leaveFamilyChallenge(scope: FamilyChallengePanelScope, invitationId: UUID) =
        familyChallenges.leaveFamilyChallenge(scope, invitationId)
    override fun submitStoredFamilyChallengeEvidence(scope: FamilyChallengePanelScope, invitationId: UUID) =
        familyChallenges.submitStoredFamilyChallengeEvidence(scope, invitationId)
    override fun openJourney(type: JourneyType) = contentFeatures.openJourney(type)
    override fun runJourneyStep(type: JourneyType, index: Int) = contentFeatures.runJourneyStep(type, index)
    override fun confirmJourneyMeanings(previewId: String) = contentFeatures.confirmJourneyMeanings(previewId)
    override fun closeJourneyMeanings() = contentFeatures.closeJourneyMeanings()
    override fun saveHabit(type: HabitAnchorType, journeyType: JourneyType, labelAr: String, labelEn: String,
        clockTime: String) {
        if (guardParent()) contentFeatures.saveHabit(type, journeyType, labelAr, labelEn, clockTime)
    }
    override fun setHabitEnabled(id: String, enabled: Boolean) {
        if (guardParent()) contentFeatures.setHabitEnabled(id, enabled)
    }
    override fun deleteHabit(id: String) { if (guardParent()) contentFeatures.deleteHabit(id) }
    override fun setHabitClock(id: String, clockTime: String) {
        if (guardParent()) contentFeatures.setHabitClock(id, clockTime)
    }
    override fun setHabitReminderEnabled(id: String, enabled: Boolean) {
        if (guardParent()) contentFeatures.setHabitReminderEnabled(id, enabled)
    }
    override fun openCompanion(mode: CompanionMode) {
        if (!canNavigate() || mutableState.value.parentOpen || mutableState.value.gateAction != null) return
        if (mutableState.value.passageRecall != null || mutableState.value.practice != null) return
        contentFeatures.closeGuidedAudio()
        mutableState.update { it.copy(sessionVisible = false) }
        contentFeatures.openCompanion(mode)
    }
    override fun selectCompanionAyah(index: Int) = contentFeatures.selectCompanionAyah(index)
    override fun setCompanionRepeatCount(count: Int) = contentFeatures.setCompanionRepeatCount(count)
    override fun playCompanion() = contentFeatures.playCompanion()
    override fun pauseCompanion() = contentFeatures.pauseCompanion()
    override fun closeCompanion() = contentFeatures.closeCompanion()
    override fun openGuidedAudio(key: AyahKey) {
        val current = mutableState.value
        if (!foreground || !canNavigate() || current.parentOpen || current.gateAction != null || current.settingsOpen) return
        if (current.passageRecall != null || current.practice != null) return
        if (current.sessionVisible && current.session?.step in setOf(QgmmStep.RECALL.name, QgmmStep.CONNECT.name,
                QgmmStep.VERIFY.name, QgmmStep.COMPLETE.name)) return
        contentFeatures.openGuidedAudio(key)
    }
    override fun configureGuidedAudio(startAyah: Int, endAyah: Int, mode: RepetitionMode,
        repeatCount: Int, pauseMillis: Long, playbackRate: Float) =
        contentFeatures.configureGuidedAudio(startAyah, endAyah, mode, repeatCount, pauseMillis, playbackRate)
    override fun playGuidedAudio() = contentFeatures.playGuidedAudio()
    override fun pauseGuidedAudio() = contentFeatures.pauseGuidedAudio()
    override fun continueGuidedChild() = contentFeatures.continueGuidedChild()
    override fun replayGuidedChild() = contentFeatures.replayGuidedChild()
    override fun selectGuidedAyah(index: Int) = contentFeatures.selectGuidedAyah(index)
    override fun closeGuidedAudio() = contentFeatures.closeGuidedAudio()
    override fun requestDownload(surah: Int, wifiOnly: Boolean) { if (guardParent()) contentFeatures.requestDownload(surah, wifiOnly) }
    override fun requestDownloadPack(surahs: Set<Int>, wifiOnly: Boolean) {
        if (guardParent()) contentFeatures.requestDownloadPack(surahs, wifiOnly)
    }
    override fun requestScopedDownload(scope: AudioDownloadConsentScope, surah: Int, wifiOnly: Boolean) {
        if (guardParent()) contentFeatures.requestScopedDownload(scope, surah, wifiOnly)
    }
    override fun requestScopedDownloadPack(scope: AudioDownloadConsentScope, surahs: Set<Int>, wifiOnly: Boolean) {
        if (guardParent()) contentFeatures.requestScopedDownloadPack(scope, surahs, wifiOnly)
    }
    override fun pauseDownload(id: String) { if (guardParent()) contentFeatures.pauseDownload(id) }
    override fun resumeDownload(id: String) { if (guardParent()) contentFeatures.resumeDownload(id) }
    override fun retryDownload(id: String) { if (guardParent()) contentFeatures.retryDownload(id) }
    override fun deleteDownload(id: String) { if (guardParent()) contentFeatures.deleteDownload(id) }
    override fun setWifiOnly(id: String, wifiOnly: Boolean) { if (guardParent()) contentFeatures.setWifiOnly(id, wifiOnly) }
    override fun exportEncryptedBackup(passphrase: CharArray) = backups.exportEncryptedBackup(passphrase)
    override fun selectEncryptedBackup(passphrase: CharArray) = backups.selectEncryptedBackup(passphrase)
    override fun confirmRestore(previewId: String, approvedForeignImport: Boolean) {
        contentFeatures.stop()
        familyChallenges.invalidate()
        discardPassage()
        discardPractice()
        parentReportGeneration++
        // Restore may replace reward evidence; revoke any old immutable decision draft before handing off.
        if (mutableState.value.rewardConfirmation != null) closeGate()
        mutableState.update { it.copy(parentReport = null, review = ReviewPanelModel.empty(), gardenMap = null,
            rewards = null, rewardConfirmation = null, gardenCustomizationSelection = null, sourceMeaningOverlay = null) }
        backups.confirmRestore(previewId, approvedForeignImport)
    }
    override fun cancelRestore() = backups.cancelRestore()
    override fun configureCloud(endpoint: String, bearerToken: CharArray, consent: Boolean) = backups.configureCloud(endpoint, bearerToken, consent)
    override fun syncNow(passphrase: CharArray) {
        contentFeatures.stop()
        familyChallenges.invalidate()
        if (mutableState.value.gateAction == GateAction.VERIFY_FAMILY_CHALLENGE) closeGate()
        backups.syncNow(passphrase)
    }
    override fun disconnectCloud() = backups.disconnectCloud()
    override fun signUp(email: String, password: CharArray, consent: Boolean) = backups.signUp(email, password, consent)
    override fun signIn(email: String, password: CharArray, consent: Boolean) = backups.signIn(email, password, consent)
    override fun signOut() { contentFeatures.stop(); backups.signOut() }
    override fun clearLocalCloudSettings() = backups.clearLocalCloudSettings()
    override fun deleteParentAccount(confirmationEmail: String) { contentFeatures.stop(); backups.deleteParentAccount(confirmationEmail) }
    fun onDocumentResult(id: String, uri: android.net.Uri?) = backups.onDocumentResult(id, uri)
    fun claimNotificationPermissionRequest(id: String): Boolean = contentFeatures.claimNotificationPermissionRequest(id)
    fun onNotificationPermissionResult(id: String, granted: Boolean) = contentFeatures.onNotificationPermissionResult(id, granted)
}

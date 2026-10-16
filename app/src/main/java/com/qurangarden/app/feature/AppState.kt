package com.qurangarden.app.feature

import com.qurangarden.app.data.ChildRecord
import com.qurangarden.app.data.ChildConfiguration
import com.qurangarden.app.data.SessionRecord
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.learning.WeeklyMemorizationProgress
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.learning.ParentLearningReport
import com.qurangarden.core.learning.GardenMapOverview
import com.qurangarden.core.learning.LearningExerciseKind
import com.qurangarden.core.learning.LearningExerciseResult
import com.qurangarden.core.learning.GardenCustomizationSelection
import com.qurangarden.core.learning.GardenCustomization
import com.qurangarden.core.learning.GardenCustomizationRequest
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.settings.ReadingPreferences
import com.qurangarden.core.settings.InlineMeaningPreferences
import com.qurangarden.app.quran.AyahAudioState
import java.time.Instant

enum class ChildTab { GARDEN, LEARN, REVIEW, ACHIEVEMENTS, BAG }
enum class GateAction { OPEN_PARENT, VERIFY_SESSION, VERIFY_PASSAGE, VERIFY_REWARD_APPROVAL, VERIFY_REWARD_DELIVERY, VERIFY_FAMILY_CHALLENGE }
enum class UiNotice { INVALID_PIN, PIN_MISMATCH, WRONG_PIN, PIN_LOCKED, INVALID_PROFILE, STORAGE_ERROR, SOURCE_ERROR, SAVED, COMPLETED, REVIEW_FAILED, SESSION_IN_PROGRESS, PARENT_ACCESS_EXPIRED, PASSAGE_SAVED, PASSAGE_NEEDS_PRACTICE, REWARD_UNAVAILABLE, CUSTOMIZATION_UNAVAILABLE, CHALLENGE_UNAVAILABLE, CHALLENGE_SHARING_DEFERRED }

/** A draft belongs to one live parent grant; a new grant cannot reuse it. */
data class ChildProfileEditRequest(val childId: String, val securityEpoch: Int, val requestId: String,
    val configuration: ChildConfiguration) {
    init { require(configuration.child.id == childId) }
}

data class AppState(
    val loading: Boolean = true,
    val busy: Boolean = false,
    val fatalStorageError: Boolean = false,
    /** Sanitized diagnostic code only; populated and displayed exclusively in debug builds. */
    val storageDiagnostic: String? = null,
    val language: String = "ar",
    val readingPreferences: ReadingPreferences = ReadingPreferences(),
    val inlineMeaningPreferences: InlineMeaningPreferences = InlineMeaningPreferences(),
    val sourceMeaningOverlay: InlineMeaningScope? = null,
    val settingsOpen: Boolean = false,
    val pinReady: Boolean = false,
    val firstRunStep: FirstRunStep = FirstRunStep.WELCOME,
    val profiles: List<ChildRecord> = emptyList(),
    val selectedChildId: String? = null,
    val childConfiguration: ChildConfiguration? = null,
    val weeklyProgress: WeeklyMemorizationProgress? = null,
    val tab: ChildTab = ChildTab.GARDEN,
    val catalog: QuranCatalog? = null,
    val sourceUnavailable: Boolean = false,
    val selectedSurah: Int? = null,
    val progress: List<AyahProgress> = emptyList(),
    val review: ReviewPanelModel = ReviewPanelModel.empty(),
    val gardenUnlocks: List<String> = emptyList(),
    val session: SessionRecord? = null,
    val sessionVisible: Boolean = false,
    val passageRecall: PassageRecallDraft? = null,
    val practice: LearningPracticeRequest? = null,
    val gardenMap: GardenMapOverview? = null,
    val parentReport: ParentLearningReport? = null,
    val rewards: ParentRewardsPanelState? = null,
    val rewardConfirmation: RewardConfirmationRequest? = null,
    val familyChallenges: FamilyChallengeFeatureState = FamilyChallengeFeatureState(),
    val gardenCustomizationSelection: GardenCustomizationSelection? = null,
    val securityEpoch: Int = 0,
    val now: Instant = Instant.now(),
    val audio: AyahAudioState = AyahAudioState(),
    val content: ContentFeatureState = ContentFeatureState(),
    val backup: BackupSyncPanelModel = BackupSyncPanelModel(),
    val cloudAuth: SupabaseAuthPanelModel = SupabaseAuthPanelModel(),
    val parentOpen: Boolean = false,
    val gateAction: GateAction? = null,
    val deleteChildId: String? = null,
    val profileEdit: ChildProfileEditRequest? = null,
    val profileCreate: ChildProfileCreateRequest? = null,
    val notice: UiNotice? = null,
) {
    val activeChildCreation: ChildProfileCreateRequest?
        get() = profileCreate?.takeIf { !loading && !fatalStorageError && pinReady && parentOpen &&
            gateAction == null && !settingsOpen && profileEdit == null && deleteChildId == null &&
            it.securityEpoch == securityEpoch && profiles.none { child -> child.id == it.childId } }
    val child: ChildRecord? get() = profiles.firstOrNull { it.id == selectedChildId }
    val gardenCustomization get() = gardenCustomizationSelection?.takeIf {
        it.childId.toString() == selectedChildId
    }?.let { selection -> gardenMap?.takeIf { it.childId == selection.childId }?.let {
        GardenCustomization.resolve(selection, it)
    } }
    val selectedConfiguration: ChildConfiguration?
        get() = childConfiguration?.takeIf { child != null && it.child.id == selectedChildId }
    /** Parent controls and PIN always keep the device/parent preference. */
    val displayLanguage: String
        get() = if (!pinReady || parentOpen || gateAction != null || settingsOpen || child == null) language
        else selectedConfiguration?.settings?.uiLanguage?.languageTag ?: language
}

interface AppActions : ContentFeatureActions, BackupSyncPanelActions, SupabaseAuthPanelActions, ParentRewardsPanelActions, FamilyChallengePanelActions {
    fun retryLocalStorage()
    fun setLanguage(language: String)
    fun advanceFirstRun()
    fun backFirstRun()
    fun openReadingSettings()
    fun updateReadingPreferences(preferences: ReadingPreferences)
    fun updateInlineMeaningPreferences(scope: InlineMeaningScope, preferences: InlineMeaningPreferences)
    fun retryInlineMeanings(scope: InlineMeaningScope)
    fun isInlineMeaningSourceAllowed(scope: InlineMeaningScope, url: String): Boolean
    fun openSourceMeaning(scope: InlineMeaningScope)
    fun closeSourceMeaning(scope: InlineMeaningScope)
    fun isSourceMeaningLinkAllowed(scope: InlineMeaningScope, url: String): Boolean
    fun chooseGardenCustomization(request: GardenCustomizationRequest)
    fun chooseAudioReader(request: ParentAudioReaderRequest)
    fun setupPin(pin: String, confirmation: String)
    fun addChild(name: String, age: AgeBand)
    fun requestAddChild()
    fun createChildProfileAndPlan(childId: String, name: String, age: AgeBand, dailyAyahs: Int,
        uiLanguage: AppLanguage?, avatarRef: String?, plan: MemorizationPlan?, securityEpoch: Int,
        requestId: String)
    fun cancelAddChild(requestId: String)
    fun selectChild(id: String)
    fun selectTab(tab: ChildTab)
    fun openParent()
    fun confirmPin(pin: String, parentConfirmed: Boolean = false)
    fun closeGate()
    fun lockParent()
    fun openSurah(number: Int)
    fun startSession(key: AyahKey)
    fun resumeSession()
    fun revealSessionText()
    fun playAudio(key: AyahKey)
    fun pauseAudio()
    fun advanceSession(success: Boolean = true)
    fun finishSession()
    fun startPassage(target: PassageRecallTarget)
    fun hidePassageText(eventId: String)
    fun revealPassageHelp(eventId: String)
    fun assessPassage(eventId: String, success: Boolean)
    fun restartPassage(eventId: String)
    fun cancelPassage(eventId: String)
    fun requestExercise(key: AyahKey)
    fun chooseExercise(requestId: String, kind: LearningExerciseKind)
    fun recordExerciseResult(result: LearningExerciseResult)
    fun playExerciseAudio(requestId: String, key: AyahKey)
    fun cancelExercise(requestId: String)
    fun startPassageCare(childId: String, securityEpoch: Int, eventId: String)
    fun jumpToGardenAyah(childId: String, securityEpoch: Int, key: AyahKey)
    fun goBack()
    fun dismissNotice()
    fun savePlan(childId: String, dailyAyahs: Int)
    fun requestEditChild(childId: String)
    fun saveChildProfile(childId: String, name: String, age: AgeBand, securityEpoch: Int, requestId: String)
    fun saveChildProfileAndPlan(childId: String, name: String, age: AgeBand, dailyAyahs: Int,
        uiLanguage: AppLanguage?, avatarRef: String?, plan: MemorizationPlan?, securityEpoch: Int,
        requestId: String)
    fun cancelEditChild(requestId: String)
    fun requestDeleteChild(childId: String)
    fun confirmDeleteChild()
    fun cancelDeleteChild()
}

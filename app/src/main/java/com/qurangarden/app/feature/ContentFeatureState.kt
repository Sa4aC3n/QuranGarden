package com.qurangarden.app.feature

import com.qurangarden.core.journey.*
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.audio.RepetitionMode
import com.qurangarden.core.content.ReviewedContentUse

data class ContentFeatureState(
    val meaning: MeaningPanelModel = MeaningPanelModel(),
    val inlineMeanings: Map<AyahKey, InlineMeaningPanelModel> = emptyMap(),
    val journeyMeanings: JourneyMeaningsPanelModel? = null,
    val journeys: JourneysPanelModel = JourneysPanelModel(),
    val habits: HabitAnchorsPanelModel = HabitAnchorsPanelModel(),
    val downloads: AudioDownloadsPanelModel = AudioDownloadsPanelModel(),
    val audioReaders: List<AudioReaderChoice> = emptyList(),
    val companion: CompanionPanelModel? = null,
    val guidedAudio: GuidedAudioPanelModel? = null,
    val selectedJourneyType: JourneyType? = null,
    val notificationPermissionRequest: HabitReminderPermissionRequest? = null,
    val reviewedLibrary: ReviewedLibraryPanelModel? = null,
    val reviewedCard: ReviewedCardPanelModel? = null,
)

/** Transient, explicit parent intent. It never survives a revoked parent grant or app restart. */
data class HabitReminderPermissionRequest(val id: String, val childId: String,
    val anchorId: String, val securityEpoch: Int)

enum class HabitReminderNotice {
    ENABLED, DISABLED, PERMISSION_REQUIRED, SYSTEM_SETTINGS_REQUIRED, CLOCK_REQUIRED, INVALID_CLOCK,
    AUTHORIZATION_REQUIRED, UNAVAILABLE
}

/** Original source records for every target of one uncompleted meaning activity. */
data class JourneyMeaningsPanelModel(
    val id: String,
    val childId: String,
    val securityEpoch: Int,
    val meanings: List<MeaningPanelModel>,
)

interface ContentFeatureActions : AudioDownloadPanelActions {
    fun openReviewedContent(use: ReviewedContentUse, ayah: AyahKey? = null)
    fun selectReviewedCard(requestId: String, position: Int)
    fun acknowledgeReviewedCard(requestId: String)
    fun closeReviewedContent()
    fun reloadMeanings()
    fun showMeaning(key: AyahKey)
    fun openJourney(type: JourneyType)
    fun runJourneyStep(type: JourneyType, index: Int)
    fun confirmJourneyMeanings(previewId: String)
    fun closeJourneyMeanings()
    fun saveHabit(type: HabitAnchorType, journeyType: JourneyType, labelAr: String, labelEn: String,
        clockTime: String = "")
    fun setHabitEnabled(id: String, enabled: Boolean)
    fun deleteHabit(id: String)
    fun setHabitClock(id: String, clockTime: String)
    fun setHabitReminderEnabled(id: String, enabled: Boolean)
    fun openCompanion(mode: CompanionMode)
    fun selectCompanionAyah(index: Int)
    fun setCompanionRepeatCount(count: Int)
    fun playCompanion()
    fun pauseCompanion()
    fun closeCompanion()
    fun startPassiveListening(childId: String, securityEpoch: Int, timerMinutes: Int)
    fun pausePassiveListening(childId: String, securityEpoch: Int)
    fun resumePassiveListening(childId: String, securityEpoch: Int)
    fun stopPassiveListening(childId: String, securityEpoch: Int)
    fun openGuidedAudio(key: AyahKey)
    fun configureGuidedAudio(startAyah: Int, endAyah: Int, mode: RepetitionMode,
        repeatCount: Int, pauseMillis: Long, playbackRate: Float)
    fun playGuidedAudio()
    fun pauseGuidedAudio()
    fun continueGuidedChild()
    fun replayGuidedChild()
    fun selectGuidedAyah(index: Int)
    fun closeGuidedAudio()
}

package com.qurangarden.app.feature

import com.qurangarden.core.journey.*
import com.qurangarden.core.model.AyahKey

data class ContentFeatureState(
    val meaning: MeaningPanelModel = MeaningPanelModel(),
    val journeyMeanings: JourneyMeaningsPanelModel? = null,
    val journeys: JourneysPanelModel = JourneysPanelModel(),
    val habits: HabitAnchorsPanelModel = HabitAnchorsPanelModel(),
    val downloads: AudioDownloadsPanelModel = AudioDownloadsPanelModel(),
    val companion: CompanionPanelModel? = null,
    val selectedJourneyType: JourneyType? = null,
)

/** Original source records for every target of one uncompleted meaning activity. */
data class JourneyMeaningsPanelModel(
    val id: String,
    val childId: String,
    val securityEpoch: Int,
    val meanings: List<MeaningPanelModel>,
)

interface ContentFeatureActions : AudioDownloadPanelActions {
    fun reloadMeanings()
    fun showMeaning(key: AyahKey)
    fun openJourney(type: JourneyType)
    fun runJourneyStep(type: JourneyType, index: Int)
    fun confirmJourneyMeanings(previewId: String)
    fun closeJourneyMeanings()
    fun saveHabit(type: HabitAnchorType, journeyType: JourneyType, labelAr: String, labelEn: String)
    fun setHabitEnabled(id: String, enabled: Boolean)
    fun deleteHabit(id: String)
    fun openCompanion(mode: CompanionMode)
    fun selectCompanionAyah(index: Int)
    fun setCompanionRepeatCount(count: Int)
    fun playCompanion()
    fun pauseCompanion()
    fun closeCompanion()
}

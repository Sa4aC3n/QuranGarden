package com.qurangarden.app.feature

import android.content.Context
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.downloads.AudioDownloads
import com.qurangarden.app.journey.JourneyRepository
import com.qurangarden.app.quran.*
import com.qurangarden.app.quran.meanings.*
import com.qurangarden.core.journey.*
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One child boundary for source display, saved activities and explicitly requested playback. */
class ContentFeatureController(
    private val context: Context,
    private val database: QuranGardenDatabase,
    private val scope: CoroutineScope,
    private val appState: () -> AppState,
    private val audio: AndroidAyahAudio,
    private val isParentAuthorized: () -> Boolean,
    private val isForeground: () -> Boolean,
    private val startSession: (AyahKey) -> Unit,
    private val onError: () -> Unit,
    private val onParentAccessRequested: () -> Unit,
) : ContentFeatureActions {
    private val mutable = MutableStateFlow(ContentFeatureState())
    val state: StateFlow<ContentFeatureState> = mutable.asStateFlow()
    private val mutex = Mutex()
    @Volatile private var operationEpoch: Int? = null
    private val journeys = JourneyRepository(database, parentIsAuthorized = {
        isParentAuthorized() && operationEpoch == appState().securityEpoch
    })
    private val downloads = AudioDownloads(context, isParentAuthorized)
    private val meanings = mutableMapOf<MeaningLanguage, MeaningLoadResult>()
    private var catalog: QuranCatalog? = null
    private var audioCatalog: MappedAudioCatalog? = null
    private var selectedMeaning: AyahKey? = null
    private var companion: com.qurangarden.core.journey.CompanionState? = null
    private var companionChild: String? = null
    private var continuePlayback = false
    private var playbackEpoch = 0L
    private var listeningJourney: Pair<JourneyKey, Int>? = null
    private var pendingMeaningReview: PendingMeaningReview? = null

    private data class PendingMeaningReview(val id: String, val key: JourneyKey, val index: Int,
        val targets: List<AyahKey>, val securityEpoch: Int)

    init {
        scope.launch { downloads.state.collect { refreshDownloads() } }
        scope.launch { audio.state.collect { playback ->
            renderCompanion()
            if (playback.phase == AudioPlaybackPhase.ENDED && continuePlayback) {
                val expectedPlaybackEpoch = playbackEpoch
                continuePlayback = false
                mutate {
                    val current = companion ?: return@mutate
                    if (expectedPlaybackEpoch != playbackEpoch || !mayPlay() || playback.key != current.currentAyah) return@mutate
                    val next = current.next()
                    if (next == null) {
                        listeningJourney?.let { (key, index) ->
                            if (key.childId.toString() == appState().selectedChildId) journeys.acknowledge(key, index)
                        }
                        listeningJourney = null
                        refreshChild()
                    } else {
                        companion = next
                        journeys.saveCompanion(next.session.childId.toString(), next)
                        if (expectedPlaybackEpoch == playbackEpoch && mayPlay()) {
                            continuePlayback = true; audio.play(next.currentAyah)
                        }
                        renderCompanion()
                    }
                }
            }
        } }
    }

    suspend fun initialize(quran: QuranCatalog) {
        catalog = quran
        loadMeanings()
        audioCatalog = try { withContext(Dispatchers.IO) { AndroidAudioCatalogLoader(context.assets).load(quran) } }
            catch (_: Exception) { null }
        try { downloads.initialize() } catch (_: Exception) { /* typed unavailable source shown */ }
        refreshDownloads()
    }

    private suspend fun loadMeanings() {
        val quran = catalog ?: return
        MeaningLanguage.entries.forEach { language ->
            meanings[language] = AndroidMeaningProvider(context.assets).load(quran, language)
        }
    }

    fun hasMeaning(key: AyahKey): Boolean = available()?.catalog?.meaning(key) != null
    private fun available() = meanings[if (appState().language == "ar") MeaningLanguage.AR else MeaningLanguage.EN]
        as? MeaningLoadResult.Available

    fun meaningFor(key: AyahKey?): MeaningPanelModel {
        val loaded = available()
        val record = key?.let { loaded?.catalog?.meaning(it) }
        val source = loaded?.provenance
        return MeaningPanelModel(
            availability = if (record != null) MeaningPanelAvailability.AVAILABLE else MeaningPanelAvailability.UNAVAILABLE,
            key = key, text = record?.text, footnotes = record?.footnotes, language = appState().language,
            title = source?.title, publisher = source?.publisher, version = source?.contentVersion,
            sourceUrl = source?.sourceUrl, rightsUrl = source?.rightsUrl,
        )
    }

    suspend fun refreshChild() {
        val snapshot = appState()
        val child = snapshot.child
        if (pendingMeaningReview?.let { it.key.childId.toString() != child?.id || it.securityEpoch != snapshot.securityEpoch } == true) {
            closeJourneyMeanings()
        }
        refreshDownloads()
        if (child == null || catalog == null) {
            stop()
            companion = null
            mutable.update { it.copy(journeys = JourneysPanelModel(), habits = HabitAnchorsPanelModel(),
                companion = null, meaning = meaningFor(null), selectedJourneyType = null) }
            return
        }
        if (companionChild != child.id) {
            stop(); companion = null; selectedMeaning = null; companionChild = child.id
            mutable.update { it.copy(companion = null, selectedJourneyType = null) }
        }
        val quran = checkNotNull(catalog)
        val proposed = proposedAyahs(snapshot, quran)
        val candidates = (proposed + snapshot.progress.map { it.ayah }).toSet()
        val content = JourneyContentAvailability(verifiedMeaningAyahs = candidates.filter(::hasMeaning).toSet())
        val plans = JourneyType.entries.map { type ->
            if (type == JourneyType.EVENING) journeys.previewToday(child.id, type, proposed, content)
            else journeys.today(child.id, type, proposed, content)
        }
        val anchors = journeys.anchors(child.id)
        if (appState().selectedChildId != child.id) return
        val selected = mutable.value.selectedJourneyType?.let { type -> plans.firstOrNull { it.key.type == type } }
        val key = snapshot.session?.takeIf { snapshot.sessionVisible }?.let { AyahKey(it.surah, it.rangeStart) } ?: selectedMeaning
        mutable.update { it.copy(
            meaning = meaningFor(key),
            journeys = JourneysPanelModel(plans.map { JourneyChoicePanelModel(it.key.type, it.key.localDate,
                it.completedCount, it.items.size, it.completedAt != null) }, selected?.panel(),
                companionAvailable = candidates.isNotEmpty()),
            habits = HabitAnchorsPanelModel(anchors.map { HabitAnchorPanelModel(it.id.toString(), it.type,
                it.journeyType, it.labelAr, it.labelEn, it.enabled) }, isParentAuthorized(), language = snapshot.language),
        ) }
        renderCompanion()
        renderJourneyMeanings()
    }

    private fun proposedAyahs(snapshot: AppState, quran: QuranCatalog): List<AyahKey> {
        val child = snapshot.child ?: return emptyList()
        val learned = snapshot.progress.map { it.ayah }.toSet()
        return quran.verses(snapshot.selectedSurah ?: 114).map { it.key }
            .filterNot { it in learned }.take(child.dailyAyahs)
    }

    private fun DailyJourney.panel() = JourneyPanelModel(key.type, key.localDate, reviewOnly,
        completedAt != null, items.map { JourneyStepPanelModel(it.index, it.kind, it.status,
            it.targetAyahs, it.unavailableReason, currentItem?.index == it.index) })

    override fun reloadMeanings() = mutate { loadMeanings(); refreshChild() }
    override fun showMeaning(key: AyahKey) = mutate {
        if (catalog?.verse(key) == null) return@mutate
        selectedMeaning = key; mutable.update { it.copy(meaning = meaningFor(key)) }
    }
    override fun openJourney(type: JourneyType) = mutate {
        mutable.update { it.copy(selectedJourneyType = type) }; refreshChild()
    }
    override fun runJourneyStep(type: JourneyType, index: Int) = mutate {
        val snapshot = appState()
        val child = snapshot.child ?: return@mutate
        val proposed = proposedAyahs(snapshot, checkNotNull(catalog))
        val content = JourneyContentAvailability(verifiedMeaningAyahs =
            (proposed + snapshot.progress.map { it.ayah }).filter(::hasMeaning).toSet())
        val plan = journeys.today(child.id, type, proposed, content)
        if (!isForeground() || appState().selectedChildId != child.id ||
            appState().securityEpoch != snapshot.securityEpoch) return@mutate
        val key = plan.key
        val item = plan.currentItem?.takeIf { it.index == index } ?: return@mutate
        if (item.kind.requiresVerifiedRecall) {
            val missing = withContext(Dispatchers.IO) { item.targetAyahs.firstOrNull {
                database.journeyDao().latestVerifiedRecall(child.id, it.surah, it.ayah,
                    plan.generatedAt.toEpochMilli(), System.currentTimeMillis()) == null
            } }
            if (appState().selectedChildId != child.id) return@mutate
            if (missing != null) startSession(missing) else { journeys.completeFromStoredRecall(key, index); refreshChild() }
        } else if (item.kind == JourneyStepKind.LISTEN) {
            listeningJourney = null
            if (startCompanion(CompanionMode.DAY_COMPANION, item.targetAyahs)) listeningJourney = key to index
        } else if (item.kind == JourneyStepKind.MEANING) {
            if (item.targetAyahs.any { !hasMeaning(it) }) { onError(); return@mutate }
            pendingMeaningReview = PendingMeaningReview(UUID.randomUUID().toString(), key, index,
                item.targetAyahs, snapshot.securityEpoch)
            renderJourneyMeanings()
        } else {
            journeys.acknowledge(key, index); refreshChild()
        }
    }

    private fun renderJourneyMeanings() {
        val review = pendingMeaningReview
        mutable.update { it.copy(journeyMeanings = review?.let { pending ->
            JourneyMeaningsPanelModel(pending.id, pending.key.childId.toString(), pending.securityEpoch,
                pending.targets.map(::meaningFor))
        }) }
    }

    override fun confirmJourneyMeanings(previewId: String) = mutate {
        val review = pendingMeaningReview?.takeIf { it.id == previewId &&
            it.securityEpoch == appState().securityEpoch &&
            it.key.childId.toString() == appState().selectedChildId } ?: return@mutate
        if (review.targets.any { !hasMeaning(it) }) { onError(); return@mutate }
        journeys.completeMeaningReview(review.key, review.index, review.targets)
        closeJourneyMeanings()
        refreshChild()
    }

    override fun closeJourneyMeanings() {
        pendingMeaningReview = null
        mutable.update { it.copy(journeyMeanings = null) }
    }

    override fun saveHabit(type: HabitAnchorType, journeyType: JourneyType, labelAr: String, labelEn: String) = mutate {
        check(isParentAuthorized())
        val child = appState().child ?: return@mutate
        val fallback = type.name.lowercase().replace('_', ' ')
        val anchor = HabitAnchor(UUID.randomUUID(), ChildId.parse(child.id), type,
            labelAr.ifBlank { fallback }, labelEn.ifBlank { fallback }, journeyType = journeyType)
        check(isParentAuthorized()); journeys.saveAnchor(child.id, anchor); refreshChild()
    }
    override fun setHabitEnabled(id: String, enabled: Boolean) = mutate {
        check(isParentAuthorized()); val child = appState().child ?: return@mutate
        val anchor = journeys.anchors(child.id).firstOrNull { it.id.toString() == id } ?: return@mutate
        check(isParentAuthorized()); journeys.saveAnchor(child.id, anchor.copy(enabled = enabled)); refreshChild()
    }
    override fun deleteHabit(id: String) = mutate {
        check(isParentAuthorized()); val child = appState().child ?: return@mutate
        journeys.deleteAnchor(child.id, UUID.fromString(id)); refreshChild()
    }

    override fun openCompanion(mode: CompanionMode) = mutate {
        listeningJourney = null
        val current = appState(); val child = current.child ?: return@mutate
        val saved = journeys.companion(child.id)
        val targets = (current.progress.map { it.ayah } + checkNotNull(catalog)
            .verses(current.selectedSurah ?: 114).map { it.key }).distinct().take(20)
        if (saved != null && saved.session.mode == mode) {
            stop(); companion = saved; companionChild = child.id; renderCompanion()
        } else startCompanion(mode, targets)
    }
    private suspend fun startCompanion(mode: CompanionMode, targets: List<AyahKey>): Boolean {
        val child = appState().child ?: return false
        if (targets.isEmpty() || targets.any { catalog?.verse(it) == null }) return false
        stop()
        companion = com.qurangarden.core.journey.CompanionState(CompanionSession(ChildId.parse(child.id), mode, targets.take(20)))
        companionChild = child.id
        journeys.saveCompanion(child.id, checkNotNull(companion)); renderCompanion()
        return appState().selectedChildId == child.id
    }
    override fun selectCompanionAyah(index: Int) = mutate {
        val current = companion ?: return@mutate
        if (index !in current.session.ayahs.indices || appState().selectedChildId != companionChild) return@mutate
        listeningJourney = null
        stop(); companion = current.copy(currentAyahIndex = index, currentRepeatIndex = 0)
        journeys.saveCompanion(checkNotNull(companionChild), checkNotNull(companion)); renderCompanion()
    }
    override fun setCompanionRepeatCount(count: Int) = mutate {
        val current = companion ?: return@mutate
        listeningJourney = null
        require(count in 1..10); stop()
        companion = current.copy(session = current.session.copy(repeatCount = count), currentRepeatIndex = 0)
        journeys.saveCompanion(checkNotNull(companionChild), checkNotNull(companion)); renderCompanion()
    }
    private fun mayPlay() = isForeground() && appState().selectedChildId == companionChild &&
        !appState().parentOpen && appState().gateAction == null && mutable.value.companion != null
    override fun playCompanion() {
        val current = companion ?: return
        if (mayPlay()) { playbackEpoch++; continuePlayback = true; audio.play(current.currentAyah) }
    }
    override fun pauseCompanion() { playbackEpoch++; continuePlayback = false; audio.pause(); renderCompanion() }
    override fun closeCompanion() { stop(); companion = null; listeningJourney = null; mutable.update { it.copy(companion = null) } }
    fun stop() { playbackEpoch++; continuePlayback = false; audio.stop() }
    private fun renderCompanion() {
        val current = companion ?: return
        if (appState().selectedChildId != companionChild) return
        val playback = audio.state.value
        mutable.update { it.copy(companion = CompanionPanelModel(current.session.mode, current.session.ayahs,
            current.currentAyahIndex, catalog?.verse(current.currentAyah)?.arabic,
            playback.availability == AudioAvailability.AVAILABLE,
            playback.key == current.currentAyah && playback.phase == AudioPlaybackPhase.PLAYING,
            playback.phase == AudioPlaybackPhase.BUFFERING, current.session.repeatCount,
            audioError = playback.error != null)) }
    }

    private fun refreshDownloads() {
        val current = appState(); val source = audioCatalog
        mutable.update { it.copy(downloads = AudioDownloadsPanelModel(
            choices = catalog?.surahs?.mapNotNull { surah -> source?.chapter(surah.number)?.let { chapter ->
                AudioSurahPanelModel(surah.number, if (current.language == "ar") surah.nameAr else surah.nameEn,
                    com.qurangarden.core.downloads.AudioDownloadRules.estimateBytes(chapter.lastCanonicalEndMs))
            } } ?: emptyList(),
            downloads = downloads.state.value.map { row -> AudioDownloadItemPanelModel(row.id, row.surah,
                catalog?.surah(row.surah)?.let { if (current.language == "ar") it.nameAr else it.nameEn }
                    ?: row.surah.toString(), row.status, row.downloadedBytes,
                row.totalBytes, row.wifiOnly, row.error) },
            reciterName = source?.reciterName, sourceAvailable = source != null,
            parentAuthorized = isParentAuthorized(), busy = current.busy,
        )) }
    }
    override fun requestParentAccess() = onParentAccessRequested()
    override fun requestDownload(surah: Int, wifiOnly: Boolean) = mutate { downloads.request(setOf(surah), wifiOnly) }
    override fun pauseDownload(id: String) = mutate { downloads.pause(id) }
    override fun resumeDownload(id: String) = mutate { downloads.resume(id) }
    override fun retryDownload(id: String) = mutate { downloads.retry(id) }
    override fun deleteDownload(id: String) = mutate { downloads.delete(id) }
    override fun setWifiOnly(id: String, wifiOnly: Boolean) = mutate { downloads.setWifiOnly(id, wifiOnly) }

    private fun mutate(block: suspend () -> Unit) {
        val expectedEpoch = appState().securityEpoch
        val expectedChild = appState().selectedChildId
        scope.launch {
            mutex.withLock {
                if (!isForeground() || expectedEpoch != appState().securityEpoch ||
                    expectedChild != appState().selectedChildId) return@withLock
                operationEpoch = expectedEpoch
                try { block() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { onError() }
                finally { operationEpoch = null; refreshDownloads() }
            }
        }
    }
}

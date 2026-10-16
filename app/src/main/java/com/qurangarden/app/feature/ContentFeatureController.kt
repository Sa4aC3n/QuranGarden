package com.qurangarden.app.feature

import android.content.Context
import android.database.sqlite.SQLiteException
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.downloads.AudioDownloads
import com.qurangarden.app.downloads.AudioDownloadException
import com.qurangarden.core.downloads.AudioDownloadError
import com.qurangarden.app.journey.JourneyRepository
import com.qurangarden.app.quran.*
import com.qurangarden.app.quran.meanings.*
import com.qurangarden.app.content.*
import com.qurangarden.core.content.*
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.app.reminders.HabitReminderEnableResult
import com.qurangarden.app.reminders.HabitReminderScheduler
import com.qurangarden.core.journey.*
import com.qurangarden.core.audio.*
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.learning.GardenSourceSections
import com.qurangarden.core.downloads.AudioPackPlanning
import com.qurangarden.core.downloads.AudioDownloadRules
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.reminders.HabitReminderSchedule
import java.time.format.DateTimeFormatter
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
    private val startPassage: (PassageRecallTarget) -> Unit,
) : ContentFeatureActions {
    private val mutable = MutableStateFlow(ContentFeatureState())
    val state: StateFlow<ContentFeatureState> = mutable.asStateFlow()
    private val mutex = Mutex()
    @Volatile private var operationEpoch: Int? = null
    @Volatile private var operationDownloadScope: AudioDownloadConsentScope? = null
    private val journeys = JourneyRepository(database, parentIsAuthorized = {
        isParentAuthorized() && operationEpoch == appState().securityEpoch
    }, catalogProvider = { catalog })
    private val downloads = AudioDownloads(context) {
        isParentAuthorized() && isForeground() && operationEpoch == appState().securityEpoch &&
            (operationDownloadScope?.mayCommit(appState(), isForeground(), audioCatalog?.sourceIdentity) != false)
    }
    private val reminders = HabitReminderScheduler(context)
    private var pendingNotificationPermission: HabitReminderPermissionRequest? = null
    private var notificationPermissionClaimed = false
    private var habitReminderNotice: HabitReminderNotice? = null
    private var habitReminderNoticeChild: String? = null
    private val meanings = mutableMapOf<MeaningLanguage, MeaningLoadResult>()
    private val meaningAyahs = mutableMapOf<MeaningLanguage, Set<AyahKey>>()
    private val learningSourcesMutex = Mutex()
    private var learningSourcesPrepared = false
    private var catalog: QuranCatalog? = null
    private var audioCatalog: MappedAudioCatalog? = null
    private var readerSources: Map<AudioReader, AudioReaderInfo> = emptyMap()
    private val readerPreparation = AudioReaderPreparation()
    private var sourceSections: GardenSourceSections? = null
    private var downloadActionError: AudioDownloadError? = null
    private var selectedMeaning: AyahKey? = null
    private var companion: com.qurangarden.core.journey.CompanionState? = null
    private var companionChild: String? = null
    private var continuePlayback = false
    private var companionRequestId: Long? = null
    private var playbackEpoch = 0L
    private var listeningJourney: Pair<JourneyKey, Int>? = null
    private var pendingMeaningReview: PendingMeaningReview? = null
    private var guided: GuidedPlaybackState? = null
    private var guidedChild: String? = null
    private var guidedSecurityEpoch = 0
    private var guidedIntervalJob: Job? = null
    private var guidedRequestId: Long? = null
    private var guidedWasPlaying = false
    private var guidedOpeningId = 0L
    private val passiveListening = PassiveListeningController(context, ::passiveEligibility)
    private var passivePanelChild: String? = null
    private val guidedPreferences = GuidedAudioPreferencesStore(context)
    private var reviewedLibrary: ReviewedContentLibrary? = null
    @Volatile private var reviewedRequest: ReviewedCardPanelModel? = null
    @Volatile private var reviewedJourney: Pair<JourneyKey, Int>? = null

    private data class PendingMeaningReview(val id: String, val key: JourneyKey, val index: Int,
        val targets: List<AyahKey>, val securityEpoch: Int)
    private class HabitReminderAuthorizationException : IllegalStateException("Fresh parent authorization is required.")

    init {
        scope.launch { passiveListening.state.collect { renderCompanion() } }
        scope.launch { downloads.state.collect { refreshDownloads() } }
        scope.launch { audio.state.collect { playback ->
            renderCompanion()
            renderGuidedAudio()
            consumeGuidedPlayback(playback)
            if (playback.phase == AudioPlaybackPhase.ENDED && continuePlayback &&
                companionRequestId == playback.requestId) {
                val expectedPlaybackEpoch = playbackEpoch
                continuePlayback = false
                companionRequestId = null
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
                            companionRequestId = audio.state.value.requestId
                        }
                        renderCompanion()
                    }
                }
            }
        } }
    }

    suspend fun initialize(quran: QuranCatalog, verifiedSections: GardenSourceSections? = null) {
        catalog = quran
        sourceSections = withContext(Dispatchers.Default) {
            verifiedSections?.takeIf { runCatching { it.validateAgainst(quran) }.isSuccess }
        }
        val sources = withContext(Dispatchers.IO) {
            AudioReader.entries.mapNotNull { reader ->
                try { reader to AndroidAudioCatalogLoader(context.assets).readerInfo(quran, reader) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            }.toMap()
        }
        readerSources = java.util.Collections.unmodifiableMap(sources)
        mutable.update { it.copy(audioReaders = AudioReader.entries.mapNotNull { reader -> sources[reader]?.let {
            source -> AudioReaderChoice(reader, source.reciterName, source.rewaya)
        } }) }
        // The saved child choice is loaded by refreshChild before any playback can become available.
        refreshDownloads()
    }

    fun availableReaders(): Set<AudioReader> = readerSources.keys

    private suspend fun prepareLearningSources() = learningSourcesMutex.withLock {
        if (learningSourcesPrepared) return@withLock
        val quran = catalog ?: return@withLock
        loadMeanings()
        val editorial = AndroidReviewedContentProvider(context.assets).load(quran)
        reviewedLibrary = when (editorial) {
            is ReviewedContentLoadResult.Available -> editorial.library
            is ReviewedContentLoadResult.Unavailable -> if (editorial.reason ==
                ReviewedContentUnavailableReason.HUMAN_LIBRARY_NOT_ADMITTED) {
                // Reuse the exact sources already loaded above. A damaged admitted editorial
                // library cannot silently turn into a different content set.
                (AndroidAnnualSourceReadingProvider().load(quran,
                    meanings[MeaningLanguage.AR], meanings[MeaningLanguage.EN]) as?
                    ReviewedContentLoadResult.Available)?.library
            } else null
        }
        learningSourcesPrepared = true
    }

    private fun selectedAudioReader(current: AppState = appState()): AudioReader =
        current.selectedConfiguration?.audioReaderSelection?.reader ?: AudioReader.DEFAULT

    private suspend fun synchronizeSelectedReader(snapshot: AppState) {
        val childId = snapshot.child?.id ?: return
        if (snapshot.selectedConfiguration == null) return
        val quran = catalog ?: return
        val reader = selectedAudioReader(snapshot)
        val preparation = readerPreparation.begin(ChildId.parse(childId), reader) ?: return
        val activePassive = passiveListening.state.value
        val preserveExistingPassive = preparation.firstApplication && activePassive.childId?.toString() == childId &&
            activePassive.reader == reader && readerSources.containsKey(reader) &&
            activePassive.phase in setOf(PassiveListeningPhase.PLAYING, PassiveListeningPhase.PAUSED) &&
            !snapshot.parentOpen && snapshot.gateAction == null && !snapshot.settingsOpen &&
            !snapshot.sessionVisible && snapshot.passageRecall == null && snapshot.practice == null &&
            snapshot.sourceMeaningOverlay == null && snapshot.content.journeyMeanings == null &&
            snapshot.content.reviewedCard == null && !snapshot.sourceUnavailable && !snapshot.fatalStorageError
        if (!preserveExistingPassive) {
            stop()
            companion = null; companionChild = null; listeningJourney = null
            clearGuidedAudio()
        }
        audioCatalog = null
        refreshDownloads()
        try { audio.initialize(quran, reader) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (storage: SQLiteException) { throw storage }
        catch (_: Exception) { if (selectedReaderPreparationIsCurrent(preparation)) audio.stop() }
        // A prior source load may finish after a newer owner has already prepared its
        // downloads. Do not let that continuation enter the serialized download loader.
        if (!selectedReaderPreparationIsCurrent(preparation)) {
            if (readerPreparation.clearIfCurrent(preparation)) audio.stop()
            return
        }
        val prepared = audio.preparedCatalog(reader)?.takeIf {
            it.sourceIdentity == readerSources[reader]?.sourceIdentity
        }
        if (prepared == null) {
            audio.stop()
            refreshDownloads()
            return
        }
        try { downloads.initialize(reader, prepared) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (storage: SQLiteException) { throw storage }
        catch (_: Exception) { /* A missing selected source stays unavailable, without fallback. */ }
        // A background epoch revokes actions, not immutable metadata preparation. Nothing here plays.
        if (!selectedReaderPreparationIsCurrent(preparation)) {
            if (readerPreparation.clearIfCurrent(preparation)) audio.stop()
            return
        }
        audioCatalog = prepared
        refreshDownloads()
    }

    private fun selectedReaderPreparationIsCurrent(preparation: AudioReaderPreparation.Request): Boolean {
        val live = appState()
        val reader = live.selectedConfiguration?.let { it.audioReaderSelection?.reader ?: AudioReader.DEFAULT }
        return readerPreparation.mayPublish(preparation, live.child?.id?.let(ChildId::parse), reader)
    }

    private suspend fun loadMeanings() {
        val quran = catalog ?: return
        MeaningLanguage.entries.forEach { language ->
            meanings[language] = AndroidMeaningProvider(context.assets).load(quran, language)
            val loaded = meanings[language] as? MeaningLoadResult.Available
            meaningAyahs[language] = withContext(Dispatchers.Default) {
                if (loaded == null) emptySet() else quran.surahs.asSequence()
                    .flatMap { quran.verses(it.number).asSequence() }
                    .filter { loaded.catalog.meaning(it.key) != null }.map { it.key }.toSet()
            }
        }
    }

    fun hasMeaning(key: AyahKey): Boolean = available()?.catalog?.meaning(key) != null
    private fun available() = meanings[if (appState().displayLanguage == "ar") MeaningLanguage.AR else MeaningLanguage.EN]
        as? MeaningLoadResult.Available
    private fun availableMeaningAyahs(): Set<AyahKey> =
        available()?.catalog?.language?.let { meaningAyahs[it] } ?: emptySet()

    fun meaningFor(key: AyahKey?): MeaningPanelModel {
        val loaded = available()
        val record = key?.let { loaded?.catalog?.meaning(it) }
        val source = loaded?.provenance
        return MeaningPanelModel(
            availability = if (record != null) MeaningPanelAvailability.AVAILABLE else MeaningPanelAvailability.UNAVAILABLE,
            key = key, text = record?.text, footnotes = record?.footnotes, language = appState().displayLanguage,
            title = source?.title, publisher = source?.publisher, version = source?.contentVersion,
            sourceUrl = source?.sourceUrl, rightsUrl = source?.rightsUrl,
        )
    }

    /** Only current visible source stages receive original, independently checked language records. */
    fun inlineMeaningFor(identity: InlineMeaningScope): InlineMeaningPanelModel? = catalog?.takeIf {
        it.verse(identity.ayah) != null
    }?.let { InlineMeaningPanelModel.prepare(identity, it, meanings[MeaningLanguage.AR], meanings[MeaningLanguage.EN]) }

    fun refreshInlineMeanings() {
        val current = appState()
        val quran = catalog
        val child = current.child
        val keys = when {
            quran == null || child == null -> emptyList()
            current.sessionVisible -> current.session?.let {
                listOf(AyahKey(it.surah, it.rangeStart))
            }.orEmpty()
            current.tab == ChildTab.LEARN -> current.selectedSurah?.let { quran.verses(it).map { verse -> verse.key } }.orEmpty()
            else -> emptyList()
        }
        val panels = if (quran == null || child == null) emptyMap() else keys.mapNotNull { key ->
            val identity = InlineMeaningScope(ChildId.parse(child.id), current.securityEpoch, key)
            if (!InlineMeaningAccess.canShow(current, identity, isForeground())) null else key to
                InlineMeaningPanelModel.prepare(identity, quran, meanings[MeaningLanguage.AR], meanings[MeaningLanguage.EN])
        }.toMap()
        mutable.update { it.copy(inlineMeanings = panels) }
    }

    fun retryInlineMeanings(identity: InlineMeaningScope) = mutate {
        if (!InlineMeaningAccess.canShow(appState(), identity, isForeground())) return@mutate
        loadMeanings()
        refreshInlineMeanings()
    }

    /** A reader preference changes playback sources, without rereading unrelated child records. */
    suspend fun refreshSelectedAudioReader() {
        val snapshot = appState()
        synchronizeSelectedReader(snapshot)
        if (appState().selectedChildId != snapshot.selectedChildId ||
            appState().securityEpoch != snapshot.securityEpoch ||
            selectedAudioReader() != selectedAudioReader(snapshot)) return
        refreshDownloads()
    }

    suspend fun refreshChild() {
        val snapshot = appState()
        if (snapshot.child != null && catalog != null) {
            // Welcome/PIN and an empty family do not need the complete bilingual library.
            prepareLearningSources()
            if (appState().selectedChildId != snapshot.selectedChildId ||
                appState().securityEpoch != snapshot.securityEpoch ||
                selectedAudioReader() != selectedAudioReader(snapshot)) return
        }
        synchronizeSelectedReader(snapshot)
        if (appState().selectedChildId != snapshot.selectedChildId ||
            appState().securityEpoch != snapshot.securityEpoch ||
            selectedAudioReader() != selectedAudioReader(snapshot)) return
        refreshInlineMeanings()
        val child = snapshot.child
        if (reviewedRequest?.scope?.belongsTo(snapshot, isForeground()) != true) closeReviewedContent()
        if (guided != null && hiddenRecallVisible(snapshot)) closeGuidedAudio()
        if (pendingNotificationPermission?.let { it.childId != child?.id ||
            it.securityEpoch != snapshot.securityEpoch || !isParentAuthorized() || !isForeground() } == true) {
            discardNotificationPermission()
        }
        if (pendingMeaningReview?.let { it.key.childId.toString() != child?.id || it.securityEpoch != snapshot.securityEpoch } == true) {
            closeJourneyMeanings()
        }
        refreshDownloads()
        if (child == null || catalog == null) {
            // Loading a recreated Activity does not revoke a process-live, explicitly started
            // service. Once loading finishes, absent owner/source data is a real revocation.
            stop(preservePassiveListening = snapshot.loading && !snapshot.fatalStorageError)
            companion = null
            clearGuidedAudio()
            mutable.update { it.copy(journeys = JourneysPanelModel(), habits = HabitAnchorsPanelModel(),
                companion = null, meaning = meaningFor(null), selectedJourneyType = null, reviewedLibrary = null) }
            return
        }
        val activePassive = passiveListening.state.value.takeIf { it.childId?.toString() == child.id &&
            it.reader == selectedAudioReader(snapshot) && it.phase in setOf(PassiveListeningPhase.PLAYING, PassiveListeningPhase.PAUSED) }
        if (companionChild != child.id || companion == null && activePassive != null) {
            val active = activePassive
            val saved = active?.let { journeys.companion(child.id) }?.takeIf { saved ->
                saved.session.mode == active?.mode && saved.session.ayahs.all { catalog?.verse(it) != null }
            }
            stop(preservePassiveListening = saved != null)
            companion = saved; selectedMeaning = null; companionChild = child.id
            clearGuidedAudio()
            mutable.update { it.copy(companion = null, selectedJourneyType = null) }
        }
        val quran = checkNotNull(catalog)
        val proposed = proposedAyahs(snapshot, quran)
        val candidates = (proposed + snapshot.progress.map { it.ayah }).toSet()
        // Stored plans are read atomically by JourneyRepository. Content availability must not
        // depend on an older UI proposal, a browser range, or a clock boundary between the calls.
        val content = journeyContent(snapshot)
        val plans = JourneyType.entries.map { type ->
            if (type == JourneyType.EVENING) journeys.previewToday(child.id, type, proposed, content)
            else journeys.today(child.id, type, proposed, content)
        }
        val anchors = journeys.anchors(child.id)
        reminders.reconcileChild(child.id, anchors)
        if (appState().selectedChildId != child.id) return
        val selected = mutable.value.selectedJourneyType?.let { type -> plans.firstOrNull { it.key.type == type } }
        val key = snapshot.session?.takeIf { snapshot.sessionVisible }?.let { AyahKey(it.surah, it.rangeStart) } ?: selectedMeaning
        mutable.update { it.copy(
            reviewedLibrary = reviewedScope(snapshot)?.let { identity ->
                ReviewedLibraryPanelModel(identity, ReviewedContentUse.entries.associateWith { use ->
                    reviewedLibrary?.query(use, identity.ageBand, identity.language)?.size ?: 0
                }, reviewedLibrary?.contentVersion,
                    sourceReadingOnly = reviewedLibrary?.cards?.let { cards ->
                        cards.isNotEmpty() && cards.all { card -> card.sourceReading != null }
                    } == true)
            },
            meaning = meaningFor(key),
            journeys = JourneysPanelModel(plans.map { JourneyChoicePanelModel(it.key.type, it.key.localDate,
                it.completedCount, it.items.size, it.completedAt != null) }, selected?.panel(),
                companionAvailable = candidates.isNotEmpty()),
            habits = HabitAnchorsPanelModel(anchors.map { anchor ->
                val status = reminders.status(child.id, anchor.id.toString())
                HabitAnchorPanelModel(anchor.id.toString(), anchor.type, anchor.journeyType,
                    anchor.labelAr, anchor.labelEn, anchor.enabled,
                    anchor.optionalClockTime?.format(DateTimeFormatter.ofPattern("HH:mm")),
                    status.optedIn, status.notificationsAllowed)
            }, isParentAuthorized(), language = snapshot.displayLanguage,
                reminderNotice = habitReminderNotice.takeIf { habitReminderNoticeChild == child.id },
                permissionPending = pendingNotificationPermission != null),
        ) }
        renderCompanion()
        if (!snapshot.loading && isForeground()) passiveListening.onForeground()
        renderJourneyMeanings()
    }

    private fun proposedAyahs(snapshot: AppState, quran: QuranCatalog): List<AyahKey> {
        val child = snapshot.child ?: return emptyList()
        snapshot.selectedConfiguration?.plan?.let { plan ->
            return plan.proposedNewAyahs(quran, snapshot.progress,
                snapshot.now.atZone(java.time.ZoneId.systemDefault()).toLocalDate(), child.dailyAyahs)
        }
        val learned = snapshot.progress.map { it.ayah }.toSet()
        return quran.verses(snapshot.selectedSurah ?: 114).map { it.key }
            .filterNot { it in learned }.take(child.dailyAyahs)
    }

    private fun DailyJourney.panel() = JourneyPanelModel(key.type, key.localDate, reviewOnly,
        completedAt != null, items.map { item -> JourneyStepPanelModel(item.index, item.kind, item.status,
            item.targetAyahs, item.unavailableReason, currentItem?.index == item.index,
            sourceReading = reviewedLibrary?.cards?.any { card ->
                card.id == item.contentId && card.sourceReading != null
            } == true) })

    override fun reloadMeanings() = mutate {
        closeReviewedContent()
        learningSourcesMutex.withLock { learningSourcesPrepared = false }
        refreshChild()
    }
    override fun showMeaning(key: AyahKey) = mutate {
        if (catalog?.verse(key) == null) return@mutate
        revokePassiveListening()
        selectedMeaning = key; mutable.update { it.copy(meaning = meaningFor(key)) }
    }
    override fun openJourney(type: JourneyType) = mutate {
        revokePassiveListening()
        mutable.update { it.copy(selectedJourneyType = type) }; refreshChild()
    }
    override fun runJourneyStep(type: JourneyType, index: Int) = mutate {
        val snapshot = appState()
        val child = snapshot.child ?: return@mutate
        val proposed = proposedAyahs(snapshot, checkNotNull(catalog))
        val content = journeyContent(snapshot)
        val plan = journeys.today(child.id, type, proposed, content)
        if (!isForeground() || appState().selectedChildId != child.id ||
            appState().securityEpoch != snapshot.securityEpoch) return@mutate
        val key = plan.key
        val item = plan.currentItem?.takeIf { it.index == index } ?: return@mutate
        revokePassiveListening()
        if (item.kind == JourneyStepKind.WHY_CARD || item.kind == JourneyStepKind.CLOSING_CARD) {
            val identity = reviewedScope(snapshot)?.takeIf { it.belongsTo(appState(), isForeground()) } ?: return@mutate
            val use = if (item.kind == JourneyStepKind.WHY_CARD) ReviewedContentUse.WHY else ReviewedContentUse.CLOSING
            val card = reviewedLibrary?.query(use, identity.ageBand, identity.language)
                ?.firstOrNull { it.id == item.contentId } ?: return@mutate
            reviewedJourney = key to index
            reviewedRequest = ReviewedCardPanelModel(UUID.randomUUID().toString(), identity, use,
                listOf(card), journeyActivity = true)
            mutable.update { it.copy(reviewedCard = reviewedRequest) }
            return@mutate
        }
        if (item.kind == JourneyStepKind.LINK || item.kind == JourneyStepKind.CONNECTED_RECITATION) {
            val missing = journeys.missingPassageTargets(key, index)
            if (!isForeground() || appState().selectedChildId != child.id ||
                appState().securityEpoch != snapshot.securityEpoch) return@mutate
            if (missing.isNotEmpty()) startPassage(missing.first())
            else { journeys.completeFromStoredRecall(key, index); refreshChild() }
        } else if (item.kind.requiresVerifiedRecall) {
            val missing = withContext(Dispatchers.IO) { item.targetAyahs.firstOrNull {
                database.journeyDao().latestVerifiedRecall(child.id, it.surah, it.ayah,
                    plan.generatedAt.toEpochMilli(), System.currentTimeMillis()) == null
            } }
            if (!isForeground() || appState().selectedChildId != child.id ||
                appState().securityEpoch != snapshot.securityEpoch) return@mutate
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

    private fun reviewedScope(snapshot: AppState): ReviewedContentScope? = snapshot.child?.let { child ->
        ReviewedContentScope(ChildId.parse(child.id), snapshot.securityEpoch, child.ageBand,
            if (snapshot.displayLanguage == "ar") AppLanguage.ARABIC else AppLanguage.ENGLISH)
    }

    private fun journeyContent(snapshot: AppState): JourneyContentAvailability {
        val identity = reviewedScope(snapshot)
        val date = snapshot.now.atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        fun daily(use: ReviewedContentUse) = identity?.let {
            reviewedLibrary?.daily(date, use, it.ageBand, it.language)?.id
        }
        return JourneyContentAvailability(daily(ReviewedContentUse.WHY), daily(ReviewedContentUse.CLOSING),
            availableMeaningAyahs())
    }

    override fun openReviewedContent(use: ReviewedContentUse, ayah: AyahKey?) = mutate {
        val identity = reviewedScope(appState())?.takeIf { it.belongsTo(appState(), isForeground()) } ?: return@mutate
        if (ayah != null && catalog?.verse(ayah) == null) return@mutate
        val cards = reviewedLibrary?.query(use, identity.ageBand, identity.language)
            ?.filter { ayah == null || ayah in it.ayahReferences }.orEmpty()
        if (cards.isEmpty()) return@mutate
        revokePassiveListening()
        reviewedJourney = null
        val daily = if (ayah == null && cards.all { it.sourceReading != null }) reviewedLibrary?.daily(
            appState().now.atZone(java.time.ZoneId.systemDefault()).toLocalDate(), use,
            identity.ageBand, identity.language)?.id else null
        val position = cards.indexOfFirst { it.id == daily }.coerceAtLeast(0)
        reviewedRequest = ReviewedCardPanelModel(UUID.randomUUID().toString(), identity, use, cards, ayah,
            position = position)
        mutable.update { it.copy(reviewedCard = reviewedRequest) }
    }

    override fun selectReviewedCard(requestId: String, position: Int) = mutate {
        val request = reviewedRequest?.takeIf { it.requestId == requestId && !it.journeyActivity &&
            it.scope.belongsTo(appState(), isForeground()) && position in it.cards.indices } ?: return@mutate
        reviewedRequest = request.copy(requestId = UUID.randomUUID().toString(), position = position)
        mutable.update { it.copy(reviewedCard = reviewedRequest) }
    }

    override fun acknowledgeReviewedCard(requestId: String) = mutate {
        val request = reviewedRequest?.takeIf { it.requestId == requestId &&
            it.scope.belongsTo(appState(), isForeground()) } ?: return@mutate
        val supplied = reviewedLibrary?.query(request.use, request.scope.ageBand, request.scope.language).orEmpty()
        if (request.cards.any { card -> supplied.none { it == card } }) return@mutate
        reviewedJourney?.let { (key, index) ->
            val plan = journeys.get(key) ?: return@mutate
            val item = plan.currentItem?.takeIf { it.index == index } ?: return@mutate
            val use = when (item.kind) {
                JourneyStepKind.WHY_CARD -> ReviewedContentUse.WHY
                JourneyStepKind.CLOSING_CARD -> ReviewedContentUse.CLOSING
                else -> return@mutate
            }
            if (key.childId != request.scope.childId || use != request.use ||
                request.cards.singleOrNull()?.id != item.contentId) return@mutate
            journeys.completeReviewedCard(key, index, checkNotNull(item.contentId), item.kind) {
                check(reviewedRequest == request && request.scope.belongsTo(appState(), isForeground()))
            }
        }
        closeReviewedContent()
        refreshChild()
    }

    override fun closeReviewedContent() {
        reviewedRequest = null; reviewedJourney = null
        mutable.update { it.copy(reviewedCard = null) }
    }

    override fun saveHabit(type: HabitAnchorType, journeyType: JourneyType, labelAr: String, labelEn: String,
        clockTime: String) = mutate {
        val snapshot = appState(); val child = snapshot.child ?: return@mutate
        val guard = reminderParentGuard(child.id, snapshot.securityEpoch); guard()
        val time = try { HabitReminderSchedule.parseOptionalClock(clockTime) }
            catch (_: RuntimeException) { habitNotice(HabitReminderNotice.INVALID_CLOCK); return@mutate }
        val fallback = type.name.lowercase().replace('_', ' ')
        val anchor = HabitAnchor(UUID.randomUUID(), ChildId.parse(child.id), type,
            labelAr.ifBlank { fallback }, labelEn.ifBlank { fallback }, time, journeyType = journeyType)
        habitNotice(null); guard(); journeys.saveAnchor(child.id, anchor); guard(); refreshChild()
    }
    override fun setHabitEnabled(id: String, enabled: Boolean) = mutate {
        val snapshot = appState(); val child = snapshot.child ?: return@mutate
        val guard = reminderParentGuard(child.id, snapshot.securityEpoch); guard()
        val anchor = journeys.anchors(child.id).firstOrNull { it.id.toString() == id } ?: return@mutate
        habitNotice(null); guard(); journeys.saveAnchor(child.id, anchor.copy(enabled = enabled))
        if (!enabled) reminders.disable(child.id, id)
        guard(); refreshChild()
    }
    override fun deleteHabit(id: String) = mutate {
        val snapshot = appState(); val child = snapshot.child ?: return@mutate
        val guard = reminderParentGuard(child.id, snapshot.securityEpoch); guard()
        journeys.deleteAnchor(child.id, UUID.fromString(id))
        reminders.disable(child.id, id)
        habitNotice(null); guard(); refreshChild()
    }

    override fun setHabitClock(id: String, clockTime: String) = mutate {
        val snapshot = appState(); val child = snapshot.child ?: return@mutate
        val guard = reminderParentGuard(child.id, snapshot.securityEpoch); guard()
        val time = try { HabitReminderSchedule.parseOptionalClock(clockTime) }
            catch (_: RuntimeException) { habitNotice(HabitReminderNotice.INVALID_CLOCK); return@mutate }
        val anchor = journeys.anchors(child.id).firstOrNull { it.id.toString() == id } ?: return@mutate
        guard(); journeys.saveAnchor(child.id, anchor.copy(optionalClockTime = time))
        if (time == null) reminders.disable(child.id, id)
        habitNotice(null); guard(); refreshChild()
    }

    override fun setHabitReminderEnabled(id: String, enabled: Boolean) = mutate {
        val snapshot = appState(); val child = snapshot.child ?: return@mutate
        val guard = reminderParentGuard(child.id, snapshot.securityEpoch); guard()
        if (pendingNotificationPermission != null) return@mutate
        val anchor = journeys.anchors(child.id).firstOrNull { it.id.toString() == id } ?: return@mutate
        guard()
        if (!enabled) {
            reminders.disable(child.id, id); guard(); habitNotice(HabitReminderNotice.DISABLED)
        } else enableHabitReminder(anchor, guard, snapshot.securityEpoch)
        refreshChild()
    }

    private suspend fun enableHabitReminder(anchor: HabitAnchor, guard: () -> Unit, securityEpoch: Int,
        mayRequestPermission: Boolean = true) {
        guard()
        when (reminders.enable(anchor, guard)) {
            HabitReminderEnableResult.ENABLED -> { guard(); habitNotice(HabitReminderNotice.ENABLED) }
            HabitReminderEnableResult.PERMISSION_REQUIRED -> {
                guard()
                if (!reminders.runtimePermissionRequired()) {
                    habitNotice(HabitReminderNotice.SYSTEM_SETTINGS_REQUIRED)
                    return
                }
                habitNotice(HabitReminderNotice.PERMISSION_REQUIRED)
                if (!mayRequestPermission) return
                val request = HabitReminderPermissionRequest(UUID.randomUUID().toString(),
                    anchor.childId.toString(), anchor.id.toString(), securityEpoch)
                pendingNotificationPermission = request; notificationPermissionClaimed = false
                mutable.update { it.copy(notificationPermissionRequest = request,
                    habits = it.habits.copy(permissionPending = true)) }
            }
            HabitReminderEnableResult.CLOCK_REQUIRED -> habitNotice(HabitReminderNotice.CLOCK_REQUIRED)
            else -> habitNotice(HabitReminderNotice.UNAVAILABLE)
        }
    }

    private suspend fun reminderParentGuard(childId: String, securityEpoch: Int): () -> Unit {
        val job = checkNotNull(currentCoroutineContext()[Job])
        return {
            if (!job.isActive || !isForeground() || !isParentAuthorized() ||
                appState().selectedChildId != childId || appState().securityEpoch != securityEpoch ||
                operationEpoch != securityEpoch) throw HabitReminderAuthorizationException()
        }
    }

    /** MainActivity claims an explicit request once, immediately before launching Android's prompt. */
    fun claimNotificationPermissionRequest(id: String): Boolean {
        val request = pendingNotificationPermission?.takeIf { it.id == id && !notificationPermissionClaimed }
            ?: return false
        if (!notificationRequestAuthorized(request)) {
            discardNotificationPermission(); habitNotice(HabitReminderNotice.AUTHORIZATION_REQUIRED)
            return false
        }
        notificationPermissionClaimed = true
        mutable.update { it.copy(notificationPermissionRequest = null) }
        return true
    }

    /** Android permission grants are not parent grants. An expired request cannot enable anything. */
    fun onNotificationPermissionResult(id: String, granted: Boolean) {
        val request = pendingNotificationPermission?.takeIf { it.id == id && notificationPermissionClaimed }
            ?: return
        discardNotificationPermission()
        if (!notificationRequestAuthorized(request)) {
            habitNotice(HabitReminderNotice.AUTHORIZATION_REQUIRED)
            return
        }
        if (!granted) { habitNotice(HabitReminderNotice.PERMISSION_REQUIRED); return }
        mutate {
            val guard = reminderParentGuard(request.childId, request.securityEpoch); guard()
            val anchor = journeys.anchors(request.childId).firstOrNull { it.id.toString() == request.anchorId }
                ?: return@mutate
            guard(); enableHabitReminder(anchor, guard, request.securityEpoch, mayRequestPermission = false); refreshChild()
        }
    }

    private fun notificationRequestAuthorized(request: HabitReminderPermissionRequest) =
        isForeground() && isParentAuthorized() && appState().selectedChildId == request.childId &&
            appState().securityEpoch == request.securityEpoch

    private fun discardNotificationPermission() {
        pendingNotificationPermission = null; notificationPermissionClaimed = false
        mutable.update { it.copy(notificationPermissionRequest = null,
            habits = it.habits.copy(permissionPending = false)) }
    }

    private fun habitNotice(notice: HabitReminderNotice?) {
        habitReminderNotice = notice; habitReminderNoticeChild = appState().selectedChildId
        mutable.update { it.copy(habits = it.habits.copy(reminderNotice = notice)) }
    }

    suspend fun refreshReminderSchedules() { reminders.refreshSchedules(); refreshChild() }
    suspend fun cancelChildReminders(childId: String) { reminders.disableChild(childId) }

    override fun openCompanion(mode: CompanionMode) = mutate {
        closeGuidedAudio()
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
        clearGuidedAudio()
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
    fun hasSelectedReader(): Boolean {
        val current = appState()
        val reader = selectedAudioReader(current)
        val child = current.child ?: return false
        return readerPreparation.matches(ChildId.parse(child.id),
            current.selectedConfiguration?.let { it.audioReaderSelection?.reader ?: AudioReader.DEFAULT }) &&
            audioCatalog?.reader == reader && audio.state.value.reader == reader &&
            audio.state.value.availability == AudioAvailability.AVAILABLE
    }

    private fun mayPlay() = hasSelectedReader() && isForeground() && appState().selectedChildId == companionChild &&
        !appState().parentOpen && appState().gateAction == null && appState().passageRecall == null &&
        appState().practice == null && !appState().sessionVisible && !appState().settingsOpen &&
        mutable.value.companion != null
    override fun playCompanion() {
        val current = companion ?: return
        if (mayPlay()) { revokePassiveListening(); playbackEpoch++; continuePlayback = true; audio.play(current.currentAyah)
            companionRequestId = audio.state.value.requestId }
    }
    override fun pauseCompanion() { playbackEpoch++; continuePlayback = false; companionRequestId = null
        audio.pause(); renderCompanion() }
    override fun closeCompanion() { stop(); companion = null; listeningJourney = null; mutable.update { it.copy(companion = null) } }
    fun stop(preservePassiveListening: Boolean = false) {
        if (!preservePassiveListening) revokePassiveListening()
        closeReviewedContent()
        discardNotificationPermission()
        guidedOpeningId++
        playbackEpoch++; continuePlayback = false; companionRequestId = null
        guidedIntervalJob?.cancel(); guidedIntervalJob = null; guidedRequestId = null; guidedWasPlaying = false
        guided = guided?.let(GuidedRepetition::pause)
        audio.stop(); renderGuidedAudio()
    }

    private fun passiveEligibility(): PassiveListeningEligibility {
        val current = appState()
        return PassiveListeningAccess.eligibility(current, isForeground(), companion != null, guided != null)
    }

    fun passiveListeningPlan(timerMinutes: Int): PassiveListeningPlan? {
        val current = companion ?: return null
        if (timerMinutes !in 1..60 || current.session.childId.toString() != companionChild) return null
        return PassiveListeningPlan(current, timerMinutes, selectedAudioReader()).takeIf { passiveEligibility().mayStart(it) }
    }

    private fun passiveScopeMatches(childId: String, epoch: Int): Boolean = PassiveListeningAccess.mayUseControls(
        appState(), isForeground(), companionChild, companion != null, guided != null, childId, epoch)

    override fun startPassiveListening(childId: String, securityEpoch: Int, timerMinutes: Int) {
        if (!passiveScopeMatches(childId, securityEpoch)) return
        val plan = passiveListeningPlan(timerMinutes) ?: return
        stop(preservePassiveListening = true)
        listeningJourney = null
        passivePanelChild = childId
        passiveListening.start(plan)
        renderCompanion()
    }

    override fun pausePassiveListening(childId: String, securityEpoch: Int) {
        if (passiveScopeMatches(childId, securityEpoch)) passiveListening.pause()
    }

    override fun resumePassiveListening(childId: String, securityEpoch: Int) {
        if (passiveScopeMatches(childId, securityEpoch)) passiveListening.resume()
    }

    override fun stopPassiveListening(childId: String, securityEpoch: Int) {
        if (passiveScopeMatches(childId, securityEpoch)) { revokePassiveListening(); renderCompanion() }
    }

    fun revokePassiveListening() {
        passiveListening.stop()
        passivePanelChild = null
    }

    fun onAudioBackground() { passiveListening.onBackground(); stop(preservePassiveListening = true) }
    fun onAudioForeground() {
        if (!appState().loading) passiveListening.onForeground()
        renderCompanion()
    }
    fun detachPassiveListening() { passiveListening.detach() }
    private fun renderCompanion() {
        val current = companion ?: return
        if (appState().selectedChildId != companionChild) return
        val playback = audio.state.value
        val passive = passiveListening.state.value.takeIf {
            it.childId?.toString() == companionChild || it.childId == null && passivePanelChild == companionChild
        }
        mutable.update { it.copy(companion = CompanionPanelModel(current.session.mode, current.session.ayahs,
            current.currentAyahIndex, catalog?.verse(current.currentAyah)?.arabic,
            playback.availability == AudioAvailability.AVAILABLE,
            playback.key == current.currentAyah && playback.phase == AudioPlaybackPhase.PLAYING,
            playback.phase == AudioPlaybackPhase.BUFFERING, current.session.repeatCount,
            audioError = playback.error != null, childId = companionChild, securityEpoch = appState().securityEpoch,
            passiveListening = passive)) }
    }

    override fun openGuidedAudio(key: AyahKey) {
        val requestedOpeningId = ++guidedOpeningId
        mutate {
            if (requestedOpeningId != guidedOpeningId) return@mutate
            val current = appState()
            val child = current.child ?: return@mutate
            if (!mayOpenGuidedAudio(current) || catalog?.verse(key) == null) return@mutate
            stop()
            val openingId = guidedOpeningId
            val ownerEpoch = playbackEpoch
            val stoppedRequestId = audio.state.value.requestId
            val defaults = guidedPreferences.read()
            // A delayed preferences read may never reopen a screen after navigation/background/play.
            val latest = appState()
            if (guidedOpeningId != openingId || playbackEpoch != ownerEpoch ||
                audio.state.value.requestId != stoppedRequestId || !isForeground() ||
                latest.selectedChildId != child.id || latest.securityEpoch != current.securityEpoch ||
                !mayOpenGuidedAudio(latest)) return@mutate
            companion = null; listeningJourney = null
            mutable.update { it.copy(companion = null) }
            guidedChild = child.id; guidedSecurityEpoch = current.securityEpoch
            guided = GuidedPlaybackState(defaults.forAyah(key))
            renderGuidedAudio()
        }
    }

    private fun mayOpenGuidedAudio(current: AppState): Boolean = isForeground() &&
        !current.loading && !current.busy && !current.fatalStorageError && !current.sourceUnavailable &&
        !current.parentOpen && !current.settingsOpen && current.gateAction == null && !hiddenRecallVisible(current)

    private fun hiddenRecallVisible(current: AppState): Boolean = current.passageRecall != null ||
        current.sessionVisible && current.session?.step in setOf(
            com.qurangarden.core.learning.QgmmStep.RECALL.name,
            com.qurangarden.core.learning.QgmmStep.CONNECT.name,
            com.qurangarden.core.learning.QgmmStep.VERIFY.name,
            com.qurangarden.core.learning.QgmmStep.COMPLETE.name,
        )

    override fun configureGuidedAudio(startAyah: Int, endAyah: Int, mode: RepetitionMode,
        repeatCount: Int, pauseMillis: Long, playbackRate: Float) {
        val expectedSettings = guided?.settings ?: return
        mutate {
            val current = guided ?: return@mutate
            if (current.settings !== expectedSettings || !mayUseGuidedAudio()) return@mutate
            val surah = current.currentAyah.surah
            val count = catalog?.surah(surah)?.ayahCount ?: return@mutate
            if (startAyah !in 1..count || endAyah !in startAyah..count) return@mutate
            val settings = RepetitionSettings((startAyah..endAyah).map { AyahKey(surah, it) },
                mode, repeatCount, pauseMillis, playbackRate)
            if (settings.targets.any { catalog?.verse(it) == null }) return@mutate
            stop(); guided = GuidedPlaybackState(settings); guidedSecurityEpoch = appState().securityEpoch
            renderGuidedAudio()
            // Only convenience defaults persist. Saving cannot restore playback, a passage or progress.
            guidedPreferences.save(GuidedAudioDefaults.from(settings))
        }
    }

    private fun mayUseGuidedAudio(): Boolean {
        val current = appState()
        return current.selectedChildId == guidedChild && guided != null && mayOpenGuidedAudio(current)
    }

    private fun mayContinueGuidedAudio(epoch: Long): Boolean = epoch == playbackEpoch &&
        guidedSecurityEpoch == appState().securityEpoch && mayUseGuidedAudio() && hasSelectedReader()

    override fun playGuidedAudio() {
        val current = guided ?: return
        if (!mayUseGuidedAudio() || !hasSelectedReader()) return
        playbackEpoch++; continuePlayback = false; guidedIntervalJob?.cancel(); guidedRequestId = null
        guidedSecurityEpoch = appState().securityEpoch
        guided = GuidedRepetition.play(current); renderGuidedAudio(); dispatchGuidedPhase(playbackEpoch)
    }

    override fun pauseGuidedAudio() {
        val current = guided ?: return
        playbackEpoch++; guidedIntervalJob?.cancel(); guidedIntervalJob = null; guidedRequestId = null
        guided = GuidedRepetition.pause(current); guidedWasPlaying = false
        audio.pause(); renderGuidedAudio()
    }

    override fun continueGuidedChild() {
        val current = guided ?: return
        if (!mayContinueGuidedAudio(playbackEpoch) || current.phase != GuidedPlaybackPhase.WAITING_FOR_CHILD) return
        guided = GuidedRepetition.childContinued(current); renderGuidedAudio(); dispatchGuidedPhase(playbackEpoch)
    }

    override fun replayGuidedChild() {
        val current = guided ?: return
        if (!mayContinueGuidedAudio(playbackEpoch) || current.phase != GuidedPlaybackPhase.WAITING_FOR_CHILD) return
        guided = GuidedRepetition.replayForChild(current); renderGuidedAudio(); dispatchGuidedPhase(playbackEpoch)
    }

    override fun selectGuidedAyah(index: Int) {
        val current = guided ?: return
        if (!mayUseGuidedAudio() || index !in current.settings.targets.indices) return
        stop(); guided = GuidedRepetition.selectAyah(current, index); renderGuidedAudio()
    }

    override fun closeGuidedAudio() {
        if (guided != null) stop()
        else guidedOpeningId++
        clearGuidedAudio()
    }

    private fun clearGuidedAudio() {
        guidedOpeningId++
        guidedIntervalJob?.cancel(); guidedIntervalJob = null; guidedRequestId = null
        guided = null; guidedChild = null; guidedWasPlaying = false
        mutable.update { it.copy(guidedAudio = null) }
    }

    private fun dispatchGuidedPhase(epoch: Long) {
        if (!mayContinueGuidedAudio(epoch)) return
        val current = guided ?: return
        when (current.phase) {
            GuidedPlaybackPhase.PLAYING -> {
                guidedWasPlaying = false
                audio.play(current.currentAyah, current.settings.playbackRate)
                guidedRequestId = audio.state.value.requestId
                if (audio.state.value.phase == AudioPlaybackPhase.ERROR) {
                    guidedRequestId = null; guided = GuidedRepetition.fail(current)
                }
                renderGuidedAudio()
            }
            GuidedPlaybackPhase.INTERVAL -> {
                guidedIntervalJob?.cancel()
                guidedIntervalJob = scope.launch {
                    delay(current.settings.pauseMillis)
                    if (!mayContinueGuidedAudio(epoch) || guided != current) return@launch
                    guided = GuidedRepetition.intervalElapsed(current)
                    renderGuidedAudio(); dispatchGuidedPhase(epoch)
                }
            }
            else -> Unit
        }
    }

    private fun consumeGuidedPlayback(playback: AyahAudioState) {
        val current = guided ?: return
        if (!mayContinueGuidedAudio(playbackEpoch) || guidedRequestId != playback.requestId ||
            current.currentAyah != playback.key || current.phase != GuidedPlaybackPhase.PLAYING) return
        when (playback.phase) {
            AudioPlaybackPhase.PLAYING -> guidedWasPlaying = true
            AudioPlaybackPhase.ENDED -> {
                guidedRequestId = null
                guided = GuidedRepetition.audioEnded(current, current.currentAyah)
                renderGuidedAudio(); dispatchGuidedPhase(playbackEpoch)
            }
            AudioPlaybackPhase.PAUSED -> if (guidedWasPlaying) pauseGuidedAudio()
            AudioPlaybackPhase.ERROR -> {
                guidedRequestId = null; guided = GuidedRepetition.fail(current); renderGuidedAudio()
            }
            else -> Unit
        }
        renderGuidedAudio()
    }

    private fun renderGuidedAudio() {
        val current = guided ?: return
        val owner = appState()
        if (owner.selectedChildId != guidedChild) return
        if (hiddenRecallVisible(owner) || owner.settingsOpen) {
            mutable.update { it.copy(guidedAudio = null) }; return
        }
        val playback = audio.state.value
        mutable.update { it.copy(guidedAudio = GuidedAudioPanelModel(current,
            catalog?.surah(current.currentAyah.surah)?.ayahCount ?: 0,
            catalog?.verse(current.currentAyah)?.arabic,
            playback.availability == AudioAvailability.AVAILABLE,
            playback.reciterName,
            buffering = current.phase == GuidedPlaybackPhase.PLAYING && playback.phase == AudioPlaybackPhase.BUFFERING,
            downloaded = playback.key == current.currentAyah && playback.playbackSource == AudioPlaybackSource.DOWNLOADED,
            audioError = current.phase == GuidedPlaybackPhase.ERROR,
            ageBand = owner.child?.ageBand,
            childId = guidedChild, securityEpoch = guidedSecurityEpoch,
        )) }
    }

    private fun refreshDownloads() {
        val current = appState(); val source = audioCatalog
        val chapterEstimates = catalog?.surahs?.mapNotNull { surah -> source?.chapter(surah.number)?.let {
            surah.number to AudioDownloadRules.estimateBytes(it.lastCanonicalEndMs)
        } }?.toMap().orEmpty()
        val packs = catalog?.let { AudioPackPlanning.availablePacks(it, sourceSections, chapterEstimates) }.orEmpty()
        mutable.update { it.copy(downloads = AudioDownloadsPanelModel(
            choices = catalog?.surahs?.mapNotNull { surah -> source?.chapter(surah.number)?.let { chapter ->
                AudioSurahPanelModel(surah.number, if (current.displayLanguage == "ar") surah.nameAr else surah.nameEn,
                    com.qurangarden.core.downloads.AudioDownloadRules.estimateBytes(chapter.lastCanonicalEndMs))
            } } ?: emptyList(),
            downloads = downloads.state.value.map { row ->
                val approvedReader = AudioReader.fromReadId(row.readId)?.takeIf { it.reciterId == row.reciterId }
                AudioDownloadItemPanelModel(row.id, row.surah,
                    catalog?.surah(row.surah)?.let { if (current.displayLanguage == "ar") it.nameAr else it.nameEn }
                        ?: row.surah.toString(), row.status, row.downloadedBytes,
                    row.totalBytes, row.wifiOnly, row.error, approvedReader,
                    approvedReader?.let { readerSources[it]?.reciterName },
                    AudioDownloadRules.estimateBytes(row.lastCanonicalEndMs))
            },
            reciterName = source?.reciterName, sourceAvailable = source != null,
            parentAuthorized = isParentAuthorized(), busy = current.busy,
            packs = packs,
            requestError = downloadActionError,
            reader = selectedAudioReader(current),
            consentScope = current.child?.let { child -> source?.takeIf { it.reader == selectedAudioReader(current) }?.let {
                AudioDownloadConsentScope(ChildId.parse(child.id), current.securityEpoch, it.reader, it.sourceIdentity)
            } },
        )) }
    }
    override fun requestParentAccess() = onParentAccessRequested()
    override fun requestDownload(surah: Int, wifiOnly: Boolean) {
        mutable.value.downloads.consentScope?.let { requestScopedDownload(it, surah, wifiOnly) }
    }
    override fun requestDownloadPack(surahs: Set<Int>, wifiOnly: Boolean) {
        mutable.value.downloads.consentScope?.let { requestScopedDownloadPack(it, surahs, wifiOnly) }
    }
    override fun requestScopedDownload(scope: AudioDownloadConsentScope, surah: Int, wifiOnly: Boolean) =
        mutateDownload(scope) { downloads.request(setOf(surah), wifiOnly, reader = scope.reader) }
    override fun requestScopedDownloadPack(scope: AudioDownloadConsentScope, surahs: Set<Int>, wifiOnly: Boolean) {
        val requested = surahs.toSet()
        mutateDownload(scope) {
            require(mutable.value.downloads.packs.any { it.surahs.toSet() == requested }) {
                "The selected recording pack must still be available from checked sources."
            }
            downloads.request(requested, wifiOnly, reader = scope.reader)
        }
    }
    override fun pauseDownload(id: String) = mutateDownload { downloads.pause(id) }
    override fun resumeDownload(id: String) = mutateDownload { downloads.resume(id) }
    override fun retryDownload(id: String) = mutateDownload { downloads.retry(id) }
    override fun deleteDownload(id: String) = mutateDownload { downloads.delete(id) }
    override fun setWifiOnly(id: String, wifiOnly: Boolean) = mutateDownload { downloads.setWifiOnly(id, wifiOnly) }

    private fun mutateDownload(consentScope: AudioDownloadConsentScope? = null, block: suspend () -> Unit) = mutate {
        if (consentScope != null && !consentScope.mayCommit(appState(), isForeground(), audioCatalog?.sourceIdentity)) {
            downloadActionError = AudioDownloadError.APPROVAL_REQUIRED
            return@mutate
        }
        downloadActionError = null
        operationDownloadScope = consentScope
        try { block() } finally { operationDownloadScope = null }
    }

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
                catch (_: HabitReminderAuthorizationException) {
                    discardNotificationPermission(); habitNotice(HabitReminderNotice.AUTHORIZATION_REQUIRED)
                }
                catch (failure: AudioDownloadException) { downloadActionError = failure.reason }
                catch (_: Exception) { onError() }
                finally { operationEpoch = null; refreshDownloads() }
            }
        }
    }
}

package com.qurangarden.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.qurangarden.app.data.AppDatabase
import com.qurangarden.app.feature.AppPreferences
import com.qurangarden.app.feature.AppState
import com.qurangarden.app.feature.AppViewModel
import com.qurangarden.app.feature.ChildTab
import com.qurangarden.app.feature.GateAction
import com.qurangarden.app.feature.FirstRunStep
import com.qurangarden.app.quran.AudioAvailability
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.content.ReviewedContentUse
import com.qurangarden.core.journey.JourneyItemStatus
import com.qurangarden.core.journey.JourneyStepKind
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.learning.QgmmStep
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.settings.InlineMeaningPreferences
import com.qurangarden.core.settings.ReadingPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore
import java.util.Locale

/** Device integration; destructive fixture setup requires an explicit disposable-installation opt-in. */
@RunWith(AndroidJUnit4::class)
class FunctionalFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var context: Context
    private lateinit var model: AppViewModel

    @Before
    fun prepareFreshDebugInstallation() {
        assumeTrue("Use a disposable debug installation and explicitly opt into resetting this fixture.",
            InstrumentationRegistry.getArguments().getString("qgAllowDestructiveFixture") == "true")
        context = instrumentation.targetContext.applicationContext
        check(context.packageName.endsWith(".debug")) { "This test requires an isolated debug installation." }
        context.deleteDatabase("quran-garden.db")
        assertTrue(context.getSharedPreferences("parent-vault", Context.MODE_PRIVATE).edit().clear().commit())
        // DataStore is process-wide across instrumented cases; update its owner instead of
        // deleting an active backing file and leaving the next case with cached preferences.
        runBlocking {
            AppPreferences(context).apply {
                setLanguage("ar")
                selectChild(null)
                setReadingPreferences(ReadingPreferences())
                setInlineMeaningPreferences(InlineMeaningPreferences())
            }
        }
        KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            if (containsAlias("quran-garden-parent-vault-v1")) deleteEntry("quran-garden-parent-vault-v1")
        }
    }

    @Test
    fun annualReadingsRespectJourneyCreditAndRevokeStaleChildAndBackgroundRequests() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { model = ViewModelProvider(it)[AppViewModel::class.java] }
            awaitState("annual fixture initial load") { !it.loading && !it.busy }
            act { model.advanceFirstRun() }
            awaitState("annual fixture parent introduction") { it.firstRunStep == FirstRunStep.PARENT_INTRO }
            act { model.advanceFirstRun() }
            awaitState("annual fixture PIN setup") { it.firstRunStep == FirstRunStep.PIN }
            act { model.setupPin(PIN, PIN) }
            awaitState("annual fixture parent grant") { it.pinReady && it.parentOpen && !it.busy }
            act { model.addChild("Device annual seed A", AgeBand.AGES_7_TO_9) }
            val ready = awaitState("annual source library ready") {
                it.profiles.size == 1 && it.content.reviewedLibrary?.availableCounts?.get(ReviewedContentUse.WHY) == 365 &&
                    !it.parentOpen && !it.busy
            }
            val first = checkNotNull(ready.child)
            val library = checkNotNull(ready.content.reviewedLibrary)
            assertTrue(library.sourceReadingOnly)
            assertEquals(365, library.availableCounts[ReviewedContentUse.CLOSING])
            assertTrue(ReviewedContentUse.entries.filterNot { it in setOf(ReviewedContentUse.WHY,
                ReviewedContentUse.CLOSING) }.all { library.availableCounts[it] == 0 })

            clickGardenText(R.string.annual_source_use_daily)
            val browsing = checkNotNull(awaitState("annual Arabic card dialog") {
                it.content.reviewedCard?.use == ReviewedContentUse.WHY && !it.busy
            }.content.reviewedCard)
            assertFalse(browsing.journeyActivity)
            assertEquals(365, browsing.cards.size)
            val daily = browsing.cards[browsing.position]
            assertEquals(checkNotNull(ready.catalog).verse(daily.ayahReferences.single())!!.arabic,
                daily.originalArabic)
            assertNotNull(daily.sourceReading)
            compose.onNodeWithText(daily.originalArabic).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(checkNotNull(daily.sourceReading).arabicMeaning)
                .performScrollTo().assertIsDisplayed()
            captureScreenshot("functional-annual-reading-ar.png",
                localizedString("ar", R.string.annual_source_guidance))

            val next = if (browsing.position < browsing.cards.lastIndex) browsing.position + 1 else browsing.position - 1
            compose.onNodeWithText(localizedString("ar", if (next > browsing.position)
                R.string.x_companion_next else R.string.x_companion_previous)).performScrollTo().performClick()
            val changed = checkNotNull(awaitState("annual source navigation") {
                it.content.reviewedCard?.position == next && !it.busy
            }.content.reviewedCard)
            assertNotEquals(browsing.requestId, changed.requestId)
            act { model.acknowledgeReviewedCard(browsing.requestId) }
            assertEquals(changed.requestId, model.state.value.content.reviewedCard?.requestId)
            compose.onNodeWithText(localizedString("ar", R.string.f_cancel)).performClick()
            awaitState("annual browser dismissed") { it.content.reviewedCard == null && !it.busy }

            clickGardenText(R.string.x_journey_morning)
            val morning = checkNotNull(awaitState("annual morning activity ready") {
                it.content.journeys.selected?.type == JourneyType.MORNING && !it.busy
            }.content.journeys.selected)
            assertEquals(JourneyStepKind.WHY_CARD, morning.steps.single { it.canOpen }.kind)
            assertTrue(morning.steps.single { it.canOpen }.sourceReading)
            compose.onNodeWithText(localizedString("ar", R.string.x_journey_open_step))
                .performScrollTo().performClick()
            val morningCard = checkNotNull(awaitState("annual morning card opened") {
                it.content.reviewedCard?.journeyActivity == true && !it.busy
            }.content.reviewedCard)
            assertEquals(daily.id, morningCard.cards.single().id)
            compose.onNodeWithText(localizedString("ar", R.string.reviewed_card_read)).performClick()
            awaitState("annual morning activity acknowledged") {
                it.content.reviewedCard == null && !it.busy && it.content.journeys.selected?.steps
                    ?.single { step -> step.kind == JourneyStepKind.WHY_CARD }?.status == JourneyItemStatus.COMPLETED
            }
            assertReadingCreatedNoLearningCredit(first.id)

            clickGardenText(R.string.annual_source_use_closing)
            val parentRevoked = checkNotNull(awaitState("annual card before parent gate") {
                it.content.reviewedCard?.use == ReviewedContentUse.CLOSING && !it.busy
            }.content.reviewedCard)
            act { model.openParent() }
            awaitState("parent gate revokes annual card") {
                it.gateAction == GateAction.OPEN_PARENT && it.content.reviewedCard == null && !it.busy
            }
            act { model.acknowledgeReviewedCard(parentRevoked.requestId) }
            assertNull(model.state.value.content.reviewedCard)
            act { model.confirmPin(PIN) }
            awaitState("annual fixture fresh parent grant") { it.parentOpen && !it.busy }
            act { model.addChild("Device annual seed B", AgeBand.AGES_4_TO_6) }
            val second = checkNotNull(awaitState("second annual child source scope") {
                it.profiles.size == 2 && it.child?.id != first.id &&
                    it.content.reviewedLibrary?.scope?.childId?.toString() == it.selectedChildId && !it.busy
            }.child)
            clickGardenText(R.string.x_journey_morning)
            val secondMorning = checkNotNull(awaitState("second annual morning ready") {
                it.content.journeys.selected?.type == JourneyType.MORNING && !it.busy
            }.content.journeys.selected)
            val secondOpening = secondMorning.steps.single { it.kind == JourneyStepKind.WHY_CARD }
            act { model.runJourneyStep(JourneyType.MORNING, secondOpening.index) }
            val childRevoked = checkNotNull(awaitState("second annual journey card") {
                it.content.reviewedCard?.scope?.childId?.toString() == second.id && !it.busy
            }.content.reviewedCard)
            act { model.selectChild(first.id) }
            awaitState("annual card revoked on child switch") {
                it.selectedChildId == first.id && it.content.reviewedCard == null &&
                    it.content.reviewedLibrary?.scope?.childId?.toString() == first.id && !it.busy
            }
            act { model.acknowledgeReviewedCard(childRevoked.requestId) }
            assertStoredJourneyStep(second.id, secondMorning.date.toString(), JourneyType.MORNING,
                JourneyStepKind.WHY_CARD, JourneyItemStatus.PENDING)
            assertReadingCreatedNoLearningCredit(second.id)

            clickGardenText(R.string.x_journey_evening)
            val evening = checkNotNull(awaitState("targetless annual closing ready") {
                it.content.journeys.selected?.type == JourneyType.EVENING && !it.busy
            }.content.journeys.selected)
            val closing = evening.steps.single { it.canOpen }
            assertEquals(JourneyStepKind.CLOSING_CARD, closing.kind)
            act { model.runJourneyStep(JourneyType.EVENING, closing.index) }
            val backgroundRevoked = checkNotNull(awaitState("annual closing card before background") {
                it.content.reviewedCard?.journeyActivity == true && !it.busy
            }.content.reviewedCard)
            scenario.moveToState(Lifecycle.State.CREATED)
            assertNull(model.state.value.content.reviewedCard)
            assertFalse(model.state.value.parentOpen)
            scenario.moveToState(Lifecycle.State.RESUMED)
            awaitState("annual foreground scope restored") { !it.loading && !it.busy }
            act { model.acknowledgeReviewedCard(backgroundRevoked.requestId) }
            assertStoredJourneyStep(first.id, evening.date.toString(), JourneyType.EVENING,
                JourneyStepKind.CLOSING_CARD, JourneyItemStatus.PENDING)
            act { model.runJourneyStep(JourneyType.EVENING, closing.index) }
            awaitState("fresh annual closing dialog") {
                it.content.reviewedCard?.journeyActivity == true && !it.busy
            }
            compose.onNodeWithText(localizedString("ar", R.string.reviewed_card_read)).performClick()
            awaitState("annual closing completed") {
                it.content.reviewedCard == null && !it.busy && it.content.journeys.choices
                    .any { choice -> choice.type == JourneyType.EVENING && choice.complete }
            }
            scenario.recreate()
            scenario.onActivity { model = ViewModelProvider(it)[AppViewModel::class.java] }
            awaitState("annual acknowledgment survives recreation") {
                !it.loading && !it.busy && it.content.journeys.choices
                    .any { choice -> choice.type == JourneyType.EVENING && choice.complete }
            }
            assertStoredJourneyStep(first.id, evening.date.toString(), JourneyType.EVENING,
                JourneyStepKind.CLOSING_CARD, JourneyItemStatus.COMPLETED)
            assertReadingCreatedNoLearningCredit(first.id)

            act { model.setLanguage("en") }
            awaitState("annual English source scope") {
                it.displayLanguage == "en" && it.content.reviewedLibrary?.scope?.language?.languageTag == "en" && !it.busy
            }
            clickGardenText(R.string.annual_source_use_daily, "en")
            val english = checkNotNull(awaitState("annual English card opened") {
                it.content.reviewedCard?.scope?.language?.languageTag == "en" && !it.busy
            }.content.reviewedCard)
            val originalEnglish = checkNotNull(english.cards[english.position].sourceReading).englishMeaning
            compose.onNodeWithText(originalEnglish).performScrollTo().assertIsDisplayed()
            captureScreenshot("functional-annual-reading-en.png",
                localizedString("en", R.string.annual_source_guidance))
        }
    }

    private fun clickGardenText(resource: Int, language: String = "ar") {
        val label = localizedString(language, resource)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performClick()
    }

    private fun assertStoredJourneyStep(childId: String, date: String, type: JourneyType,
        kind: JourneyStepKind, status: JourneyItemStatus) {
        val stored = AppDatabase.create(context)
        try { assertEquals(status.name, stored.journeyDao().listItems(childId, date, type.name)
            .single { it.kind == kind.name }.status) }
        finally { stored.close() }
    }

    private fun assertReadingCreatedNoLearningCredit(childId: String) {
        val stored = AppDatabase.create(context)
        try {
            assertEquals(0, stored.dao().countAttempts(childId))
            assertTrue(stored.dao().listProgress(childId).isEmpty())
            assertTrue(stored.passageRecallDao().list(childId).isEmpty())
            assertTrue(stored.parentRewardDao().grants(childId).isEmpty())
        } finally { stored.close() }
    }

    @Test
    fun realSourcesVerifiedRecallAndPersistedChildrenRespectParentBoundaries() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { model = ViewModelProvider(it)[AppViewModel::class.java] }
            val initial = awaitState("initial source load") { !it.loading && !it.busy }
            assertFalse(initial.fatalStorageError)
            assertFalse(initial.pinReady)
            assertTrue(initial.profiles.isEmpty())
            val catalog = checkNotNull(initial.catalog) { "The functional artifact must include original source assets." }
            assertEquals(114, catalog.surahs.size)
            assertEquals(6_236, catalog.verseCount)
            assertTrue(checkNotNull(catalog.verse(AyahKey(1, 1))).arabic.isNotBlank())
            compose.onNodeWithText(localizedString("ar", R.string.ob_welcome_title)).assertIsDisplayed()
            compose.onNodeWithText(localizedString("ar", R.string.ob_continue)).performScrollTo().performClick()
            awaitState("parent introduction") { it.firstRunStep == FirstRunStep.PARENT_INTRO }
            compose.onNodeWithText(localizedString("ar", R.string.ob_parent_title)).assertIsDisplayed()
            compose.onNodeWithText(localizedString("ar", R.string.ob_continue)).performScrollTo().performClick()
            awaitState("PIN page") { it.firstRunStep == FirstRunStep.PIN }
            compose.onNodeWithText(localizedString("ar", R.string.f_setup_title)).assertIsDisplayed()

            act { model.setupPin(PIN, PIN) }
            awaitState("secure PIN setup") { it.pinReady && it.parentOpen && !it.busy }
            val envelope = context.getSharedPreferences("parent-vault", Context.MODE_PRIVATE)
                .getString("encrypted-record", null)
            assertNotNull(envelope)
            assertTrue(envelope!!.contains("ciphertext"))
            assertFalse(envelope.contains(PIN))

            val creation = checkNotNull(model.state.value.activeChildCreation)
            compose.onNodeWithText(localizedString("ar", R.string.f_alias)).performTextInput("Device test seed A")
            compose.onNodeWithText(localizedString("ar", R.string.ob_next)).performClick()
            assertTrue(model.state.value.profiles.isEmpty())
            compose.onNodeWithText(localizedString("ar", R.string.ob_next)).performClick()
            assertTrue(model.state.value.profiles.isEmpty())
            compose.onNodeWithText(localizedString("ar", R.string.ob_save_child)).performClick()
            val firstState = awaitState("first profile") { it.profiles.size == 1 && it.child != null && !it.busy }
            val first = checkNotNull(firstState.child)
            assertEquals(creation.childId, first.id)
            assertNull(firstState.profileCreate)
            act { model.lockParent(); model.selectTab(ChildTab.LEARN); model.openSurah(1) }
            act { model.startSession(AyahKey(1, 1)) }
            awaitState("session start") { it.sessionVisible && it.session?.step == QgmmStep.WHY.name && !it.busy }
            reachStep(QgmmStep.LISTEN)
            awaitState("actual source audio metadata ready") { it.audio.availability == AudioAvailability.AVAILABLE && !it.busy }
            captureScreenshot("functional-listen-ar.png", localizedString("ar", R.string.f_step_listen))
            reachStep(QgmmStep.RECALL)

            act { model.revealSessionText() }
            awaitState("assisted recall recorded") { it.session?.textRevealed == true && !it.busy }
            scenario.recreate()
            scenario.onActivity { model = ViewModelProvider(it)[AppViewModel::class.java] }
            awaitState("assistance survives rotation") { !it.loading && !it.busy && it.session?.textRevealed == true }
            assertFalse(model.state.value.parentOpen)
            if (!model.state.value.sessionVisible) {
                act { model.resumeSession() }
                awaitState("resume recall") { it.sessionVisible && !it.busy }
            }
            act { model.advanceSession(true) }
            awaitState("assisted success rejected") { !it.busy }
            assertEquals(QgmmStep.RECALL.name, model.state.value.session?.step)
            assertTrue(model.state.value.session?.textRevealed == true)
            assertTrue(model.state.value.progress.all { it.successfulRecallCount == 0 })
            act { model.advanceSession(false) }
            awaitState("fresh hidden attempt") { !it.busy && it.session?.textRevealed == false }
            reachStep(QgmmStep.RECALL)
            act { model.advanceSession(true) }
            awaitState("successful recall") { !it.busy && it.session?.step == QgmmStep.CONNECT.name }
            act { model.advanceSession(true) }
            awaitState("successful linking") { !it.busy && it.session?.step == QgmmStep.VERIFY.name }
            act { model.advanceSession() }
            awaitState("parent verification gate") { it.gateAction == GateAction.VERIFY_SESSION && !it.busy }

            act { model.confirmPin(PIN, parentConfirmed = false) }
            awaitState("missing parent observation rejected") { !it.busy }
            assertEquals(QgmmStep.VERIFY.name, model.state.value.session?.step)
            assertFalse(model.state.value.session?.parentConfirmed == true)
            assertTrue(model.state.value.progress.all { it.successfulRecallCount == 0 })
            act { model.confirmPin(PIN, parentConfirmed = true) }
            val completed = awaitState("parent-confirmed completion") {
                !it.busy && it.session?.step == QgmmStep.COMPLETE.name && it.progress.any { row -> row.successfulRecallCount == 1 }
            }
            val completedSession = checkNotNull(completed.session)
            assertTrue(completedSession.parentConfirmed)
            assertNotNull(completedSession.completedAtMillis)
            assertEquals(first.id, completed.progress.single().childId.toString())
            assertEquals(AyahKey(1, 1), completed.progress.single().ayah)
            assertNotNull(completed.progress.single().nextReviewAt)
            act { model.finishSession() }
            awaitState("garden after durable completion") { !it.busy && !it.sessionVisible && it.tab == ChildTab.GARDEN }
            captureScreenshot("functional-garden-ar.png", localizedString("ar", R.string.f_garden_welcome, first.name))

            val stored = AppDatabase.create(context)
            try {
                assertEquals(1, stored.dao().getProgress(first.id, 1, 1)!!.successfulRecallCount)
                assertTrue(stored.dao().countAttempts(first.id) >= 1)
            } finally { stored.close() }

            // Keep a different unfinished lesson to exercise selection restoration, not just progress.
            // Exercise the actual child UI, including its scrolling library and lesson action.
            compose.onNodeWithText(localizedString("ar", R.string.f_choose_lesson))
                .performScrollTo().performClick()
            awaitState("library navigation from garden button") { !it.busy && it.tab == ChildTab.LEARN }
            compose.onNodeWithText(checkNotNull(catalog.surah(1)).nameAr).performClick()
            awaitState("surah selected from library") { it.selectedSurah == 1 && !it.busy }
            val lessonLabel = localizedString("ar", R.string.f_learn_ayah, 2)
            // Lazy items outside the viewport do not exist in the semantics tree yet.
            // Scroll the list until the real button is composed, then activate it.
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(lessonLabel))
            captureScreenshot("functional-surah-ar.png", lessonLabel)
            compose.onNodeWithText(lessonLabel).performClick()
            awaitState("unfinished lesson persisted") { !it.busy && it.session?.rangeStart == 2 && it.session?.step == QgmmStep.WHY.name }
            act { model.advanceSession() }
            awaitState("unfinished listening step") { !it.busy && it.session?.step == QgmmStep.LISTEN.name }
            act { model.goBack() }
            assertFalse(model.state.value.sessionVisible)

            act { model.openParent() }
            awaitState("parent gate opened") { it.gateAction == GateAction.OPEN_PARENT && !it.busy }
            act { model.confirmPin("135790") }
            awaitState("wrong PIN rejected") { !it.busy }
            assertFalse(model.state.value.parentOpen)
            act { model.savePlan(first.id, first.dailyAyahs + 1) }
            awaitState("unauthorized plan remains locked") { !it.busy }
            assertEquals(first.dailyAyahs, model.state.value.profiles.single().dailyAyahs)
            val lockedDatabase = AppDatabase.create(context)
            try { assertEquals(first.dailyAyahs, lockedDatabase.dao().getChild(first.id)!!.dailyAyahs) }
            finally { lockedDatabase.close() }
            act { model.confirmPin(PIN) }
            awaitState("parent unlocked") { it.parentOpen && !it.busy }

            // Exercise the real parent reciter control against an existing learned ayah and
            // unfinished lesson. A metadata/player preparation failure must never become a
            // fatal family-storage screen or discard either learning record.
            val beforeReaderChange = model.state.value
            val learnedBeforeReaderChange = beforeReaderChange.progress
            val unfinishedBeforeReaderChange = checkNotNull(beforeReaderChange.session)
            for (reader in listOf(AudioReader.SUDAIS, AudioReader.MISHARY)) {
                val selected = selectParentAudioReader(reader)
                assertFalse("Reciter change entered fatal storage state; notice=${selected.notice}", selected.fatalStorageError)
                assertEquals(learnedBeforeReaderChange, selected.progress)
                assertEquals(unfinishedBeforeReaderChange, selected.session)
                val readerDatabase = AppDatabase.create(context)
                try {
                    assertEquals(reader.stableRef, readerDatabase.childAudioReaderDao().selection(first.id)!!.readerRef)
                    assertEquals(1, readerDatabase.dao().getProgress(first.id, 1, 1)!!.successfulRecallCount)
                } finally { readerDatabase.close() }
            }
            scenario.recreate()
            scenario.onActivity { model = ViewModelProvider(it)[AppViewModel::class.java] }
            val readerRestored = awaitState("saved reciter survives activity recreation") {
                !it.loading && !it.busy && it.selectedConfiguration?.audioReaderSelection?.reader == AudioReader.MISHARY &&
                    it.audio.reader == AudioReader.MISHARY && it.audio.availability == AudioAvailability.AVAILABLE
            }
            assertEquals(learnedBeforeReaderChange, readerRestored.progress)
            assertEquals(unfinishedBeforeReaderChange, readerRestored.session)
            assertFalse(readerRestored.parentOpen)
            act { model.openParent() }
            awaitState("parent gate after reciter recreation") { it.gateAction == GateAction.OPEN_PARENT && !it.busy }
            act { model.confirmPin(PIN) }
            awaitState("parent unlock after reciter recreation") { it.parentOpen && !it.busy }

            act { model.addChild("Device test seed B", AgeBand.AGES_4_TO_6) }
            val twoChildren = awaitState("second profile") { it.profiles.size == 2 && !it.busy }
            val second = twoChildren.profiles.single { it.id != first.id }
            act { model.selectChild(second.id) }
            awaitState("isolated second child") { it.selectedChildId == second.id && !it.busy }
            assertTrue(model.state.value.progress.isEmpty())
            assertTrue(model.state.value.gardenUnlocks.isEmpty())
            assertNull(model.state.value.session)
            act { model.selectChild(first.id) }
            awaitState("first child progress restored") { it.selectedChildId == first.id && !it.busy && it.progress.any { row -> row.successfulRecallCount == 1 } }
            assertEquals(first.id, model.state.value.session?.childId)
            assertEquals(2, model.state.value.session?.rangeStart)
            assertEquals(QgmmStep.LISTEN.name, model.state.value.session?.step)

            act { model.openParent() }
            if (!model.state.value.parentOpen) {
                awaitState("fresh parent gate") { it.gateAction == GateAction.OPEN_PARENT && !it.busy }
                act { model.confirmPin(PIN) }
                awaitState("fresh parent authorization") { it.parentOpen && !it.busy }
            }
            scenario.moveToState(Lifecycle.State.CREATED)
            assertFalse(model.state.value.parentOpen)
            assertNull(model.state.value.gateAction)
            scenario.moveToState(Lifecycle.State.RESUMED)
            awaitState("progress survives background lock") { !it.loading && !it.busy && it.progress.any { row -> row.successfulRecallCount == 1 } }
            assertFalse(model.state.value.parentOpen)
            assertEquals(first.id, model.state.value.selectedChildId)
            assertEquals(QgmmStep.LISTEN.name, model.state.value.session?.step)
            act { model.setLanguage("en"); model.selectTab(ChildTab.GARDEN) }
            awaitState("English garden") { it.language == "en" && !it.busy && it.tab == ChildTab.GARDEN }
            compose.onNodeWithText(localizedString("en", R.string.f_app_name)).assertIsDisplayed()
            captureScreenshot("functional-garden-en.png", localizedString("en", R.string.f_garden_welcome, first.name))
        }
    }

    private fun selectParentAudioReader(reader: AudioReader): AppState {
        val choice = model.state.value.content.audioReaders.single { it.reader == reader }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(choice.name))
        compose.onNodeWithText(choice.name).performClick()
        return awaitState("parent reciter selection ${reader.name}") {
            !it.busy && it.selectedConfiguration?.audioReaderSelection?.reader == reader &&
                it.audio.reader == reader && it.audio.availability == AudioAvailability.AVAILABLE
        }
    }

    private fun reachStep(target: QgmmStep) {
        repeat(30) {
            val before = checkNotNull(model.state.value.session)
            if (before.step == target.name) return
            act { model.advanceSession() }
            awaitState("advance ${before.step}") { !it.busy && it.session != before }
        }
        fail("Session did not reach $target.")
    }

    private fun act(action: () -> Unit) {
        instrumentation.runOnMainSync { action() }
        instrumentation.waitForIdleSync()
    }

    private fun localizedString(language: String, resource: Int, vararg arguments: Any): String {
        val config = Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(language))
        }
        return context.createConfigurationContext(config).getString(resource, *arguments)
    }

    private fun awaitState(label: String, condition: (AppState) -> Boolean): AppState {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val state = model.state.value
            assertFalse("Storage failure during $label; notice=${state.notice}; code=${state.storageDiagnostic}",
                state.fatalStorageError)
            if (condition(state)) return state
            SystemClock.sleep(25)
        }
        fail("Timed out during $label; notice=${model.state.value.notice}; code=${model.state.value.storageDiagnostic}.")
        throw AssertionError(label)
    }

    private fun captureScreenshot(name: String, expectedScreenText: String) {
        // Direct ViewModel actions can finish before Compose advances its test clock.
        // Require the actual expected UI, then wait for its layout/draw before capture.
        compose.onNodeWithText(expectedScreenText).performScrollTo().assertIsDisplayed()
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        instrumentation.uiAutomation.waitForIdle(250, 5_000)
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) { "Device screenshot unavailable." }
        // AGP pulls its additional-output directory before uninstalling the tested package.
        val additionalOutput = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        val directory = additionalOutput?.let(::File) ?: checkNotNull(context.getExternalFilesDir("screenshots"))
        check(directory.exists() || directory.mkdirs())
        val output = File(directory, name)
        try { output.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
        finally { bitmap.recycle() }
        assertTrue(output.length() > 0)
    }

    companion object { private const val PIN = "246810" }
}

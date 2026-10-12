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
import com.qurangarden.app.feature.AppState
import com.qurangarden.app.feature.AppViewModel
import com.qurangarden.app.feature.ChildTab
import com.qurangarden.app.feature.GateAction
import com.qurangarden.app.feature.FirstRunStep
import com.qurangarden.app.quran.AudioAvailability
import com.qurangarden.core.learning.QgmmStep
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore
import java.util.Locale

/** Real device integration. Reset code exists only in the test APK and requires a debug package. */
@RunWith(AndroidJUnit4::class)
class FunctionalFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var context: Context
    private lateinit var model: AppViewModel

    @Before
    fun prepareFreshDebugInstallation() {
        context = instrumentation.targetContext.applicationContext
        check(context.packageName.endsWith(".debug")) { "This test requires an isolated debug installation." }
        context.deleteDatabase("quran-garden.db")
        assertTrue(context.getSharedPreferences("parent-vault", Context.MODE_PRIVATE).edit().clear().commit())
        val preferences = File(context.filesDir, "datastore/app-preferences.preferences_pb")
        if (preferences.exists()) assertTrue(preferences.delete())
        KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            if (containsAlias("quran-garden-parent-vault-v1")) deleteEntry("quran-garden-parent-vault-v1")
        }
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
            assertFalse("Storage failure during $label", state.fatalStorageError)
            if (condition(state)) return state
            SystemClock.sleep(25)
        }
        fail("Timed out during $label: busy=${model.state.value.busy}, step=${model.state.value.session?.step}.")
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

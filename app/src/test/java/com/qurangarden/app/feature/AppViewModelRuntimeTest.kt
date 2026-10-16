package com.qurangarden.app.feature

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.PinVault
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.app.data.SessionRecord
import com.qurangarden.app.data.VaultKeySource
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ProgressKey
import com.qurangarden.core.learning.RecallEvidence
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode

/** Runs the real selected-child refresh with packaged assets and generated native Room adapters. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AppViewModelRuntimeTest {
    private lateinit var application: Application
    private lateinit var model: AppViewModel
    private val store = ViewModelStore()

    @Before fun setup() {
        application = ApplicationProvider.getApplicationContext()
        application.deleteDatabase("quran-garden.db")
        application.getSharedPreferences("parent-vault", Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking { AppPreferences(application).apply { setLanguage("ar"); selectChild(null) } }
        model = AppViewModel(application)
        store.put("runtime", model)
        // Actual AES/GCM vault envelope; hardware AndroidKeyStore enrollment is a device check.
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val keys = object : VaultKeySource {
            override fun existing(): SecretKey = key
            override fun existingOrCreate(): SecretKey = key
        }
        AppViewModel::class.java.getDeclaredField("vault").apply { isAccessible = true }
            .set(model, PinVault(application, keys))
        await("initial source load") { !it.loading && !it.busy }
        model.onForeground()
        model.advanceFirstRun()
        model.advanceFirstRun()
        assertEquals(FirstRunStep.PIN, model.state.value.firstRunStep)
        model.setupPin("123456", "123456")
        await("parent setup") { it.pinReady && it.parentOpen && !it.busy }
    }

    @After fun teardown() {
        store.clear()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun realChildCreationAndReaderSwitchKeepLocalFamilyUsable() {
        model.addChild("Runtime seed", AgeBand.AGES_7_TO_9)
        val childReady = await("complete selected-child refresh") {
            it.profiles.size == 1 && it.content.reviewedLibrary != null && !it.parentOpen && !it.busy
        }
        val child = checkNotNull(childReady.child)
        assertEquals("ar", childReady.language)
        // Seed real nonempty progress and an unfinished session, then reload through the
        // real ViewModel. Reader changes and the parent report must preserve both.
        val database = AppViewModel::class.java.getDeclaredField("database").apply { isAccessible = true }
            .get(model) as QuranGardenDatabase
        val family = QuranGardenRepository(database)
        val at = Instant.ofEpochMilli(System.currentTimeMillis())
        runBlocking {
            family.recordRecall(RecallEvidence("runtime-parent-report", ProgressKey(ChildId.parse(child.id),
                AyahKey(1, 1)), true, true, true, at))
            family.saveSession(child.id, SessionRecord(child.id, 1, 2, 2, "LISTEN", startedAtMillis = at.toEpochMilli()))
        }
        model.selectChild(child.id)
        val learned = await("stored progress and unfinished session") {
            it.progress.size == 1 && it.session?.step == "LISTEN" && !it.busy
        }
        model.openParent()
        await("parent PIN gate") { it.gateAction == GateAction.OPEN_PARENT && !it.busy }
        model.confirmPin("123456", false)
        val parent = await("fresh parent grant and report") {
            it.parentOpen && it.parentReport?.learnedAyahs == 1 && !it.busy
        }
        model.chooseAudioReader(ParentAudioReaderRequest(ChildId.parse(child.id), parent.securityEpoch, AudioReader.SUDAIS))
        val second = await("Sudais prepared") {
            it.selectedConfiguration?.audioReaderSelection?.reader == AudioReader.SUDAIS && !it.busy
        }
        assertEquals(learned.progress, second.progress)
        assertEquals(learned.session, second.session)
        model.chooseAudioReader(ParentAudioReaderRequest(ChildId.parse(child.id), second.securityEpoch, AudioReader.MISHARY))
        val original = await("Mishary restored") {
            it.selectedConfiguration?.audioReaderSelection?.reader == AudioReader.MISHARY && !it.busy
        }
        assertEquals(childReady.profiles, original.profiles)
        assertEquals(learned.progress, original.progress)
        assertEquals(learned.session, original.session)
        assertEquals(1, original.parentReport?.learnedAyahs)
        assertFalse(original.fatalStorageError)

        // Enter the actual error boundary, then use the same retry action as the screen.
        // The validated reload must keep all owned data and must not restore a parent grant.
        AppViewModel::class.java.getDeclaredMethod("failStorage", Exception::class.java).apply {
            isAccessible = true
        }.invoke(model, IllegalStateException("Synthetic transient fixture failure"))
        assertTrue(model.state.value.fatalStorageError)
        assertFalse(model.state.value.parentOpen)
        model.retryLocalStorage()
        model.retryLocalStorage() // An already busy recovery cannot start another reload.
        val recovered = await("validated storage recovery", allowStorageRecovery = true) {
            !it.loading && !it.busy && !it.fatalStorageError
        }
        assertEquals(original.profiles, recovered.profiles)
        assertEquals(learned.progress, recovered.progress)
        assertEquals(learned.session, recovered.session)
        assertEquals(AudioReader.MISHARY, recovered.selectedConfiguration?.audioReaderSelection?.reader)
        assertTrue(recovered.pinReady)
        assertFalse(recovered.parentOpen)
        assertFalse(recovered.sessionVisible)
        assertNull(recovered.storageDiagnostic)
    }

    private fun await(label: String, allowStorageRecovery: Boolean = false, condition: (AppState) -> Boolean): AppState {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45)
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            val current = model.state.value
            if (!allowStorageRecovery || !current.loading) {
                assertFalse("$label: ${current.storageDiagnostic ?: current.notice}", current.fatalStorageError)
            }
            if (condition(current)) return current
            Thread.sleep(10)
        }
        fail("Timed out waiting for $label: ${model.state.value.notice}")
        return model.state.value
    }
}

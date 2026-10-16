package com.qurangarden.app.feature

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.core.settings.ReadingPreferences
import com.qurangarden.core.settings.InlineMeaningPreferences
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Uses the actual DataStore writer and independently decodes its committed disk file. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class AppPreferencesTest {
    private lateinit var context: Context
    private lateinit var store: DataStore<Preferences>
    private lateinit var storeJob: Job
    private lateinit var committedFile: File
    private lateinit var preferences: AppPreferences
    private val childId = "12345678-abcd-4abc-8def-123456789abc"

    @Before
    fun prepare() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        // Robolectric replaces the Application between tests. Own a unique real
        // DataStore here instead of retaining the production delegate's first path.
        committedFile = context.preferencesDataStoreFile("test-app-preferences-${UUID.randomUUID()}")
        storeJob = SupervisorJob()
        store = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(storeJob + Dispatchers.IO),
            produceFile = { committedFile },
        )
        preferences = AppPreferences(store)
        withTimeout(10_000) {
            preferences.setLanguage("ar")
            preferences.selectChild(null)
            preferences.setReadingPreferences(ReadingPreferences())
        }
    }

    @After
    fun closeStore() = runBlocking {
        withContext(NonCancellable) {
            storeJob.cancelAndJoin()
            committedFile.delete()
        }
        Unit
    }

    @Test
    fun unsetFamilyLanguageDefaultsToArabicUntilEnglishIsExplicitlySaved() = runBlocking {
        withTimeout(10_000) {
            store.edit { it.remove(stringPreferencesKey("language")) }
            assertEquals("ar", AppPreferences(store).read().language)
            preferences.setLanguage("en")
            assertEquals("en", AppPreferences(store).read().language)
            preferences.setReadingPreferences(ReadingPreferences(44, highContrast = true))
            assertEquals("en", AppPreferences(store).read().language)
        }
    }

    @Test
    fun displayChoicesSurviveWrapperRecreationAndReachDiskWithoutChangingUiIdentity() = runBlocking {
        withTimeout(10_000) {
            val reading = ReadingPreferences(44, highContrast = true, reducedMotion = true, focusMode = true)
            preferences.setLanguage("en")
            preferences.selectChild(childId)
            preferences.setReadingPreferences(reading)

            val recreated = AppPreferences(store)
            val expected = AppPreferenceSnapshot("en", childId, reading)
            assertEquals(expected, recreated.read())
            assertEquals(reading, recreated.readingPreferences.first())
            assertCommittedFile(expected)
        }
    }

    @Test
    fun displayResetPersistsDefaultsWhileRetainingLanguageAndChildSelection() = runBlocking {
        withTimeout(10_000) {
            preferences.setLanguage("en")
            preferences.selectChild(childId)
            preferences.setReadingPreferences(
                ReadingPreferences(22, highContrast = true, reducedMotion = true, focusMode = true),
            )
            preferences.setReadingPreferences(ReadingPreferences())

            val expected = AppPreferenceSnapshot("en", childId, ReadingPreferences())
            assertEquals(expected, AppPreferences(store).read())
            assertCommittedFile(expected)
        }
    }

    @Test
    fun inlineOriginalChoicesPersistIndependentlyAndTypographyResetKeepsThem() = runBlocking {
        withTimeout(10_000) {
            preferences.setLanguage("en")
            preferences.selectChild(childId)
            val choices = InlineMeaningPreferences(showArabicOriginal = true, showEnglishTranslation = true)
            preferences.setInlineMeaningPreferences(choices)
            preferences.setReadingPreferences(ReadingPreferences(44, highContrast = true))
            preferences.setReadingPreferences(ReadingPreferences())
            val expected = AppPreferenceSnapshot("en", childId, ReadingPreferences(), choices)
            assertEquals(expected, AppPreferences(store).read())
            assertCommittedFile(expected)
        }
    }

    @Test
    fun revokedInlineScopeAbortsBothToggleWritesAndLeavesOtherPreferencesUnchanged() = runBlocking {
        withTimeout(10_000) {
            val before = preferences.read()
            var checks = 0
            try {
                preferences.setInlineMeaningPreferences(InlineMeaningPreferences(true, true)) {
                    check(++checks == 1) { "The child scope was revoked." }
                }
                throw AssertionError("Revoked preference edit must abort")
            } catch (_: IllegalStateException) { }
            assertEquals(2, checks)
            assertEquals(before, AppPreferences(store).read())
        }
    }

    private suspend fun assertCommittedFile(expected: AppPreferenceSnapshot) {
        assertTrue("DataStore must commit a disk file", committedFile.isFile && committedFile.length() > 0)
        val copiedFile = context.preferencesDataStoreFile("reading-test-${UUID.randomUUID()}")
        committedFile.copyTo(copiedFile)
        val readerJob = SupervisorJob()
        val scope = CoroutineScope(readerJob + Dispatchers.IO)
        try {
            // A separate, copied path prevents a second active DataStore for the
            // application's file and proves values came from disk rather than its cache.
            val diskReader = PreferenceDataStoreFactory.create(scope = scope, produceFile = { copiedFile })
            val values = diskReader.data.first()
            assertEquals(expected.language, values[stringPreferencesKey("language")])
            assertEquals(expected.selectedChildId, values[stringPreferencesKey("selected-child")])
            assertEquals(expected.readingPreferences.quranFontSizeSp,
                values[intPreferencesKey("reading-quran-font-size-sp")])
            assertEquals(expected.readingPreferences.highContrast,
                values[booleanPreferencesKey("reading-high-contrast")])
            assertEquals(expected.readingPreferences.reducedMotion,
                values[booleanPreferencesKey("reading-reduced-motion")])
            assertEquals(expected.readingPreferences.focusMode,
                values[booleanPreferencesKey("reading-focus-mode")])
            assertEquals(expected.inlineMeaningPreferences.showArabicOriginal,
                values[booleanPreferencesKey("inline-meaning-arabic-original")] ?: false)
            assertEquals(expected.inlineMeaningPreferences.showEnglishTranslation,
                values[booleanPreferencesKey("inline-meaning-english-translation")] ?: false)
        } finally {
            withContext(NonCancellable) {
                readerJob.cancelAndJoin()
                copiedFile.delete()
            }
        }
    }
}

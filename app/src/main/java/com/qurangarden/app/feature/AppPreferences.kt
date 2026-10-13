package com.qurangarden.app.feature

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.qurangarden.core.settings.ReadingPreferences
import com.qurangarden.core.settings.InlineMeaningPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.quranPreferencesDataStore by preferencesDataStore(name = "app-preferences")

data class AppPreferenceSnapshot(
    val language: String,
    val selectedChildId: String?,
    val readingPreferences: ReadingPreferences = ReadingPreferences(),
    val inlineMeaningPreferences: InlineMeaningPreferences = InlineMeaningPreferences(),
)

/** Non-secret UI preferences only; progress is in Room and credentials are in PinVault. */
class AppPreferences internal constructor(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.quranPreferencesDataStore)

    private val writeMutex = Mutex()
    private val languageKey = stringPreferencesKey("language")
    private val selectedChildKey = stringPreferencesKey("selected-child")
    private val quranFontSizeKey = intPreferencesKey("reading-quran-font-size-sp")
    private val highContrastKey = booleanPreferencesKey("reading-high-contrast")
    private val reducedMotionKey = booleanPreferencesKey("reading-reduced-motion")
    private val focusModeKey = booleanPreferencesKey("reading-focus-mode")
    private val arabicMeaningKey = booleanPreferencesKey("inline-meaning-arabic-original")
    private val englishMeaningKey = booleanPreferencesKey("inline-meaning-english-translation")

    val snapshots: Flow<AppPreferenceSnapshot> = store.data.map(::decode).distinctUntilChanged()
    val readingPreferences: Flow<ReadingPreferences> = snapshots.map { it.readingPreferences }.distinctUntilChanged()

    suspend fun read(): AppPreferenceSnapshot = snapshots.first()

    private fun decode(values: Preferences): AppPreferenceSnapshot = AppPreferenceSnapshot(
        language = values[languageKey]?.takeIf { it == "ar" || it == "en" } ?: "ar",
        selectedChildId = values[selectedChildKey],
        readingPreferences = ReadingPreferences.fromStored(
            quranFontSizeSp = values[quranFontSizeKey],
            highContrast = values[highContrastKey],
            reducedMotion = values[reducedMotionKey],
            focusMode = values[focusModeKey],
        ),
        inlineMeaningPreferences = InlineMeaningPreferences(values[arabicMeaningKey] ?: false,
            values[englishMeaningKey] ?: false),
    )

    suspend fun setLanguage(language: String) {
        require(language == "ar" || language == "en")
        writeMutex.withLock { store.edit { it[languageKey] = language } }
    }

    suspend fun selectChild(childId: String?) {
        writeMutex.withLock {
            store.edit {
                if (childId == null) it.remove(selectedChildKey) else it[selectedChildKey] = childId
            }
        }
    }

    /** The four values commit together, preserving language, child selection and progress. */
    suspend fun setReadingPreferences(preferences: ReadingPreferences) {
        writeMutex.withLock {
            store.edit {
                it[quranFontSizeKey] = preferences.quranFontSizeSp
                it[highContrastKey] = preferences.highContrast
                it[reducedMotionKey] = preferences.reducedMotion
                it[focusModeKey] = preferences.focusMode
            }
        }
    }

    /** Independent device display choices; source text and learning evidence stay in their owners. */
    suspend fun setInlineMeaningPreferences(preferences: InlineMeaningPreferences, commitGuard: () -> Unit = {}) {
        writeMutex.withLock {
            store.edit {
                commitGuard()
                it[arabicMeaningKey] = preferences.showArabicOriginal
                it[englishMeaningKey] = preferences.showEnglishTranslation
                commitGuard()
            }
        }
    }
}

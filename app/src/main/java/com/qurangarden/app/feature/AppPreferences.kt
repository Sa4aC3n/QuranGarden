package com.qurangarden.app.feature

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.quranPreferencesDataStore by preferencesDataStore(name = "app-preferences")

data class AppPreferenceSnapshot(val language: String, val selectedChildId: String?)

/** Non-secret UI preferences only; progress is in Room and credentials are in PinVault. */
class AppPreferences(context: Context) {
    private val store = context.applicationContext.quranPreferencesDataStore
    private val languageKey = stringPreferencesKey("language")
    private val selectedChildKey = stringPreferencesKey("selected-child")

    suspend fun read(): AppPreferenceSnapshot = store.data.map {
        AppPreferenceSnapshot(it[languageKey]?.takeIf { tag -> tag == "ar" || tag == "en" } ?: "ar",
            it[selectedChildKey])
    }.first()

    suspend fun setLanguage(language: String) {
        require(language == "ar" || language == "en")
        store.edit { it[languageKey] = language }
    }

    suspend fun selectChild(childId: String?) {
        store.edit {
            if (childId == null) it.remove(selectedChildKey) else it[selectedChildKey] = childId
        }
    }
}

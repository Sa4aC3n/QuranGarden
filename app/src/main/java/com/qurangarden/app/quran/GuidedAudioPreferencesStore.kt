package com.qurangarden.app.quran

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.qurangarden.core.audio.GuidedAudioDefaults
import com.qurangarden.core.audio.GuidedAudioDefaultsCodec
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first

private val Context.guidedAudioDataStore by preferencesDataStore(name = "guided-audio-settings")

/** One authoritative DataStore instance; restoring this file never restores or starts playback. */
internal class GuidedAudioPreferencesStore(context: Context) {
    private val store = context.applicationContext.guidedAudioDataStore
    private val settingsKey = stringPreferencesKey("defaults-v1")

    suspend fun read(): GuidedAudioDefaults {
        val preferences = store.data.catch { failure ->
            if (failure is IOException) emit(emptyPreferences()) else throw failure
        }.first()
        return GuidedAudioDefaultsCodec.decode(preferences[settingsKey])
    }

    suspend fun save(defaults: GuidedAudioDefaults) {
        store.edit { it[settingsKey] = GuidedAudioDefaultsCodec.encode(defaults) }
    }
}

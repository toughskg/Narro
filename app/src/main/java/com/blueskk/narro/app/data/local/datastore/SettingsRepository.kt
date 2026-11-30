package com.blueskk.narro.app.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

data class AppSettings(
    val speechRate: Float = 1.0f,
    val lockEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val voiceName: String? = null,
    val voiceLocaleTag: String? = null,
)

class SettingsRepository(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.settingsDataStore)

    val settings: Flow<AppSettings> = store.data.map { preferences ->
        AppSettings(
            speechRate = preferences[SPEECH_RATE] ?: 1.0f,
            lockEnabled = preferences[LOCK_ENABLED] ?: false,
            biometricEnabled = preferences[BIOMETRIC_ENABLED] ?: false,
            voiceName = preferences[VOICE_NAME],
            voiceLocaleTag = preferences[VOICE_LOCALE],
        )
    }

    suspend fun setSpeechRate(value: Float) {
        store.edit { it[SPEECH_RATE] = value.coerceIn(0.5f, 2.0f) }
    }

    suspend fun setVoice(name: String?, localeTag: String?) {
        store.edit {
            if (name == null) it.remove(VOICE_NAME) else it[VOICE_NAME] = name
            if (localeTag == null) it.remove(VOICE_LOCALE) else it[VOICE_LOCALE] = localeTag
        }
    }

    suspend fun setLockEnabled(enabled: Boolean) {
        store.edit {
            it[LOCK_ENABLED] = enabled
            if (!enabled) it[BIOMETRIC_ENABLED] = false
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        store.edit { it[BIOMETRIC_ENABLED] = enabled }
    }

    companion object {
        private val SPEECH_RATE = floatPreferencesKey("speech_rate")
        private val LOCK_ENABLED = booleanPreferencesKey("lock_enabled")
        private val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        private val VOICE_NAME = stringPreferencesKey("voice_name")
        private val VOICE_LOCALE = stringPreferencesKey("voice_locale")
    }
}

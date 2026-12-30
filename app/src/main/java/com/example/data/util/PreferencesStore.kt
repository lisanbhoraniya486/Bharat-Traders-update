package com.example.data.util

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppLanguage
import com.example.data.model.AppTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.bharatDataStore: DataStore<Preferences> by preferencesDataStore(name = "bharat_hisab_prefs")

class PreferencesStore(private val context: Context) {
    private val keyLang = stringPreferencesKey("app_language")
    private val keyTheme = stringPreferencesKey("app_theme")
    private val keyAiBtnY = floatPreferencesKey("ai_button_y_fraction")
    private val keyAiAutoSpeak = booleanPreferencesKey("ai_auto_speak_enabled")

    val languageFlow: Flow<AppLanguage> = context.bharatDataStore.data.map { prefs ->
        AppLanguage.fromCode(prefs[keyLang])
    }

    val themeFlow: Flow<AppTheme> = context.bharatDataStore.data.map { prefs ->
        AppTheme.fromValue(prefs[keyTheme])
    }

    val aiButtonYFractionFlow: Flow<Float> = context.bharatDataStore.data.map { prefs ->
        prefs[keyAiBtnY] ?: 0.72f
    }

    val aiAutoSpeakFlow: Flow<Boolean> = context.bharatDataStore.data.map { prefs ->
        prefs[keyAiAutoSpeak] ?: true
    }

    suspend fun saveLanguage(lang: AppLanguage) {
        context.bharatDataStore.edit { it[keyLang] = lang.code }
    }

    suspend fun saveTheme(theme: AppTheme) {
        context.bharatDataStore.edit { it[keyTheme] = theme.value }
    }

    suspend fun saveAiButtonYFraction(fraction: Float) {
        context.bharatDataStore.edit { it[keyAiBtnY] = fraction.coerceIn(0.15f, 0.85f) }
    }

    suspend fun saveAiAutoSpeak(enabled: Boolean) {
        context.bharatDataStore.edit { it[keyAiAutoSpeak] = enabled }
    }
}

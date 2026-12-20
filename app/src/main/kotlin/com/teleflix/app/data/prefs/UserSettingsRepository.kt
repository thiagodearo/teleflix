package com.teleflix.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.teleflix.app.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "teleflix_settings")

data class UserSettings(
    val telegramApiId: Int,
    val telegramApiHash: String,
    val tmdbApiKey: String,
    val tmdbLanguage: String,
    val maxCacheMb: Int,
    val onboardingCompleted: Boolean,
    val githubToken: String,
    val autoCheckUpdates: Boolean,
    val minMovieDurationMinutes: Int,
    val geminiApiKey: String,
) {
    val hasTelegramCredentials: Boolean
        get() = telegramApiId > 0 && telegramApiHash.isNotBlank()

    val hasTmdbKey: Boolean
        get() = tmdbApiKey.isNotBlank()

    val hasGeminiKey: Boolean
        get() = geminiApiKey.isNotBlank()
}

class UserSettingsRepository(private val context: Context) {

    private object Keys {
        val TELEGRAM_API_ID = intPreferencesKey("telegram_api_id")
        val TELEGRAM_API_HASH = stringPreferencesKey("telegram_api_hash")
        val TMDB_API_KEY = stringPreferencesKey("tmdb_api_key")
        val TMDB_LANGUAGE = stringPreferencesKey("tmdb_language")
        val MAX_CACHE_MB = intPreferencesKey("max_cache_mb")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val GITHUB_TOKEN = stringPreferencesKey("github_token")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val LAST_NOTIFIED_UPDATE_KEY = stringPreferencesKey("last_notified_update_key")
        val MIN_MOVIE_DURATION_MINUTES = intPreferencesKey("min_movie_duration_minutes")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
        val apiId = prefs[Keys.TELEGRAM_API_ID]?.takeIf { it > 0 } ?: BuildConfig.DEFAULT_TELEGRAM_API_ID
        val apiHash = prefs[Keys.TELEGRAM_API_HASH]?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_TELEGRAM_API_HASH
        val tmdbKey = prefs[Keys.TMDB_API_KEY]?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_TMDB_API_KEY
        val language = prefs[Keys.TMDB_LANGUAGE] ?: "pt-BR"
        val maxCache = prefs[Keys.MAX_CACHE_MB] ?: 1024
        val onboarded = prefs[Keys.ONBOARDING_COMPLETED] ?: (apiId > 0 && apiHash.isNotBlank())
        val githubToken = prefs[Keys.GITHUB_TOKEN]?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_GITHUB_TOKEN
        val autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true
        val minMovieDurationMinutes = prefs[Keys.MIN_MOVIE_DURATION_MINUTES] ?: 10
        val geminiApiKey = prefs[Keys.GEMINI_API_KEY].orEmpty()

        UserSettings(
            telegramApiId = apiId,
            telegramApiHash = apiHash,
            tmdbApiKey = tmdbKey,
            tmdbLanguage = language,
            maxCacheMb = maxCache,
            onboardingCompleted = onboarded,
            githubToken = githubToken,
            autoCheckUpdates = autoCheckUpdates,
            minMovieDurationMinutes = minMovieDurationMinutes,
            geminiApiKey = geminiApiKey,
        )
    }

    suspend fun getSettings(): UserSettings = settingsFlow.first()

    suspend fun saveCredentials(
        telegramApiId: Int,
        telegramApiHash: String,
        tmdbApiKey: String,
        markOnboardingComplete: Boolean = true,
    ) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.TELEGRAM_API_ID] = telegramApiId
            prefs[Keys.TELEGRAM_API_HASH] = telegramApiHash.trim()
            prefs[Keys.TMDB_API_KEY] = tmdbApiKey.trim()
            if (markOnboardingComplete) {
                prefs[Keys.ONBOARDING_COMPLETED] = true
            }
        }
    }

    suspend fun setTmdbLanguage(language: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.TMDB_LANGUAGE] = language
        }
    }

    suspend fun setMaxCacheMb(maxCacheMb: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.MAX_CACHE_MB] = maxCacheMb.coerceIn(256, 16384)
        }
    }

    suspend fun setGithubToken(token: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.GITHUB_TOKEN] = token.trim()
        }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.AUTO_CHECK_UPDATES] = enabled
        }
    }

    suspend fun getLastNotifiedUpdateKey(): String {
        return context.settingsDataStore.data.first()[Keys.LAST_NOTIFIED_UPDATE_KEY].orEmpty()
    }

    suspend fun setLastNotifiedUpdateKey(key: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.LAST_NOTIFIED_UPDATE_KEY] = key
        }
    }

    suspend fun setMinMovieDurationMinutes(minutes: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.MIN_MOVIE_DURATION_MINUTES] = minutes.coerceIn(0, 120)
        }
    }

    suspend fun setGeminiApiKey(apiKey: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.GEMINI_API_KEY] = apiKey.trim()
        }
    }
}

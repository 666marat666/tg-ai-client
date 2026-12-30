package com.tgaiclient.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AiProvider(val displayName: String) {
    GEMINI("Google Gemini (AI Studio)"),
    OPENAI("OpenAI / OpenAI-compatible")
}

data class AppSettings(
    val apiId: Int = 0,
    val apiHash: String = "",
    val geminiApiKey: String = "",
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val openAiApiKey: String = "",
    val openAiBaseUrl: String = DEFAULT_OPENAI_BASE_URL,
    val openAiModel: String = DEFAULT_OPENAI_MODEL,
    val preferredProvider: AiProvider = AiProvider.GEMINI
) {
    val hasTelegramCredentials: Boolean
        get() = apiId > 0 && apiHash.isNotBlank()

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
        const val DEFAULT_OPENAI_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_OPENAI_MODEL = "gpt-4o-mini"
    }
}

class SecurePrefs(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = createEncryptedPrefs(appContext)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            buildEncryptedPrefs(context)
        } catch (_: Exception) {
            // Recover cleanly if Keystore keyset became invalid after backup/restore
            context.deleteSharedPreferences(PREFS_FILE_NAME)
            buildEncryptedPrefs(context)
        }
    }

    private fun buildEncryptedPrefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun readSettings(): AppSettings {
        val providerName = prefs.getString(KEY_AI_PROVIDER, AiProvider.GEMINI.name)
        val provider = AiProvider.entries.firstOrNull { it.name == providerName } ?: AiProvider.GEMINI
        return AppSettings(
            apiId = prefs.getInt(KEY_API_ID, 0),
            apiHash = prefs.getString(KEY_API_HASH, "").orEmpty(),
            geminiApiKey = prefs.getString(KEY_GEMINI_API_KEY, "").orEmpty(),
            geminiModel = prefs.getString(KEY_GEMINI_MODEL, AppSettings.DEFAULT_GEMINI_MODEL)
                .orEmpty()
                .ifBlank { AppSettings.DEFAULT_GEMINI_MODEL },
            openAiApiKey = prefs.getString(KEY_OPENAI_API_KEY, "").orEmpty(),
            openAiBaseUrl = prefs.getString(KEY_OPENAI_BASE_URL, AppSettings.DEFAULT_OPENAI_BASE_URL)
                .orEmpty()
                .ifBlank { AppSettings.DEFAULT_OPENAI_BASE_URL },
            openAiModel = prefs.getString(KEY_OPENAI_MODEL, AppSettings.DEFAULT_OPENAI_MODEL)
                .orEmpty()
                .ifBlank { AppSettings.DEFAULT_OPENAI_MODEL },
            preferredProvider = provider
        )
    }

    fun saveTelegramCredentials(apiId: Int, apiHash: String) {
        prefs.edit()
            .putInt(KEY_API_ID, apiId)
            .putString(KEY_API_HASH, apiHash.trim())
            .apply()
        _settings.value = readSettings()
    }

    fun clearTelegramCredentials() {
        prefs.edit()
            .remove(KEY_API_ID)
            .remove(KEY_API_HASH)
            .apply()
        _settings.value = readSettings()
    }

    fun saveAiSettings(
        geminiApiKey: String,
        geminiModel: String,
        openAiApiKey: String,
        openAiBaseUrl: String,
        openAiModel: String,
        preferredProvider: AiProvider
    ) {
        prefs.edit()
            .putString(KEY_GEMINI_API_KEY, geminiApiKey.trim())
            .putString(
                KEY_GEMINI_MODEL,
                geminiModel.trim().ifBlank { AppSettings.DEFAULT_GEMINI_MODEL }
            )
            .putString(KEY_OPENAI_API_KEY, openAiApiKey.trim())
            .putString(
                KEY_OPENAI_BASE_URL,
                openAiBaseUrl.trim().trimEnd('/').ifBlank { AppSettings.DEFAULT_OPENAI_BASE_URL }
            )
            .putString(
                KEY_OPENAI_MODEL,
                openAiModel.trim().ifBlank { AppSettings.DEFAULT_OPENAI_MODEL }
            )
            .putString(KEY_AI_PROVIDER, preferredProvider.name)
            .apply()
        _settings.value = readSettings()
    }

    fun setPreferredProvider(provider: AiProvider) {
        prefs.edit().putString(KEY_AI_PROVIDER, provider.name).apply()
        _settings.value = readSettings()
    }

    companion object {
        private const val PREFS_FILE_NAME = "tg_ai_secure_prefs"
        private const val KEY_API_ID = "tg_api_id"
        private const val KEY_API_HASH = "tg_api_hash"
        private const val KEY_GEMINI_API_KEY = "ai_gemini_api_key"
        private const val KEY_GEMINI_MODEL = "ai_gemini_model"
        private const val KEY_OPENAI_API_KEY = "ai_openai_api_key"
        private const val KEY_OPENAI_BASE_URL = "ai_openai_base_url"
        private const val KEY_OPENAI_MODEL = "ai_openai_model"
        private const val KEY_AI_PROVIDER = "ai_preferred_provider"
    }
}

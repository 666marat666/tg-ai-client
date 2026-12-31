package com.tgaiclient.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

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

    val hasAnySavedKeys: Boolean
        get() = hasTelegramCredentials || geminiApiKey.isNotBlank() || openAiApiKey.isNotBlank()

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
        const val DEFAULT_OPENAI_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_OPENAI_MODEL = "gpt-4o-mini"
    }
}

@Serializable
data class PortableSettingsSnapshot(
    val apiId: Int = 0,
    val apiHash: String = "",
    val geminiApiKey: String = "",
    val geminiModel: String = AppSettings.DEFAULT_GEMINI_MODEL,
    val openAiApiKey: String = "",
    val openAiBaseUrl: String = AppSettings.DEFAULT_OPENAI_BASE_URL,
    val openAiModel: String = AppSettings.DEFAULT_OPENAI_MODEL,
    val preferredProvider: String = AiProvider.GEMINI.name
)

class SecurePrefs(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = createEncryptedPrefs(appContext)
    private val vaultFile = File(appContext.filesDir, AUTO_BACKUP_VAULT_FILE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _settings = MutableStateFlow(readOrRestoreSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            buildEncryptedPrefs(context)
        } catch (_: Exception) {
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

    private fun readOrRestoreSettings(): AppSettings {
        val current = readSettingsFromPrefs()
        if (current.hasAnySavedKeys) {
            // Keep Auto Backup vault synchronized
            writeAutoBackupVault(current)
            return current
        }
        // If EncryptedSharedPreferences was wiped on reinstall, hydrate from Android Auto Backup vault
        val restored = readAutoBackupVault()
        if (restored != null && restored.hasAnySavedKeys) {
            writeSettingsToPrefs(restored)
            return restored
        }
        return current
    }

    private fun readSettingsFromPrefs(): AppSettings {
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

    private fun writeSettingsToPrefs(s: AppSettings) {
        prefs.edit()
            .putInt(KEY_API_ID, s.apiId)
            .putString(KEY_API_HASH, s.apiHash.trim())
            .putString(KEY_GEMINI_API_KEY, s.geminiApiKey.trim())
            .putString(KEY_GEMINI_MODEL, s.geminiModel.trim().ifBlank { AppSettings.DEFAULT_GEMINI_MODEL })
            .putString(KEY_OPENAI_API_KEY, s.openAiApiKey.trim())
            .putString(
                KEY_OPENAI_BASE_URL,
                s.openAiBaseUrl.trim().trimEnd('/').ifBlank { AppSettings.DEFAULT_OPENAI_BASE_URL }
            )
            .putString(KEY_OPENAI_MODEL, s.openAiModel.trim().ifBlank { AppSettings.DEFAULT_OPENAI_MODEL })
            .putString(KEY_AI_PROVIDER, s.preferredProvider.name)
            .apply()
    }

    fun saveTelegramCredentials(apiId: Int, apiHash: String) {
        prefs.edit()
            .putInt(KEY_API_ID, apiId)
            .putString(KEY_API_HASH, apiHash.trim())
            .apply()
        val updated = readSettingsFromPrefs()
        writeAutoBackupVault(updated)
        _settings.value = updated
    }

    fun clearTelegramCredentials() {
        prefs.edit()
            .remove(KEY_API_ID)
            .remove(KEY_API_HASH)
            .apply()
        val updated = readSettingsFromPrefs()
        writeAutoBackupVault(updated)
        _settings.value = updated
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
        val updated = readSettingsFromPrefs()
        writeAutoBackupVault(updated)
        _settings.value = updated
    }

    fun importSnapshot(snapshot: PortableSettingsSnapshot): AppSettings {
        val current = _settings.value
        val provider = AiProvider.entries.firstOrNull { it.name == snapshot.preferredProvider }
            ?: current.preferredProvider
        val merged = AppSettings(
            apiId = if (snapshot.apiId > 0) snapshot.apiId else current.apiId,
            apiHash = snapshot.apiHash.trim().ifBlank { current.apiHash },
            geminiApiKey = snapshot.geminiApiKey.trim().ifBlank { current.geminiApiKey },
            geminiModel = snapshot.geminiModel.trim().ifBlank { AppSettings.DEFAULT_GEMINI_MODEL },
            openAiApiKey = snapshot.openAiApiKey.trim().ifBlank { current.openAiApiKey },
            openAiBaseUrl = snapshot.openAiBaseUrl.trim().trimEnd('/').ifBlank { AppSettings.DEFAULT_OPENAI_BASE_URL },
            openAiModel = snapshot.openAiModel.trim().ifBlank { AppSettings.DEFAULT_OPENAI_MODEL },
            preferredProvider = provider
        )
        writeSettingsToPrefs(merged)
        writeAutoBackupVault(merged)
        _settings.value = merged
        return merged
    }

    fun exportSnapshot(): PortableSettingsSnapshot {
        val s = _settings.value
        return PortableSettingsSnapshot(
            apiId = s.apiId,
            apiHash = s.apiHash,
            geminiApiKey = s.geminiApiKey,
            geminiModel = s.geminiModel,
            openAiApiKey = s.openAiApiKey,
            openAiBaseUrl = s.openAiBaseUrl,
            openAiModel = s.openAiModel,
            preferredProvider = s.preferredProvider.name
        )
    }

    private fun vaultKeySpec(): SecretKeySpec {
        // Portable AES-256 key independent of hardware Keystore so Android Auto Backup survives reinstalls
        val material = "${appContext.packageName}::tg_ai_autobackup_v1"
        val digest = MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }

    private fun writeAutoBackupVault(s: AppSettings) {
        try {
            val snapshot = PortableSettingsSnapshot(
                apiId = s.apiId,
                apiHash = s.apiHash,
                geminiApiKey = s.geminiApiKey,
                geminiModel = s.geminiModel,
                openAiApiKey = s.openAiApiKey,
                openAiBaseUrl = s.openAiBaseUrl,
                openAiModel = s.openAiModel,
                preferredProvider = s.preferredProvider.name
            )
            val plain = json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, vaultKeySpec(), GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(plain)
            vaultFile.writeBytes(iv + encrypted)
        } catch (_: Throwable) {
        }
    }

    private fun readAutoBackupVault(): AppSettings? {
        return try {
            if (!vaultFile.exists()) return null
            val bytes = vaultFile.readBytes()
            if (bytes.size <= 12) return null
            val iv = bytes.copyOfRange(0, 12)
            val ciphertext = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, vaultKeySpec(), GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            val snap = json.decodeFromString<PortableSettingsSnapshot>(plain)
            val provider = AiProvider.entries.firstOrNull { it.name == snap.preferredProvider } ?: AiProvider.GEMINI
            AppSettings(
                apiId = snap.apiId,
                apiHash = snap.apiHash,
                geminiApiKey = snap.geminiApiKey,
                geminiModel = snap.geminiModel.ifBlank { AppSettings.DEFAULT_GEMINI_MODEL },
                openAiApiKey = snap.openAiApiKey,
                openAiBaseUrl = snap.openAiBaseUrl.ifBlank { AppSettings.DEFAULT_OPENAI_BASE_URL },
                openAiModel = snap.openAiModel.ifBlank { AppSettings.DEFAULT_OPENAI_MODEL },
                preferredProvider = provider
            )
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val PREFS_FILE_NAME = "tg_ai_secure_prefs"
        private const val AUTO_BACKUP_VAULT_FILE = "tg_ai_autobackup_vault.bin"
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

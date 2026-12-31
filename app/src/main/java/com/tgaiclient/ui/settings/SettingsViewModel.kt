package com.tgaiclient.ui.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tgaiclient.TgAiApplication
import com.tgaiclient.data.prefs.AiProvider
import com.tgaiclient.export.SettingsBackupManager
import com.tgaiclient.sync.AutoSyncMonitorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CacheStats(
    val totalMessages: Int = 0,
    val mediaBytes: Long = 0L
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as TgAiApplication
    private val prefs = app.securePrefs
    private val messageDao = app.database.messageDao()
    private val tdLib = app.tdLibManager

    val settings = prefs.settings

    private val _cacheStats = MutableStateFlow(CacheStats())
    val cacheStats: StateFlow<CacheStats> = _cacheStats.asStateFlow()

    init {
        refreshStats()
    }

    fun refreshStats() {
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                CacheStats(
                    totalMessages = messageDao.getTotalMessageCount(),
                    mediaBytes = app.calculateMediaCacheSizeBytes()
                )
            }
            _cacheStats.value = stats
        }
    }

    fun saveAiSettings(
        geminiApiKey: String,
        geminiModel: String,
        openAiApiKey: String,
        openAiBaseUrl: String,
        openAiModel: String,
        preferredProvider: AiProvider
    ) {
        prefs.saveAiSettings(
            geminiApiKey = geminiApiKey,
            geminiModel = geminiModel,
            openAiApiKey = openAiApiKey,
            openAiBaseUrl = openAiBaseUrl,
            openAiModel = openAiModel,
            preferredProvider = preferredProvider
        )
    }

    fun setAutoSyncOptions(autoSyncEnabled: Boolean, notifyEnabled: Boolean) {
        prefs.setAutoSyncOptions(autoSyncEnabled, notifyEnabled)
        if (autoSyncEnabled) {
            AutoSyncMonitorService.start(app)
        } else {
            AutoSyncMonitorService.stop(app)
        }
    }

    fun pullNewSyncedMessagesNow(onResult: (Int) -> Unit) {
        viewModelScope.launch {
            val count = tdLib.syncNewMessagesForPreviouslySyncedChats()
            refreshStats()
            onResult(count)
        }
    }

    fun clearMediaCache() {
        viewModelScope.launch(Dispatchers.IO) {
            app.clearMediaAndExportCache()
            refreshStats()
        }
    }

    fun clearMessageDatabase() {
        viewModelScope.launch(Dispatchers.IO) {
            messageDao.deleteAllMessages()
            refreshStats()
        }
    }

    fun logOut(clearApiKeys: Boolean) {
        viewModelScope.launch {
            tdLib.logOut(clearCredentials = clearApiKeys)
        }
    }

    fun exportBackupToUri(
        uri: Uri,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        // Run in appScope so leaving Settings before write completes cannot produce a truncated JSON file
        app.appScope.launch {
            try {
                SettingsBackupManager.exportToUri(
                    context = app,
                    uri = uri,
                    securePrefs = prefs,
                    replyPromptDao = app.database.replyPromptDao()
                )
                withContext(Dispatchers.Main) {
                    onSuccess("Бэкап ключей и промптов сохранён")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError("Ошибка сохранения бэкапа: ${e.message}")
                }
            }
        }
    }

    fun importBackupFromUri(
        uri: Uri,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val summary = SettingsBackupManager.importFromUri(
                    context = app,
                    uri = uri,
                    securePrefs = prefs,
                    replyPromptDao = app.database.replyPromptDao()
                )
                val details = buildList {
                    if (summary.importedPromptsCount > 0) add("промптов: +${summary.importedPromptsCount}")
                    if (summary.importedAttachmentsCount > 0) add("файлов: +${summary.importedAttachmentsCount}")
                }.joinToString(", ")
                onSuccess(if (details.isNotEmpty()) "Восстановлено ($details)" else "Ключи и настройки восстановлены")
            } catch (e: Exception) {
                onError("Ошибка импорта бэкапа: ${e.message}")
            }
        }
    }
}

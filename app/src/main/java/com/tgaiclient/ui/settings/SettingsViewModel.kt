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
    val aiClient = app.aiClient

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

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    fun exportBackupToUri(
        uri: Uri,
        includeChatMedia: Boolean,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (_isBackupBusy.value) return
        _isBackupBusy.value = true
        // Run in appScope so leaving Settings before write completes cannot produce a truncated archive
        app.appScope.launch {
            try {
                SettingsBackupManager.exportFullZipToUri(
                    context = app,
                    uri = uri,
                    securePrefs = prefs,
                    replyPromptDao = app.database.replyPromptDao(),
                    chatDao = app.database.chatDao(),
                    messageDao = messageDao,
                    dossierDao = app.database.contactDossierDao(),
                    includeChatMedia = includeChatMedia
                )
                withContext(Dispatchers.Main) {
                    onSuccess("Полный ZIP-бэкап сохранён")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError("Ошибка сохранения бэкапа: ${e.message}")
                }
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    fun importBackupFromUri(
        uri: Uri,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (_isBackupBusy.value) return
        _isBackupBusy.value = true
        viewModelScope.launch {
            try {
                val summary = SettingsBackupManager.importFromUri(
                    context = app,
                    uri = uri,
                    securePrefs = prefs,
                    replyPromptDao = app.database.replyPromptDao(),
                    chatDao = app.database.chatDao(),
                    messageDao = messageDao,
                    dossierDao = app.database.contactDossierDao()
                )
                refreshStats()
                val details = buildList {
                    if (summary.importedPromptsCount > 0) add("промптов: +${summary.importedPromptsCount}")
                    if (summary.updatedPromptsCount > 0) add("обновлено: ${summary.updatedPromptsCount}")
                    if (summary.importedAttachmentsCount > 0) add("документов: +${summary.importedAttachmentsCount}")
                    if (summary.importedDossiersCount > 0) add("досье: ${summary.importedDossiersCount}")
                    if (summary.importedChatsCount > 0) add("чатов: ${summary.importedChatsCount}")
                    if (summary.importedMessagesCount > 0) add("сообщ.: ${summary.importedMessagesCount}")
                }.joinToString(", ")
                onSuccess(if (details.isNotEmpty()) "Восстановлено ($details)" else "Ключи и настройки восстановлены")
            } catch (e: Exception) {
                onError("Ошибка импорта бэкапа: ${e.message}")
            } finally {
                _isBackupBusy.value = false
            }
        }
    }
}

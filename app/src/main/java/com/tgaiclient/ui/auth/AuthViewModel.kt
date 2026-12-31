package com.tgaiclient.ui.auth

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tgaiclient.TgAiApplication
import com.tgaiclient.export.SettingsBackupManager
import com.tgaiclient.tdlib.AuthUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AuthViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as TgAiApplication
    private val tdLib = app.tdLibManager
    private val prefs = app.securePrefs

    val authState: StateFlow<AuthUiState> = tdLib.authState
    val authError: StateFlow<String?> = tdLib.authError
    val settings = prefs.settings

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    init {
        tdLib.ensureStarted()
    }

    fun submitCredentials(apiIdRaw: String, apiHash: String) {
        val parsedId = apiIdRaw.trim().toIntOrNull()
        if (parsedId == null || parsedId <= 0 || apiHash.trim().length < 16) {
            return
        }
        tdLib.applyNewCredentials(parsedId, apiHash.trim())
    }

    fun submitPhone(phone: String) {
        if (phone.isBlank()) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                tdLib.sendPhoneNumber(phone)
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun submitCode(code: String) {
        if (code.isBlank()) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                tdLib.sendAuthCode(code)
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun submitPassword(password: String) {
        if (password.isBlank()) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                tdLib.sendPassword(password)
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun resetCredentials() {
        viewModelScope.launch {
            tdLib.logOut(clearCredentials = true)
        }
    }

    fun clearError() {
        tdLib.clearAuthError()
    }

    fun restoreBackupFromUri(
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
                    replyPromptDao = app.database.replyPromptDao(),
                    chatDao = app.database.chatDao(),
                    messageDao = app.database.messageDao(),
                    dossierDao = app.database.contactDossierDao()
                )
                if (summary.settings.hasTelegramCredentials) {
                    tdLib.ensureStarted()
                }
                val details = buildList {
                    if (summary.importedPromptsCount > 0) add("промптов: +${summary.importedPromptsCount}")
                    if (summary.importedAttachmentsCount > 0) add("документов: +${summary.importedAttachmentsCount}")
                    if (summary.importedDossiersCount > 0) add("досье: ${summary.importedDossiersCount}")
                    if (summary.importedChatsCount > 0) add("чатов: ${summary.importedChatsCount}")
                    if (summary.importedMessagesCount > 0) add("сообщ.: ${summary.importedMessagesCount}")
                }.joinToString(", ")
                onSuccess(if (details.isNotEmpty()) "Бэкап восстановлен ($details)" else "Ключи восстановлены")
            } catch (e: Exception) {
                onError("Не удалось прочитать бэкап: ${e.message}")
            }
        }
    }
}

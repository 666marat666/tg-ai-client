package com.tgaiclient.ui.chat

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tgaiclient.TgAiApplication
import com.tgaiclient.ai.AiAnalysisRequest
import com.tgaiclient.data.db.ChatEntity
import com.tgaiclient.data.db.FtsQuerySanitizer
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.prefs.AiProvider
import com.tgaiclient.export.ChatExporter
import com.tgaiclient.export.ExportFormat
import com.tgaiclient.sync.ChatSyncForegroundService
import com.tgaiclient.sync.SyncProgress
import com.tgaiclient.sync.SyncRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class AiPanelState(
    val isLoading: Boolean = false,
    val responseText: String? = null,
    val attachedMediaCount: Int = 0,
    val error: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    application: Application,
    val chatId: Long
) : AndroidViewModel(application) {

    private val app = application as TgAiApplication
    private val chatDao = app.database.chatDao()
    private val messageDao = app.database.messageDao()
    private val syncManager = app.syncManager
    private val aiClient = app.aiClient
    val settings = app.securePrefs.settings

    val chat: StateFlow<ChatEntity?> = chatDao.observeChat(chatId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val indexedCount: StateFlow<Int> = messageDao.observeMessageCount(chatId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val syncProgress: StateFlow<SyncProgress> = syncManager.progress

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val messages: StateFlow<List<MessageEntity>> = _searchQuery
        .flatMapLatest { rawQuery ->
            val fts = FtsQuerySanitizer.toFtsQuery(rawQuery)
            if (fts == null) {
                messageDao.observeMessages(chatId)
            } else {
                messageDao.searchMessagesFts(chatId, fts)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _aiState = MutableStateFlow(AiPanelState())
    val aiState: StateFlow<AiPanelState> = _aiState.asStateFlow()

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun startSync(limit: Int, downloadMedia: Boolean, incrementalOnly: Boolean) {
        val title = chat.value?.title ?: "Чат #$chatId"
        ChatSyncForegroundService.start(
            app,
            SyncRequest(
                chatId = chatId,
                chatTitle = title,
                messageLimit = limit.coerceAtLeast(0),
                downloadMedia = downloadMedia,
                incrementalOnly = incrementalOnly
            )
        )
    }

    fun stopSync() {
        ChatSyncForegroundService.stop(app)
        syncManager.stopSync()
    }

    fun runAiAnalysis(
        provider: AiProvider,
        apiKey: String,
        model: String,
        openAiBaseUrl: String,
        messageLimit: Int,
        prompt: String,
        attachGeminiMedia: Boolean
    ) {
        viewModelScope.launch {
            _aiState.value = AiPanelState(isLoading = true)
            try {
                val safeLimit = messageLimit.coerceIn(1, 5000)
                val latestDesc = messageDao.getLatestMessages(chatId, safeLimit)
                val chronological = latestDesc.asReversed()
                val chatTitle = chat.value?.title ?: "Чат #$chatId"
                val result = aiClient.analyze(
                    AiAnalysisRequest(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        openAiBaseUrl = openAiBaseUrl,
                        userPrompt = prompt,
                        chatTitle = chatTitle,
                        messagesChronological = chronological,
                        attachGeminiMedia = attachGeminiMedia && provider == AiProvider.GEMINI
                    )
                )
                _aiState.value = AiPanelState(
                    isLoading = false,
                    responseText = result.responseText,
                    attachedMediaCount = result.attachedMediaCount
                )
            } catch (e: Exception) {
                _aiState.value = AiPanelState(
                    isLoading = false,
                    error = e.message ?: "Ошибка AI-запроса"
                )
            }
        }
    }

    fun countAttachableGeminiMedia(): Int {
        val dir = File(app.filesDir, "media/$chatId")
        if (!dir.exists()) return 0
        val allowed = setOf("jpg", "jpeg", "png", "webp", "ogg", "oga", "opus")
        return dir.listFiles()?.count { it.isFile && it.extension.lowercase() in allowed } ?: 0
    }

    fun exportChat(format: ExportFormat, onReady: (Intent) -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val chatEntity = chat.value ?: ChatEntity(chatId, "Чат #$chatId", null, "chat", null)
                val allMessages = messageDao.getAllMessagesAsc(chatId)
                if (allMessages.isEmpty()) {
                    onError("Нет проиндексированных сообщений для экспорта")
                    return@launch
                }
                val intent = ChatExporter.exportAndCreateShareIntent(
                    context = app,
                    chat = chatEntity,
                    messagesAsc = allMessages,
                    format = format
                )
                onReady(intent)
            } catch (e: Exception) {
                onError("Ошибка экспорта: ${e.message}")
            }
        }
    }

    class Factory(
        private val application: Application,
        private val chatId: Long
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ChatViewModel(application, chatId) as T
        }
    }
}

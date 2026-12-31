package com.tgaiclient.ui.chat

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tgaiclient.TgAiApplication
import com.tgaiclient.ai.AiAnalysisRequest
import com.tgaiclient.ai.TranscriptFormatter
import com.tgaiclient.data.db.ChatEntity
import com.tgaiclient.data.db.ChatReplyPrefsEntity
import com.tgaiclient.data.db.FtsQuerySanitizer
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.db.PromptAttachmentEntity
import com.tgaiclient.data.db.ReplyPromptEntity
import com.tgaiclient.data.prefs.AiProvider
import com.tgaiclient.export.ChatExporter
import com.tgaiclient.export.DocumentTextExtractor
import com.tgaiclient.export.ExportFormat
import com.tgaiclient.export.SettingsBackupManager
import com.tgaiclient.sync.ChatSyncForegroundService
import com.tgaiclient.sync.SyncProgress
import com.tgaiclient.sync.SyncRequest
import com.tgaiclient.tdlib.ScheduledMessageItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class AiPanelState(
    val isLoading: Boolean = false,
    val responseText: String? = null,
    val attachedMediaCount: Int = 0,
    val attachedDocsCount: Int = 0,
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
    private val replyPromptDao = app.database.replyPromptDao()
    private val tdLib = app.tdLibManager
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

    private val _draftText = MutableStateFlow("")
    val draftText: StateFlow<String> = _draftText.asStateFlow()

    private val _replyToMessage = MutableStateFlow<MessageEntity?>(null)
    val replyToMessage: StateFlow<MessageEntity?> = _replyToMessage.asStateFlow()

    private val _isSendingMessage = MutableStateFlow(false)
    val isSendingMessage: StateFlow<Boolean> = _isSendingMessage.asStateFlow()

    private val _isDraftingFastReply = MutableStateFlow(false)
    val isDraftingFastReply: StateFlow<Boolean> = _isDraftingFastReply.asStateFlow()

    private val _scheduledMessages = MutableStateFlow<List<ScheduledMessageItem>>(emptyList())
    val scheduledMessages: StateFlow<List<ScheduledMessageItem>> = _scheduledMessages.asStateFlow()

    private val _uiNotice = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val uiNotice: SharedFlow<String> = _uiNotice.asSharedFlow()

    val replyPrompts: StateFlow<List<ReplyPromptEntity>> = replyPromptDao.observeAllPrompts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val attachmentsByPrompt: StateFlow<Map<Long, List<PromptAttachmentEntity>>> =
        replyPromptDao.observeAllAttachments()
            .map { list -> list.groupBy { it.promptId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val chatReplyPrefs: StateFlow<ChatReplyPrefsEntity?> =
        replyPromptDao.observeChatReplyPrefs(chatId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val activeReplyPrompt: StateFlow<ReplyPromptEntity?> = combine(
        replyPrompts,
        chatReplyPrefs
    ) { prompts, prefs ->
        val selectedId = prefs?.activePromptId
        prompts.firstOrNull { it.id == selectedId } ?: prompts.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val replyContextCount: StateFlow<Int> = combine(
        chatReplyPrefs,
        activeReplyPrompt
    ) { prefs, prompt ->
        prefs?.contextMessageCount ?: prompt?.defaultContextMessages ?: 50
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 50)

    init {
        refreshScheduledMessages()
        viewModelScope.launch {
            tdLib.sendFailures.collect { (failedChatId, errorMsg) ->
                if (failedChatId == chatId) {
                    _uiNotice.tryEmit("Ошибка доставки: $errorMsg")
                }
            }
        }
        viewModelScope.launch {
            tdLib.scheduledUpdates.collect { updatedChatId ->
                if (updatedChatId == chatId) {
                    refreshScheduledMessages()
                }
            }
        }
    }

    fun updateDraftText(text: String) {
        _draftText.value = text
    }

    fun setReplyToMessage(message: MessageEntity?) {
        _replyToMessage.value = message
    }

    fun applyAiDraft(text: String) {
        _draftText.value = text.trim()
    }

    fun selectPromptForChat(prompt: ReplyPromptEntity) {
        viewModelScope.launch {
            replyPromptDao.upsertChatReplyPrefs(
                ChatReplyPrefsEntity(
                    chatId = chatId,
                    activePromptId = prompt.id,
                    contextMessageCount = prompt.defaultContextMessages
                )
            )
        }
    }

    fun updateReplyContextCount(count: Int) {
        val safeCount = count.coerceIn(5, 2000)
        viewModelScope.launch {
            replyPromptDao.upsertChatReplyPrefs(
                ChatReplyPrefsEntity(
                    chatId = chatId,
                    activePromptId = activeReplyPrompt.value?.id,
                    contextMessageCount = safeCount
                )
            )
        }
    }

    fun saveReplyPrompt(
        existingId: Long?,
        name: String,
        instructions: String,
        defaultContextMessages: Int,
        matchMyStyle: Boolean,
        initialLongTextTitle: String? = null,
        initialLongTextBody: String? = null
    ) {
        viewModelScope.launch {
            val savedId = replyPromptDao.upsertPrompt(
                ReplyPromptEntity(
                    id = existingId ?: 0L,
                    name = name.trim(),
                    instructions = instructions.trim(),
                    defaultContextMessages = defaultContextMessages.coerceIn(5, 2000),
                    matchMyStyle = matchMyStyle
                )
            )
            val targetId = existingId ?: savedId
            if (!initialLongTextBody.isNullOrBlank()) {
                try {
                    val att = DocumentTextExtractor.createTextAttachment(
                        context = app,
                        promptId = targetId,
                        title = initialLongTextTitle ?: name,
                        content = initialLongTextBody
                    )
                    replyPromptDao.insertAttachment(att)
                } catch (e: Exception) {
                    _uiNotice.tryEmit("Промпт сохранён, но ошибка текста: ${e.message}")
                }
            }
            replyPromptDao.upsertChatReplyPrefs(
                ChatReplyPrefsEntity(
                    chatId = chatId,
                    activePromptId = targetId,
                    contextMessageCount = defaultContextMessages.coerceIn(5, 2000)
                )
            )
            SettingsBackupManager.mirrorPromptsToAutoBackupVault(app, app.securePrefs, replyPromptDao)
        }
    }

    fun deleteReplyPrompt(promptId: Long) {
        viewModelScope.launch {
            val attachments = replyPromptDao.getAttachmentsForPrompt(promptId)
            attachments.forEach { att -> att.localFilePath?.let { File(it).delete() } }
            replyPromptDao.deleteAttachmentsForPrompt(promptId)
            replyPromptDao.deletePrompt(promptId)
            SettingsBackupManager.mirrorPromptsToAutoBackupVault(app, app.securePrefs, replyPromptDao)
        }
    }

    fun attachDocumentToPrompt(promptId: Long, uri: Uri) {
        viewModelScope.launch {
            try {
                val attachment = DocumentTextExtractor.importDocumentAsAttachment(
                    context = app,
                    promptId = promptId,
                    uri = uri
                )
                replyPromptDao.insertAttachment(attachment)
                SettingsBackupManager.mirrorPromptsToAutoBackupVault(app, app.securePrefs, replyPromptDao)
                _uiNotice.tryEmit("Файл «${attachment.fileName}» прикреплён (${attachment.extractedText.length} симв.)")
            } catch (e: Exception) {
                _uiNotice.tryEmit(e.message ?: "Не удалось прикрепить файл")
            }
        }
    }

    fun attachProlongedTextToPrompt(promptId: Long, title: String, content: String) {
        viewModelScope.launch {
            try {
                val attachment = DocumentTextExtractor.createTextAttachment(
                    context = app,
                    promptId = promptId,
                    title = title,
                    content = content
                )
                replyPromptDao.insertAttachment(attachment)
                SettingsBackupManager.mirrorPromptsToAutoBackupVault(app, app.securePrefs, replyPromptDao)
                _uiNotice.tryEmit("Текст сохранён как «${attachment.fileName}»")
            } catch (e: Exception) {
                _uiNotice.tryEmit(e.message ?: "Не удалось сохранить текст")
            }
        }
    }

    fun deleteAttachment(attachment: PromptAttachmentEntity) {
        viewModelScope.launch {
            attachment.localFilePath?.let { File(it).delete() }
            replyPromptDao.deleteAttachment(attachment.id)
            SettingsBackupManager.mirrorPromptsToAutoBackupVault(app, app.securePrefs, replyPromptDao)
            _uiNotice.tryEmit("Файл «${attachment.fileName}» удалён")
        }
    }

    fun generateFastAiReply() {
        if (_isDraftingFastReply.value) return
        viewModelScope.launch {
            val currentSettings = settings.value
            val (provider, apiKey, model) = when {
                currentSettings.preferredProvider == AiProvider.GEMINI && currentSettings.geminiApiKey.isNotBlank() ->
                    Triple(AiProvider.GEMINI, currentSettings.geminiApiKey, currentSettings.geminiModel)

                currentSettings.preferredProvider == AiProvider.OPENAI && currentSettings.openAiApiKey.isNotBlank() ->
                    Triple(AiProvider.OPENAI, currentSettings.openAiApiKey, currentSettings.openAiModel)

                currentSettings.geminiApiKey.isNotBlank() ->
                    Triple(AiProvider.GEMINI, currentSettings.geminiApiKey, currentSettings.geminiModel)

                currentSettings.openAiApiKey.isNotBlank() || currentSettings.openAiBaseUrl != com.tgaiclient.data.prefs.AppSettings.DEFAULT_OPENAI_BASE_URL ->
                    Triple(AiProvider.OPENAI, currentSettings.openAiApiKey, currentSettings.openAiModel)

                else -> {
                    _uiNotice.tryEmit("Добавьте API-ключ Gemini или OpenAI в Настройках для быстрого AI-ответа")
                    return@launch
                }
            }

            val contextLimit = replyContextCount.value.coerceIn(5, 2000)
            val latestDesc = messageDao.getLatestMessages(chatId, contextLimit)
            if (latestDesc.isEmpty()) {
                _uiNotice.tryEmit("Сначала проиндексируйте хотя бы несколько сообщений этого чата")
                return@launch
            }

            val chronological = latestDesc.asReversed()
            val activePrompt = activeReplyPrompt.value
            val instructions = activePrompt?.instructions
                ?: "Напиши естественный, уместный ответ от моего лица на последние сообщения."
            val matchStyle = activePrompt?.matchMyStyle ?: true
            val promptFiles = activePrompt?.id?.let { replyPromptDao.getAttachmentsForPrompt(it) }.orEmpty()

            val fullPrompt = TranscriptFormatter.buildFastReplyPrompt(
                customInstructions = instructions,
                matchMyStyle = matchStyle,
                messagesChronological = chronological,
                replyToMessage = _replyToMessage.value,
                roughDraftNote = _draftText.value.takeIf { it.isNotBlank() },
                promptAttachments = promptFiles
            )

            _isDraftingFastReply.value = true
            try {
                val result = aiClient.analyze(
                    AiAnalysisRequest(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        openAiBaseUrl = currentSettings.openAiBaseUrl,
                        userPrompt = fullPrompt,
                        chatTitle = chat.value?.title ?: "Чат #$chatId",
                        messagesChronological = chronological,
                        attachGeminiMedia = false,
                        systemInstruction = TranscriptFormatter.buildFastReplySystemInstruction(),
                        useExplicitRoleLabels = true
                    )
                )
                val cleaned = result.responseText
                    .trim()
                    .removePrefix("\"")
                    .removeSuffix("\"")
                    .removePrefix("«")
                    .removeSuffix("»")
                    .trim()
                _draftText.value = cleaned
            } catch (e: Exception) {
                _uiNotice.tryEmit(e.message ?: "Ошибка генерации AI-ответа")
            } finally {
                _isDraftingFastReply.value = false
            }
        }
    }

    fun sendMessage(scheduleDelayMinutes: Int? = null) {
        val text = _draftText.value.trim()
        if (text.isEmpty() || _isSendingMessage.value) return
        val replyId = _replyToMessage.value?.id
        viewModelScope.launch {
            _isSendingMessage.value = true
            try {
                val scheduledEpochSec = tdLib.sendTextMessage(
                    chatId = chatId,
                    text = text,
                    replyToMessageId = replyId,
                    scheduleDelayMinutes = scheduleDelayMinutes
                )
                _draftText.value = ""
                _replyToMessage.value = null
                if (scheduledEpochSec != null && scheduleDelayMinutes != null) {
                    val timeLabel = TranscriptFormatter.formatTimeOnly(scheduledEpochSec)
                    _uiNotice.tryEmit("Запланировано на $timeLabel (через ${formatDelayLabel(scheduleDelayMinutes)})")
                    refreshScheduledMessages()
                }
            } catch (e: Exception) {
                _uiNotice.tryEmit(e.message ?: "Не удалось отправить сообщение")
            } finally {
                _isSendingMessage.value = false
            }
        }
    }

    fun refreshScheduledMessages() {
        viewModelScope.launch {
            _scheduledMessages.value = tdLib.getScheduledMessages(chatId)
        }
    }

    fun cancelScheduledMessage(messageId: Long) {
        viewModelScope.launch {
            try {
                tdLib.cancelScheduledMessage(chatId, messageId)
                _uiNotice.tryEmit("Отложенный ответ отменён")
                refreshScheduledMessages()
            } catch (e: Exception) {
                _uiNotice.tryEmit("Не удалось отменить: ${e.message}")
            }
        }
    }

    private fun formatDelayLabel(minutes: Int): String {
        return when {
            minutes < 60 -> "$minutes мин"
            minutes % 60 == 0 -> "${minutes / 60} ч"
            else -> "${minutes / 60} ч ${minutes % 60} мин"
        }
    }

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
        attachGeminiMedia: Boolean,
        selectedAttachmentIds: Set<Long> = emptySet()
    ) {
        viewModelScope.launch {
            _aiState.value = AiPanelState(isLoading = true)
            try {
                val safeLimit = messageLimit.coerceIn(1, 5000)
                val latestDesc = messageDao.getLatestMessages(chatId, safeLimit)
                val chronological = latestDesc.asReversed()
                val chatTitle = chat.value?.title ?: "Чат #$chatId"

                val selectedDocs = if (selectedAttachmentIds.isNotEmpty()) {
                    replyPromptDao.getAllAttachments().filter { it.id in selectedAttachmentIds }
                } else {
                    emptyList()
                }
                val docsBlock = TranscriptFormatter.formatAttachmentsContext(selectedDocs)
                val effectivePrompt = if (docsBlock.isNotEmpty()) {
                    "$prompt\n\n$docsBlock"
                } else {
                    prompt
                }

                val result = aiClient.analyze(
                    AiAnalysisRequest(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        openAiBaseUrl = openAiBaseUrl,
                        userPrompt = effectivePrompt,
                        chatTitle = chatTitle,
                        messagesChronological = chronological,
                        attachGeminiMedia = attachGeminiMedia && provider == AiProvider.GEMINI
                    )
                )
                _aiState.value = AiPanelState(
                    isLoading = false,
                    responseText = result.responseText,
                    attachedMediaCount = result.attachedMediaCount,
                    attachedDocsCount = selectedDocs.size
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

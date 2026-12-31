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
import com.tgaiclient.ai.AiClient
import com.tgaiclient.ai.PacingCalculator
import com.tgaiclient.ai.PacingSuggestion
import com.tgaiclient.ai.TacticalAiEngines
import com.tgaiclient.ai.TacticalVectorOption
import com.tgaiclient.ai.TranscriptFormatter
import com.tgaiclient.data.db.ChatEntity
import com.tgaiclient.data.db.ChatReplyPrefsEntity
import com.tgaiclient.data.db.ContactDossierEntity
import com.tgaiclient.data.db.FtsQuerySanitizer
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.db.PromptAttachmentEntity
import com.tgaiclient.data.db.ReplyPromptEntity
import com.tgaiclient.data.prefs.AiProvider
import com.tgaiclient.data.prefs.AppSettings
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
    val includedDossier: Boolean = false,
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
    private val dossierDao = app.database.contactDossierDao()
    private val tdLib = app.tdLibManager
    private val syncManager = app.syncManager
    val aiClient: AiClient = app.aiClient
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

    val dossier: StateFlow<ContactDossierEntity?> = dossierDao.observeDossier(chatId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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

    private val _triadOptions = MutableStateFlow<List<TacticalVectorOption>>(emptyList())
    val triadOptions: StateFlow<List<TacticalVectorOption>> = _triadOptions.asStateFlow()

    private val _isGeneratingTriad = MutableStateFlow(false)
    val isGeneratingTriad: StateFlow<Boolean> = _isGeneratingTriad.asStateFlow()

    private val _warGameState = MutableStateFlow(WarGameUiState())
    val warGameState: StateFlow<WarGameUiState> = _warGameState.asStateFlow()

    private val _dossierUiState = MutableStateFlow(DossierUiState())
    val dossierUiState: StateFlow<DossierUiState> = _dossierUiState.asStateFlow()

    private val _mediaIntelState = MutableStateFlow(MediaIntelUiState())
    val mediaIntelState: StateFlow<MediaIntelUiState> = _mediaIntelState.asStateFlow()

    private val _downloadingMediaIds = MutableStateFlow<Set<Long>>(emptySet())
    val downloadingMediaIds: StateFlow<Set<Long>> = _downloadingMediaIds.asStateFlow()

    // Extra temporary context from a decoded voice note / photo when replying
    private val _pendingMediaContextSummary = MutableStateFlow<String?>(null)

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

    val guardScheduledEnabled: StateFlow<Boolean> = chatReplyPrefs
        .map { it?.guardScheduledReplies ?: true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val pacingSuggestion: StateFlow<PacingSuggestion> = messages
        .map { descList ->
            val recentChrono = descList.take(80).asReversed()
            PacingCalculator.suggestLeveragePacing(recentChrono)
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            PacingCalculator.suggestLeveragePacing(emptyList())
        )

    val newMessagesSinceDossier: StateFlow<Int> = combine(
        messages,
        dossier
    ) { msgs, dos ->
        val lastId = dos?.lastAnalyzedMsgId ?: return@combine msgs.size
        msgs.count { it.id > lastId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    init {
        refreshScheduledMessages()
        // Restore any Guard-rescued draft if one was saved while this chat was closed
        viewModelScope.launch {
            val prefs = replyPromptDao.getChatReplyPrefs(chatId)
            val rescued = prefs?.rescuedDraftText
            if (!rescued.isNullOrBlank()) {
                if (_draftText.value.isBlank()) {
                    _draftText.value = rescued
                }
                replyPromptDao.upsertChatReplyPrefs(prefs.copy(rescuedDraftText = null))
                _uiNotice.tryEmit("Отложка была остановлена новым сообщением — черновик возвращён в поле ввода")
            }
        }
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
        viewModelScope.launch {
            tdLib.guardCancelledDrafts.collect { (cancelledChatId, rescuedText) ->
                if (cancelledChatId == chatId) {
                    if (_draftText.value.isBlank()) {
                        _draftText.value = rescuedText
                    }
                    replyPromptDao.getChatReplyPrefs(chatId)?.let {
                        replyPromptDao.upsertChatReplyPrefs(it.copy(rescuedDraftText = null))
                    }
                    _uiNotice.tryEmit("⏹ Собеседник написал раньше таймера — отложка отменена, черновик сохранён")
                    refreshScheduledMessages()
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateDraftText(text: String) {
        _draftText.value = text
    }

    fun setReplyToMessage(message: MessageEntity?) {
        _replyToMessage.value = message
        if (message == null) {
            _pendingMediaContextSummary.value = null
        }
    }

    fun prepareReplyWithMediaIntel(message: MessageEntity, intelReport: String) {
        _replyToMessage.value = message
        _pendingMediaContextSummary.value = intelReport.take(4_000)
        _uiNotice.tryEmit("Разбор медиа подключён к следующему AI-ответу ✨")
    }

    fun applyAiDraft(text: String) {
        _draftText.value = text.trim()
        _triadOptions.value = emptyList()
    }

    fun clearTriadOptions() {
        _triadOptions.value = emptyList()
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

    fun selectPromptForChat(prompt: ReplyPromptEntity) {
        viewModelScope.launch {
            val current = replyPromptDao.getChatReplyPrefs(chatId)
            replyPromptDao.upsertChatReplyPrefs(
                ChatReplyPrefsEntity(
                    chatId = chatId,
                    activePromptId = prompt.id,
                    contextMessageCount = prompt.defaultContextMessages,
                    guardScheduledReplies = current?.guardScheduledReplies ?: true,
                    rescuedDraftText = current?.rescuedDraftText
                )
            )
        }
    }

    fun updateReplyContextCount(count: Int) {
        val safeCount = count.coerceIn(5, 5000)
        viewModelScope.launch {
            val current = replyPromptDao.getChatReplyPrefs(chatId)
            replyPromptDao.upsertChatReplyPrefs(
                ChatReplyPrefsEntity(
                    chatId = chatId,
                    activePromptId = current?.activePromptId ?: activeReplyPrompt.value?.id,
                    contextMessageCount = safeCount,
                    guardScheduledReplies = current?.guardScheduledReplies ?: true,
                    rescuedDraftText = current?.rescuedDraftText
                )
            )
        }
    }

    fun setGuardScheduledReplies(enabled: Boolean) {
        viewModelScope.launch {
            val current = replyPromptDao.getChatReplyPrefs(chatId)
            replyPromptDao.upsertChatReplyPrefs(
                ChatReplyPrefsEntity(
                    chatId = chatId,
                    activePromptId = current?.activePromptId ?: activeReplyPrompt.value?.id,
                    contextMessageCount = current?.contextMessageCount ?: replyContextCount.value,
                    guardScheduledReplies = enabled,
                    rescuedDraftText = current?.rescuedDraftText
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
                    defaultContextMessages = defaultContextMessages.coerceIn(5, 5000),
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
            val current = replyPromptDao.getChatReplyPrefs(chatId)
            replyPromptDao.upsertChatReplyPrefs(
                ChatReplyPrefsEntity(
                    chatId = chatId,
                    activePromptId = targetId,
                    contextMessageCount = defaultContextMessages.coerceIn(5, 5000),
                    guardScheduledReplies = current?.guardScheduledReplies ?: true,
                    rescuedDraftText = current?.rescuedDraftText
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

    private fun resolveActiveAiCredentials(preferMultimodalGemini: Boolean = false): Triple<AiProvider, String, String>? {
        val s = settings.value
        if (preferMultimodalGemini && s.geminiApiKey.isNotBlank()) {
            return Triple(AiProvider.GEMINI, s.geminiApiKey, s.geminiModel)
        }
        return when {
            s.preferredProvider == AiProvider.GEMINI && s.geminiApiKey.isNotBlank() ->
                Triple(AiProvider.GEMINI, s.geminiApiKey, s.geminiModel)

            s.preferredProvider == AiProvider.OPENAI && s.openAiApiKey.isNotBlank() ->
                Triple(AiProvider.OPENAI, s.openAiApiKey, s.openAiModel)

            s.geminiApiKey.isNotBlank() ->
                Triple(AiProvider.GEMINI, s.geminiApiKey, s.geminiModel)

            s.openAiApiKey.isNotBlank() || s.openAiBaseUrl != AppSettings.DEFAULT_OPENAI_BASE_URL ->
                Triple(AiProvider.OPENAI, s.openAiApiKey, s.openAiModel)

            else -> null
        }
    }

    fun generateFastAiReply() {
        if (_isDraftingFastReply.value) return
        viewModelScope.launch {
            val (provider, apiKey, model) = resolveActiveAiCredentials() ?: run {
                _uiNotice.tryEmit("Добавьте API-ключ Gemini или OpenAI в Настройках")
                return@launch
            }

            val contextLimit = replyContextCount.value.coerceIn(5, 5000)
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
            val activeDossier = dossier.value?.takeIf { it.autoIncludeInContext }?.markdownContent

            val combinedDirection = buildList {
                _pendingMediaContextSummary.value?.let {
                    add("Стелс-разбор медиасообщения собеседника:\n$it")
                }
                _draftText.value.takeIf { it.isNotBlank() }?.let { add(it) }
            }.joinToString("\n\n").takeIf { it.isNotBlank() }

            val fullPrompt = TranscriptFormatter.buildFastReplyPrompt(
                customInstructions = instructions,
                matchMyStyle = matchStyle,
                messagesChronological = chronological,
                replyToMessage = _replyToMessage.value,
                roughDraftNote = combinedDirection,
                promptAttachments = promptFiles,
                dossierMarkdown = activeDossier
            )

            _isDraftingFastReply.value = true
            try {
                val result = aiClient.analyze(
                    AiAnalysisRequest(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        openAiBaseUrl = settings.value.openAiBaseUrl,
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
                    .removeSurrounding("\"")
                    .removeSurrounding("«", "»")
                    .trim()
                _draftText.value = cleaned
                _pendingMediaContextSummary.value = null
            } catch (e: Exception) {
                _uiNotice.tryEmit(e.message ?: "Ошибка генерации AI-ответа")
            } finally {
                _isDraftingFastReply.value = false
            }
        }
    }

    fun generateTacticalTriad() {
        if (_isGeneratingTriad.value) return
        viewModelScope.launch {
            val (provider, apiKey, model) = resolveActiveAiCredentials() ?: run {
                _uiNotice.tryEmit("Добавьте API-ключ Gemini или OpenAI в Настройках")
                return@launch
            }
            val contextLimit = replyContextCount.value.coerceIn(5, 5000)
            val latestDesc = messageDao.getLatestMessages(chatId, contextLimit)
            if (latestDesc.isEmpty()) {
                _uiNotice.tryEmit("Сначала проиндексируйте чат")
                return@launch
            }
            val chronological = latestDesc.asReversed()
            val activePrompt = activeReplyPrompt.value
            val instructions = activePrompt?.instructions
                ?: "Удерживай сильную позицию, уважай границы и отвечай естественно."
            val matchStyle = activePrompt?.matchMyStyle ?: true
            val promptFiles = activePrompt?.id?.let { replyPromptDao.getAttachmentsForPrompt(it) }.orEmpty()
            val activeDossier = dossier.value?.takeIf { it.autoIncludeInContext }?.markdownContent

            val triadPrompt = TacticalAiEngines.buildTacticalTriadPrompt(
                customInstructions = instructions,
                matchMyStyle = matchStyle,
                messagesChronological = chronological,
                replyToMessage = _replyToMessage.value,
                roughDirection = _draftText.value.takeIf { it.isNotBlank() },
                promptAttachments = promptFiles,
                dossierMarkdown = activeDossier
            )

            _isGeneratingTriad.value = true
            try {
                val res = aiClient.analyze(
                    AiAnalysisRequest(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        openAiBaseUrl = settings.value.openAiBaseUrl,
                        userPrompt = triadPrompt,
                        chatTitle = chat.value?.title ?: "Чат #$chatId",
                        messagesChronological = chronological,
                        systemInstruction = TacticalAiEngines.buildTacticalTriadSystemInstruction(),
                        useExplicitRoleLabels = true
                    )
                )
                _triadOptions.value = TacticalAiEngines.parseTacticalTriadResponse(res.responseText)
            } catch (e: Exception) {
                _uiNotice.tryEmit(e.message ?: "Ошибка генерации 3 векторов")
            } finally {
                _isGeneratingTriad.value = false
            }
        }
    }

    fun runWarGame() {
        val currentDraft = _draftText.value.trim()
        if (currentDraft.isEmpty()) {
            _uiNotice.tryEmit("Сначала введите или сгенерируйте черновик для спарринга")
            return
        }
        viewModelScope.launch {
            val (provider, apiKey, model) = resolveActiveAiCredentials() ?: run {
                _uiNotice.tryEmit("Добавьте API-ключ Gemini или OpenAI в Настройках")
                return@launch
            }
            val chronological = messageDao.getLatestMessages(chatId, replyContextCount.value.coerceIn(20, 500)).asReversed()
            if (chronological.isEmpty()) {
                _uiNotice.tryEmit("Сначала проиндексируйте чат, чтобы AI знал стиль собеседника")
                return@launch
            }
            val activePrompt = activeReplyPrompt.value
            val promptFiles = activePrompt?.id?.let { replyPromptDao.getAttachmentsForPrompt(it) }.orEmpty()
            val activeDossier = dossier.value?.markdownContent

            _warGameState.value = WarGameUiState(isRunning = true, testedDraft = currentDraft)
            try {
                val prompt = TacticalAiEngines.buildWarGamePrompt(
                    draftToTest = currentDraft,
                    customPromptInstructions = activePrompt?.instructions,
                    promptAttachments = promptFiles,
                    dossierMarkdown = activeDossier
                )
                val res = aiClient.analyze(
                    AiAnalysisRequest(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        openAiBaseUrl = settings.value.openAiBaseUrl,
                        userPrompt = prompt,
                        chatTitle = chat.value?.title ?: "Чат #$chatId",
                        messagesChronological = chronological,
                        systemInstruction = TacticalAiEngines.buildWarGameSystemInstruction(),
                        useExplicitRoleLabels = true
                    )
                )
                val parsed = TacticalAiEngines.parseWarGameResponse(res.responseText, currentDraft)
                _warGameState.value = WarGameUiState(
                    isRunning = false,
                    testedDraft = currentDraft,
                    result = parsed
                )
            } catch (e: Exception) {
                _warGameState.value = WarGameUiState(
                    isRunning = false,
                    testedDraft = currentDraft,
                    error = e.message ?: "Ошибка симуляции спарринга"
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Contact Dossier & Contradiction Radar
    // -------------------------------------------------------------------------

    fun generateDossierFromScratch(maxMessages: Int) {
        viewModelScope.launch {
            val (provider, apiKey, model) = resolveActiveAiCredentials() ?: run {
                _dossierUiState.value = _dossierUiState.value.copy(error = "Добавьте API-ключ AI в Настройках")
                return@launch
            }
            val chronological = if (maxMessages <= 0) {
                messageDao.getAllMessagesAsc(chatId)
            } else {
                messageDao.getLatestMessages(chatId, maxMessages).asReversed()
            }
            if (chronological.isEmpty()) {
                _dossierUiState.value = _dossierUiState.value.copy(error = "Чат пуст — сначала выполните индексацию")
                return@launch
            }
            val title = chat.value?.title ?: "Собеседник"
            _dossierUiState.value = _dossierUiState.value.copy(isGenerating = true, error = null)
            try {
                val res = aiClient.analyze(
                    AiAnalysisRequest(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        openAiBaseUrl = settings.value.openAiBaseUrl,
                        userPrompt = TacticalAiEngines.buildInitialDossierPrompt(title),
                        chatTitle = title,
                        messagesChronological = chronological,
                        useExplicitRoleLabels = true
                    )
                )
                val maxId = chronological.maxOfOrNull { it.id }
                val prevAuto = dossier.value?.autoIncludeInContext ?: true
                dossierDao.upsertDossier(
                    ContactDossierEntity(
                        chatId = chatId,
                        markdownContent = res.responseText,
                        lastAnalyzedMsgId = maxId,
                        autoIncludeInContext = prevAuto,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                _dossierUiState.value = _dossierUiState.value.copy(isGenerating = false)
            } catch (e: Exception) {
                _dossierUiState.value = _dossierUiState.value.copy(
                    isGenerating = false,
                    error = e.message ?: "Ошибка генерации досье"
                )
            }
        }
    }

    fun updateDossierIncrementally() {
        val current = dossier.value ?: return
        val lastId = current.lastAnalyzedMsgId ?: 0L
        viewModelScope.launch {
            val (provider, apiKey, model) = resolveActiveAiCredentials() ?: run {
                _dossierUiState.value = _dossierUiState.value.copy(error = "Добавьте API-ключ AI в Настройках")
                return@launch
            }
            val newer = messageDao.getMessagesNewerThan(chatId, lastId)
            if (newer.isEmpty()) {
                _uiNotice.tryEmit("Нет новых сообщений для обновления досье")
                return@launch
            }
            val title = chat.value?.title ?: "Собеседник"
            _dossierUiState.value = _dossierUiState.value.copy(isGenerating = true, error = null)
            try {
                val res = aiClient.analyze(
                    AiAnalysisRequest(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        openAiBaseUrl = settings.value.openAiBaseUrl,
                        userPrompt = TacticalAiEngines.buildIncrementalDossierPrompt(title, current.markdownContent),
                        chatTitle = title,
                        messagesChronological = newer,
                        useExplicitRoleLabels = true
                    )
                )
                val maxId = newer.maxOfOrNull { it.id } ?: current.lastAnalyzedMsgId
                dossierDao.upsertDossier(
                    current.copy(
                        markdownContent = res.responseText,
                        lastAnalyzedMsgId = maxId,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                _dossierUiState.value = _dossierUiState.value.copy(isGenerating = false)
            } catch (e: Exception) {
                _dossierUiState.value = _dossierUiState.value.copy(
                    isGenerating = false,
                    error = e.message ?: "Ошибка обновления досье"
                )
            }
        }
    }

    fun runContradictionRadar() {
        viewModelScope.launch {
            val (provider, apiKey, model) = resolveActiveAiCredentials() ?: run {
                _dossierUiState.value = _dossierUiState.value.copy(error = "Добавьте API-ключ AI в Настройках")
                return@launch
            }
            val chronological = messageDao.getLatestMessages(chatId, 200).asReversed()
            if (chronological.isEmpty()) {
                _dossierUiState.value = _dossierUiState.value.copy(error = "Сначала проиндексируйте чат")
                return@launch
            }
            val title = chat.value?.title ?: "Собеседник"
            _dossierUiState.value = _dossierUiState.value.copy(isRunningRadar = true, error = null)
            try {
                val res = aiClient.analyze(
                    AiAnalysisRequest(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        openAiBaseUrl = settings.value.openAiBaseUrl,
                        userPrompt = TacticalAiEngines.buildContradictionRadarPrompt(title, dossier.value?.markdownContent),
                        chatTitle = title,
                        messagesChronological = chronological,
                        useExplicitRoleLabels = true
                    )
                )
                _dossierUiState.value = _dossierUiState.value.copy(
                    isRunningRadar = false,
                    radarReport = res.responseText
                )
            } catch (e: Exception) {
                _dossierUiState.value = _dossierUiState.value.copy(
                    isRunningRadar = false,
                    error = e.message ?: "Ошибка радара противоречий"
                )
            }
        }
    }

    fun saveDossierManual(markdown: String) {
        viewModelScope.launch {
            val existing = dossier.value
            dossierDao.upsertDossier(
                ContactDossierEntity(
                    chatId = chatId,
                    markdownContent = markdown.trim(),
                    lastAnalyzedMsgId = existing?.lastAnalyzedMsgId ?: messageDao.getMaxMessageId(chatId),
                    autoIncludeInContext = existing?.autoIncludeInContext ?: true,
                    updatedAt = System.currentTimeMillis()
                )
            )
            _uiNotice.tryEmit("Досье сохранено")
        }
    }

    fun toggleDossierAutoInclude(enabled: Boolean) {
        val current = dossier.value ?: return
        viewModelScope.launch {
            dossierDao.upsertDossier(current.copy(autoIncludeInContext = enabled))
        }
    }

    // -------------------------------------------------------------------------
    // On-Demand Single Media Download & Stealth Voice/Photo Intelligence
    // -------------------------------------------------------------------------

    fun downloadSingleMedia(messageId: Long) {
        if (messageId in _downloadingMediaIds.value) return
        viewModelScope.launch {
            _downloadingMediaIds.value = _downloadingMediaIds.value + messageId
            try {
                tdLib.downloadSingleMessageMedia(chatId, messageId)
                _uiNotice.tryEmit("Медиафайл скачан локально")
            } catch (e: Exception) {
                _uiNotice.tryEmit(e.message ?: "Не удалось скачать медиафайл")
            } finally {
                _downloadingMediaIds.value = _downloadingMediaIds.value - messageId
            }
        }
    }

    fun analyzeSingleMessageMedia(message: MessageEntity) {
        viewModelScope.launch {
            val isAudioOrVideo = message.mediaType in setOf("voice", "audio", "video_note", "video")
            val (provider, apiKey, model) = resolveActiveAiCredentials(
                preferMultimodalGemini = isAudioOrVideo
            ) ?: run {
                _mediaIntelState.value = MediaIntelUiState(
                    isLoading = false,
                    targetMessage = message,
                    error = "Добавьте API-ключ Google Gemini в Настройках для стелс-разбора голосовых и фото."
                )
                return@launch
            }

            _mediaIntelState.value = MediaIntelUiState(isLoading = true, targetMessage = message)
            _downloadingMediaIds.value = _downloadingMediaIds.value + message.id
            try {
                val localPath = tdLib.downloadSingleMessageMedia(chatId, message.id)
                val recentContext = messageDao.getLatestMessages(chatId, 25).asReversed()
                val report = aiClient.analyzeSingleMediaFile(
                    provider = provider,
                    apiKey = apiKey,
                    model = model,
                    openAiBaseUrl = settings.value.openAiBaseUrl,
                    chatTitle = chat.value?.title ?: "Чат #$chatId",
                    targetMessage = message,
                    mediaFile = File(localPath),
                    recentContext = recentContext
                )
                _mediaIntelState.value = MediaIntelUiState(
                    isLoading = false,
                    targetMessage = message,
                    reportMarkdown = report
                )
            } catch (e: Exception) {
                _mediaIntelState.value = MediaIntelUiState(
                    isLoading = false,
                    targetMessage = message,
                    error = e.message ?: "Ошибка разбора медиафайла"
                )
            } finally {
                _downloadingMediaIds.value = _downloadingMediaIds.value - message.id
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
                _pendingMediaContextSummary.value = null
                _triadOptions.value = emptyList()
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

    /**
     * Runs AI Analysis on up to ALL indexed messages (0 = no cap, loads entire chat history from Room).
     */
    fun runAiAnalysis(
        provider: AiProvider,
        apiKey: String,
        model: String,
        openAiBaseUrl: String,
        messageLimit: Int,
        prompt: String,
        attachGeminiMedia: Boolean,
        selectedAttachmentIds: Set<Long> = emptySet(),
        includeDossier: Boolean = false
    ) {
        viewModelScope.launch {
            _aiState.value = AiPanelState(isLoading = true)
            try {
                val chronological = if (messageLimit <= 0) {
                    messageDao.getAllMessagesAsc(chatId)
                } else {
                    messageDao.getLatestMessages(chatId, messageLimit).asReversed()
                }
                val chatTitle = chat.value?.title ?: "Чат #$chatId"

                val selectedDocs = if (selectedAttachmentIds.isNotEmpty()) {
                    replyPromptDao.getAllAttachments().filter { it.id in selectedAttachmentIds }
                } else {
                    emptyList()
                }
                val docsBlock = TranscriptFormatter.formatAttachmentsContext(selectedDocs)
                val dossierBlock = if (includeDossier) {
                    dossier.value?.markdownContent?.takeIf { it.isNotBlank() }?.let {
                        "=== ДОСЬЕ НА СОБЕСЕДНИКА ===\n$it\n=== КОНЕЦ ДОСЬЕ ==="
                    }.orEmpty()
                } else {
                    ""
                }

                val effectivePrompt = listOf(prompt, dossierBlock, docsBlock)
                    .filter { it.isNotBlank() }
                    .joinToString("\n\n")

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
                    attachedDocsCount = selectedDocs.size,
                    includedDossier = dossierBlock.isNotEmpty()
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
        val allowed = setOf("jpg", "jpeg", "png", "webp", "ogg", "oga", "opus", "mp3")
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

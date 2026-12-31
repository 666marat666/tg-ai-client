package com.tgaiclient.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.ScheduleSend
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileDownloadDone
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tgaiclient.ai.PacingSuggestion
import com.tgaiclient.ai.TacticalVectorOption
import com.tgaiclient.ai.TranscriptFormatter
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.db.PromptAttachmentEntity
import com.tgaiclient.data.db.ReplyPromptEntity
import com.tgaiclient.export.ChatExporter
import com.tgaiclient.export.ExportFormat
import com.tgaiclient.tdlib.ScheduledMessageItem
import com.tgaiclient.ui.theme.AccentBlue
import com.tgaiclient.ui.theme.AccentPurple
import com.tgaiclient.ui.theme.BgDark
import com.tgaiclient.ui.theme.IncomingBubble
import com.tgaiclient.ui.theme.OutgoingBubble
import com.tgaiclient.ui.theme.StealthGreen
import com.tgaiclient.ui.theme.SurfaceDark
import com.tgaiclient.ui.theme.SurfaceVariantDark
import com.tgaiclient.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val chat by viewModel.chat.collectAsState()
    val messages by viewModel.messages.collectAsState()
    val indexedCount by viewModel.indexedCount.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val syncProgress by viewModel.syncProgress.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val aiState by viewModel.aiState.collectAsState()
    val draftText by viewModel.draftText.collectAsState()
    val replyToMessage by viewModel.replyToMessage.collectAsState()
    val isSendingMessage by viewModel.isSendingMessage.collectAsState()
    val isDraftingFastReply by viewModel.isDraftingFastReply.collectAsState()
    val triadOptions by viewModel.triadOptions.collectAsState()
    val isGeneratingTriad by viewModel.isGeneratingTriad.collectAsState()
    val warGameState by viewModel.warGameState.collectAsState()
    val dossier by viewModel.dossier.collectAsState()
    val dossierUiState by viewModel.dossierUiState.collectAsState()
    val newMessagesSinceDossier by viewModel.newMessagesSinceDossier.collectAsState()
    val mediaIntelState by viewModel.mediaIntelState.collectAsState()
    val downloadingMediaIds by viewModel.downloadingMediaIds.collectAsState()
    val replyPrompts by viewModel.replyPrompts.collectAsState()
    val attachmentsByPrompt by viewModel.attachmentsByPrompt.collectAsState()
    val activeReplyPrompt by viewModel.activeReplyPrompt.collectAsState()
    val replyContextCount by viewModel.replyContextCount.collectAsState()
    val scheduledMessages by viewModel.scheduledMessages.collectAsState()
    val guardScheduledEnabled by viewModel.guardScheduledEnabled.collectAsState()
    val pacingSuggestion by viewModel.pacingSuggestion.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.uiNotice.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    var showSyncSheet by rememberSaveable { mutableStateOf(false) }
    var showAiSheet by rememberSaveable { mutableStateOf(false) }
    var showPromptsSheet by rememberSaveable { mutableStateOf(false) }
    var showDossierSheet by rememberSaveable { mutableStateOf(false) }
    var showWarGameSheet by rememberSaveable { mutableStateOf(false) }
    var showMediaIntelSheet by rememberSaveable { mutableStateOf(false) }
    var showExportMenu by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional notification permission */ }

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val isSyncingThisChat = syncProgress.isRunning && syncProgress.chatId == viewModel.chatId

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = chat?.title ?: "Чат #${viewModel.chatId}",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Невидимка · $indexedCount сообщ." +
                                if (dossier != null) " · Досье ✓" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = StealthGreen
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BgDark),
                actions = {
                    IconButton(onClick = {
                        showSearchBar = !showSearchBar
                        if (!showSearchBar) viewModel.updateSearchQuery("")
                    }) {
                        Icon(Icons.Default.Search, contentDescription = "Поиск FTS")
                    }
                    IconButton(onClick = { showDossierSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.Psychology,
                            contentDescription = "Досье собеседника",
                            tint = if (dossier != null) StealthGreen else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { showSyncSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = "Индексация",
                            tint = if (isSyncingThisChat) AccentBlue else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { showAiSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = "AI-анализ",
                            tint = AccentPurple
                        )
                    }
                    Box {
                        IconButton(onClick = { showExportMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Экспорт")
                        }
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Экспорт в .TXT") },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportChat(
                                        format = ExportFormat.TXT,
                                        onReady = { intent -> context.startActivity(intent) },
                                        onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
                                    )
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Экспорт в .JSON") },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportChat(
                                        format = ExportFormat.JSON,
                                        onReady = { intent -> context.startActivity(intent) },
                                        onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
                                    )
                                }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            MessageComposerBar(
                draftText = draftText,
                replyToMessage = replyToMessage,
                isSending = isSendingMessage,
                isDraftingFastReply = isDraftingFastReply,
                isGeneratingTriad = isGeneratingTriad,
                triadOptions = triadOptions,
                replyPrompts = replyPrompts,
                attachmentsByPrompt = attachmentsByPrompt,
                activePrompt = activeReplyPrompt,
                contextCount = replyContextCount,
                scheduledMessages = scheduledMessages,
                guardScheduledEnabled = guardScheduledEnabled,
                pacingSuggestion = pacingSuggestion,
                onDraftChanged = { viewModel.updateDraftText(it) },
                onCancelReply = { viewModel.setReplyToMessage(null) },
                onSelectPrompt = { viewModel.selectPromptForChat(it) },
                onChangeContextCount = { viewModel.updateReplyContextCount(it) },
                onOpenManagePrompts = { showPromptsSheet = true },
                onGenerateFastReply = { viewModel.generateFastAiReply() },
                onGenerateTriad = { viewModel.generateTacticalTriad() },
                onSelectTriadOption = { viewModel.applyAiDraft(it.replyText) },
                onDismissTriad = { viewModel.clearTriadOptions() },
                onRunWarGame = {
                    viewModel.runWarGame()
                    showWarGameSheet = true
                },
                onToggleGuardScheduled = { viewModel.setGuardScheduledReplies(it) },
                onSendNow = { viewModel.sendMessage(scheduleDelayMinutes = null) },
                onScheduleSend = { delayMinutes -> viewModel.sendMessage(scheduleDelayMinutes = delayMinutes) },
                onCancelScheduled = { msgId -> viewModel.cancelScheduledMessage(msgId) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (showSearchBar) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.updateSearchQuery(it) },
                    placeholder = { Text("Полнотекстовый поиск (FTS)...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Очистить")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            if (isSyncingThisChat) {
                Surface(
                    color = SurfaceVariantDark,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = syncProgress.statusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = AccentBlue,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.stopSync() },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription = "Остановить",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        if (syncProgress.targetLimit > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (syncProgress.processedMessages.toFloat() / syncProgress.targetLimit)
                                        .coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            if (messages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                "По запросу «$searchQuery» ничего не найдено"
                            } else {
                                "Чат ещё не проиндексирован"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (searchQuery.isBlank()) {
                            Text(
                                text = "Сообщения не загружаются автоматически, чтобы сохранить полную приватность. Запустите индексацию вручную — собеседник не увидит статус «прочитано».",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            Button(onClick = { showSyncSheet = true }) {
                                Icon(Icons.Default.CloudDownload, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Индексировать чат")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    reverseLayout = true,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        MessageBubble(
                            message = msg,
                            isDownloadingMedia = msg.id in downloadingMediaIds,
                            onReply = { viewModel.setReplyToMessage(msg) },
                            onDownloadSingleMedia = { viewModel.downloadSingleMedia(msg.id) },
                            onAnalyzeSingleMedia = {
                                showMediaIntelSheet = true
                                viewModel.analyzeSingleMessageMedia(msg)
                            },
                            onOpenMedia = { path ->
                                val openIntent = ChatExporter.createOpenMediaIntent(context, path)
                                if (openIntent != null) {
                                    try {
                                        context.startActivity(openIntent)
                                    } catch (_: Throwable) {
                                        Toast.makeText(
                                            context,
                                            "Нет приложения для открытия файла",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                } else {
                                    Toast.makeText(context, "Файл не найден", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showSyncSheet) {
        SyncBottomSheet(
            chatId = viewModel.chatId,
            indexedCount = indexedCount,
            syncProgress = syncProgress,
            onDismiss = { showSyncSheet = false },
            onStartSync = { limit, downloadMedia, incrementalOnly ->
                ensureNotificationPermission()
                viewModel.startSync(limit, downloadMedia, incrementalOnly)
            },
            onStopSync = { viewModel.stopSync() }
        )
    }

    if (showAiSheet) {
        AiAnalysisBottomSheet(
            settings = settings,
            aiClient = viewModel.aiClient,
            indexedCount = indexedCount,
            attachableMediaCount = viewModel.countAttachableGeminiMedia(),
            hasDossier = dossier != null,
            prompts = replyPrompts,
            attachmentsByPrompt = attachmentsByPrompt,
            activePromptId = activeReplyPrompt?.id,
            aiState = aiState,
            onDismiss = { showAiSheet = false },
            onUseAsDraft = { draft -> viewModel.applyAiDraft(draft) },
            onAnalyze = { provider, apiKey, model, baseUrl, limit, prompt, attachMedia, selectedDocIds, includeDossier ->
                viewModel.runAiAnalysis(
                    provider = provider,
                    apiKey = apiKey,
                    model = model,
                    openAiBaseUrl = baseUrl,
                    messageLimit = limit,
                    prompt = prompt,
                    attachGeminiMedia = attachMedia,
                    selectedAttachmentIds = selectedDocIds,
                    includeDossier = includeDossier
                )
            }
        )
    }

    if (showPromptsSheet) {
        ReplyPromptsBottomSheet(
            prompts = replyPrompts,
            attachmentsByPrompt = attachmentsByPrompt,
            activePromptId = activeReplyPrompt?.id,
            onDismiss = { showPromptsSheet = false },
            onSelectPrompt = { viewModel.selectPromptForChat(it) },
            onSavePrompt = { existingId, name, instructions, defaultContext, matchStyle, longTitle, longBody ->
                viewModel.saveReplyPrompt(
                    existingId = existingId,
                    name = name,
                    instructions = instructions,
                    defaultContextMessages = defaultContext,
                    matchMyStyle = matchStyle,
                    initialLongTextTitle = longTitle,
                    initialLongTextBody = longBody
                )
            },
            onDeletePrompt = { viewModel.deleteReplyPrompt(it) },
            onAttachDocumentFile = { promptId, uri -> viewModel.attachDocumentToPrompt(promptId, uri) },
            onAttachProlongedText = { promptId, title, body ->
                viewModel.attachProlongedTextToPrompt(promptId, title, body)
            },
            onDeleteAttachment = { viewModel.deleteAttachment(it) }
        )
    }

    if (showDossierSheet) {
        ContactDossierBottomSheet(
            chatTitle = chat?.title ?: "Чат #${viewModel.chatId}",
            indexedCount = indexedCount,
            newMessagesSinceDossier = newMessagesSinceDossier,
            dossier = dossier,
            uiState = dossierUiState,
            onDismiss = { showDossierSheet = false },
            onGenerateInitial = { limit -> viewModel.generateDossierFromScratch(limit) },
            onUpdateIncremental = { viewModel.updateDossierIncrementally() },
            onRunRadar = { viewModel.runContradictionRadar() },
            onSaveManual = { markdown -> viewModel.saveDossierManual(markdown) },
            onToggleAutoInclude = { enabled -> viewModel.toggleDossierAutoInclude(enabled) }
        )
    }

    if (showWarGameSheet) {
        WarGameBottomSheet(
            state = warGameState,
            onDismiss = { showWarGameSheet = false },
            onReplaceDraft = { stronger -> viewModel.applyAiDraft(stronger) }
        )
    }

    if (showMediaIntelSheet) {
        MediaIntelBottomSheet(
            state = mediaIntelState,
            onDismiss = { showMediaIntelSheet = false },
            onReplyToAnalyzedMessage = { msg, report ->
                viewModel.prepareReplyWithMediaIntel(msg, report)
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageComposerBar(
    draftText: String,
    replyToMessage: MessageEntity?,
    isSending: Boolean,
    isDraftingFastReply: Boolean,
    isGeneratingTriad: Boolean,
    triadOptions: List<TacticalVectorOption>,
    replyPrompts: List<ReplyPromptEntity>,
    attachmentsByPrompt: Map<Long, List<PromptAttachmentEntity>>,
    activePrompt: ReplyPromptEntity?,
    contextCount: Int,
    scheduledMessages: List<ScheduledMessageItem>,
    guardScheduledEnabled: Boolean,
    pacingSuggestion: PacingSuggestion,
    onDraftChanged: (String) -> Unit,
    onCancelReply: () -> Unit,
    onSelectPrompt: (ReplyPromptEntity) -> Unit,
    onChangeContextCount: (Int) -> Unit,
    onOpenManagePrompts: () -> Unit,
    onGenerateFastReply: () -> Unit,
    onGenerateTriad: () -> Unit,
    onSelectTriadOption: (TacticalVectorOption) -> Unit,
    onDismissTriad: () -> Unit,
    onRunWarGame: () -> Unit,
    onToggleGuardScheduled: (Boolean) -> Unit,
    onSendNow: () -> Unit,
    onScheduleSend: (Int) -> Unit,
    onCancelScheduled: (Long) -> Unit
) {
    var showScheduleMenu by rememberSaveable { mutableStateOf(false) }
    var showCustomDelayDialog by rememberSaveable { mutableStateOf(false) }
    var customMinutesInput by rememberSaveable { mutableStateOf("15") }
    var showContextMenu by rememberSaveable { mutableStateOf(false) }
    var expandScheduled by rememberSaveable { mutableStateOf(false) }

    Surface(
        color = SurfaceDark,
        tonalElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Scheduled replies strip (if any queued on Telegram servers)
            if (scheduledMessages.isNotEmpty()) {
                Surface(
                    color = SurfaceVariantDark,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandScheduled = !expandScheduled },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = AccentBlue,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Отложенных: ${scheduledMessages.size}" +
                                        (if (guardScheduledEnabled) " · Guard ✓" else "") +
                                        if (expandScheduled) " (скрыть)" else " (показать)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AccentBlue
                                )
                            }
                        }
                        if (expandScheduled) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                scheduledMessages.forEach { item ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = TranscriptFormatter.formatTimeOnly(item.sendDateEpochSec),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = StealthGreen,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = item.text,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { onCancelScheduled(item.id) },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Отменить отправку",
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Tactical Triad (3 Vectors) Strip when generated
            if (triadOptions.isNotEmpty()) {
                Surface(
                    color = SurfaceVariantDark,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Выберите тактический вектор (тап → в поле ввода):",
                                style = MaterialTheme.typography.labelMedium,
                                color = AccentPurple
                            )
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Скрыть",
                                tint = TextSecondary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable(onClick = onDismissTriad)
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(triadOptions) { option ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .width(240.dp)
                                        .clickable { onSelectTriadOption(option) }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${option.emoji} ${option.title}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = StealthGreen,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = option.replyText,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Fast AI Reply Prompt Switcher Row
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item(key = "context_count") {
                    Box {
                        Surface(
                            color = SurfaceVariantDark,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.clickable { showContextMenu = true }
                        ) {
                            Text(
                                text = "X=$contextCount",
                                style = MaterialTheme.typography.labelMedium,
                                color = AccentBlue,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showContextMenu,
                            onDismissRequest = { showContextMenu = false }
                        ) {
                            listOf(10, 20, 50, 100, 200, 500, 1000).forEach { count ->
                                DropdownMenuItem(
                                    text = { Text("Последние $count сообщений") },
                                    onClick = {
                                        showContextMenu = false
                                        onChangeContextCount(count)
                                    }
                                )
                            }
                        }
                    }
                }

                items(replyPrompts, key = { it.id }) { prompt ->
                    val isSelected = prompt.id == activePrompt?.id
                    val fileCount = attachmentsByPrompt[prompt.id]?.size ?: 0
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectPrompt(prompt) },
                        label = {
                            Text(
                                text = if (fileCount > 0) "${prompt.name} · $fileCount ф." else prompt.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }

                item(key = "manage_prompts") {
                    FilterChip(
                        selected = false,
                        onClick = onOpenManagePrompts,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Промпты") }
                    )
                }
            }

            if (replyToMessage != null) {
                Surface(
                    color = SurfaceVariantDark,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Reply,
                            contentDescription = null,
                            tint = AccentBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            val sender = if (replyToMessage.isOutgoing) "Я" else replyToMessage.senderName
                            Text(
                                text = "Ответ для $sender",
                                style = MaterialTheme.typography.labelMedium,
                                color = AccentBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val preview = replyToMessage.text.ifBlank {
                                replyToMessage.mediaType?.let { "[media: $it]" } ?: "Сообщение #${replyToMessage.id}"
                            }
                            Text(
                                text = preview,
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onCancelReply,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Отменить ответ",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // ✨ Fast AI Draft Button (tap = 1 draft, long-press = War-Game if draft exists)
                Surface(
                    color = SurfaceVariantDark,
                    shape = CircleShape,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .combinedClickable(
                            enabled = !isDraftingFastReply && !isSending,
                            onClick = onGenerateFastReply,
                            onLongClick = {
                                if (draftText.isNotBlank()) onRunWarGame() else onGenerateTriad()
                            }
                        )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isDraftingFastReply) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = AccentPurple
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "Быстрый AI-ответ",
                                tint = AccentPurple,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // 3x Tactical Triad Button
                Surface(
                    color = SurfaceVariantDark,
                    shape = CircleShape,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = !isGeneratingTriad && !isSending,
                            onClick = onGenerateTriad
                        )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isGeneratingTriad) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = StealthGreen
                            )
                        } else {
                            Text(
                                text = "3x",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = StealthGreen
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = draftText,
                    onValueChange = onDraftChanged,
                    placeholder = {
                        Text(
                            text = activePrompt?.let { "Направление для ✨/3x или ответ (${it.name})..." }
                                ?: "Направление для ✨/3x или ответ...",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    maxLines = 5,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f)
                )

                // Shadow War-Game Sparring button (visible when draft is typed)
                if (draftText.isNotBlank()) {
                    IconButton(
                        onClick = onRunWarGame,
                        enabled = !isSending,
                        modifier = Modifier
                            .padding(bottom = 4.dp)
                            .size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = "Спарринг черновика (War-Game)",
                            tint = AccentPurple,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Postpone / Schedule button + Smart Leverage Pacing & Guard dropdown
                Box {
                    IconButton(
                        onClick = { showScheduleMenu = true },
                        enabled = !isSending && draftText.isNotBlank(),
                        modifier = Modifier
                            .padding(bottom = 4.dp)
                            .size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ScheduleSend,
                            contentDescription = "Отложить отправку",
                            tint = if (draftText.isNotBlank()) AccentBlue else TextSecondary
                        )
                    }

                    DropdownMenu(
                        expanded = showScheduleMenu,
                        onDismissRequest = { showScheduleMenu = false }
                    ) {
                        // Smart Leverage Pacing suggestion at top
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = pacingSuggestion.summaryLabel,
                                    color = StealthGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Bolt,
                                    contentDescription = null,
                                    tint = StealthGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showScheduleMenu = false
                                onScheduleSend(pacingSuggestion.suggestedDelayMinutes)
                            }
                        )
                        HorizontalDivider()

                        val nowSec = System.currentTimeMillis() / 1000L
                        listOf(
                            5 to "Через 5 мин",
                            10 to "Через 10 мин",
                            30 to "Через 30 мин",
                            60 to "Через 1 час"
                        ).forEach { (minutes, label) ->
                            val eta = TranscriptFormatter.formatTimeOnly(nowSec + minutes * 60L)
                            DropdownMenuItem(
                                text = { Text("$label ($eta)") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showScheduleMenu = false
                                    onScheduleSend(minutes)
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Другое время (мин)...") },
                            onClick = {
                                showScheduleMenu = false
                                showCustomDelayDialog = true
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = guardScheduledEnabled,
                                        onCheckedChange = null
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Guard: стоп, если напишет раньше")
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = AccentBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                onToggleGuardScheduled(!guardScheduledEnabled)
                            }
                        )
                    }
                }

                // Send button: tap = send now, long press = open postpone menu
                val canSend = !isSending && draftText.isNotBlank()
                Surface(
                    color = if (canSend) AccentBlue else SurfaceVariantDark,
                    shape = CircleShape,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .size(42.dp)
                        .clip(CircleShape)
                        .combinedClickable(
                            enabled = canSend,
                            onClick = onSendNow,
                            onLongClick = { showScheduleMenu = true }
                        )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isSending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = BgDark
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Отправить (удерживайте для отложенной отправки)",
                                tint = if (canSend) BgDark else TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCustomDelayDialog) {
        AlertDialog(
            onDismissRequest = { showCustomDelayDialog = false },
            title = { Text("Отложить отправку") },
            text = {
                OutlinedTextField(
                    value = customMinutesInput,
                    onValueChange = { customMinutesInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Через сколько минут") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val mins = customMinutesInput.toIntOrNull()
                        if (mins != null && mins > 0) {
                            showCustomDelayDialog = false
                            onScheduleSend(mins)
                        }
                    }
                ) {
                    Text("Запланировать")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDelayDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageBubble(
    message: MessageEntity,
    isDownloadingMedia: Boolean,
    onReply: () -> Unit,
    onDownloadSingleMedia: () -> Unit,
    onAnalyzeSingleMedia: () -> Unit,
    onOpenMedia: (String) -> Unit
) {
    val alignment = if (message.isOutgoing) Alignment.End else Alignment.Start
    val bubbleColor = if (message.isOutgoing) OutgoingBubble else IncomingBubble
    val senderLabel = if (message.isOutgoing) "Я" else message.senderName
    val formattedDate = TranscriptFormatter.formatTimestamp(message.dateEpochSec)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = alignment
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = bubbleColor),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.widthIn(max = 330.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = senderLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (message.isOutgoing) AccentBlue else AccentPurple
                    )
                    Text(
                        text = formattedDate,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Reply,
                        contentDescription = "Ответить",
                        tint = TextSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable(onClick = onReply)
                    )
                }

                if (message.replyToMsgId != null) {
                    Text(
                        text = "↩ Ответ на #${message.replyToMsgId}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }

                if (message.mediaType != null) {
                    val hasLocal = !message.mediaLocalPath.isNullOrBlank()
                    val supportsStealthAi = message.mediaType in setOf("voice", "audio", "video_note", "photo")

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // 1. Open if downloaded, OR download just this single media file on tap!
                        Surface(
                            color = SurfaceVariantDark,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.clickable(enabled = !isDownloadingMedia) {
                                if (hasLocal) {
                                    message.mediaLocalPath?.let(onOpenMedia)
                                } else {
                                    onDownloadSingleMedia()
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (isDownloadingMedia) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = AccentBlue
                                    )
                                    Text(
                                        text = "Качаю...",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AccentBlue
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (hasLocal) Icons.Default.FileDownloadDone else Icons.Default.Download,
                                        contentDescription = null,
                                        tint = if (hasLocal) StealthGreen else AccentBlue,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = if (hasLocal) {
                                            "${message.mediaType} (открыть)"
                                        } else {
                                            "Скачать ${message.mediaType}"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (hasLocal) StealthGreen else AccentBlue
                                    )
                                }
                            }
                        }

                        // 2. Stealth AI Voice / Photo Analysis (auto-downloads just this 1 file if needed!)
                        if (supportsStealthAi) {
                            Surface(
                                color = SurfaceVariantDark,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.clickable(enabled = !isDownloadingMedia) {
                                    onAnalyzeSingleMedia()
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.GraphicEq,
                                        contentDescription = null,
                                        tint = AccentPurple,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = if (message.mediaType == "photo") "AI-разбор" else "Тихий разбор",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AccentPurple
                                    )
                                }
                            }
                        }
                    }
                }

                if (message.text.isNotBlank()) {
                    SelectionContainer {
                        Text(
                            text = message.text,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        }
    }
}

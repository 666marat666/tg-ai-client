package com.tgaiclient.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FileDownloadDone
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tgaiclient.ai.TranscriptFormatter
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.export.ChatExporter
import com.tgaiclient.export.ExportFormat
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

    LaunchedEffect(Unit) {
        viewModel.sendError.collect { err ->
            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
        }
    }

    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    var showSyncSheet by rememberSaveable { mutableStateOf(false) }
    var showAiSheet by rememberSaveable { mutableStateOf(false) }
    var showExportMenu by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional notification permission for progress bar */ }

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
                            text = "Невидимка · $indexedCount сообщ. в БД",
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
                onDraftChanged = { viewModel.updateDraftText(it) },
                onCancelReply = { viewModel.setReplyToMessage(null) },
                onSend = { viewModel.sendMessage() }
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
                            onReply = { viewModel.setReplyToMessage(msg) },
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
            indexedCount = indexedCount,
            attachableMediaCount = viewModel.countAttachableGeminiMedia(),
            aiState = aiState,
            onDismiss = { showAiSheet = false },
            onUseAsDraft = { draft -> viewModel.applyAiDraft(draft) },
            onAnalyze = { provider, apiKey, model, baseUrl, limit, prompt, attachMedia ->
                viewModel.runAiAnalysis(
                    provider = provider,
                    apiKey = apiKey,
                    model = model,
                    openAiBaseUrl = baseUrl,
                    messageLimit = limit,
                    prompt = prompt,
                    attachGeminiMedia = attachMedia
                )
            }
        )
    }
}

@Composable
private fun MessageComposerBar(
    draftText: String,
    replyToMessage: MessageEntity?,
    isSending: Boolean,
    onDraftChanged: (String) -> Unit,
    onCancelReply: () -> Unit,
    onSend: () -> Unit
) {
    Surface(
        color = SurfaceDark,
        tonalElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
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
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = onDraftChanged,
                    placeholder = { Text("Написать сообщение...") },
                    maxLines = 5,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f)
                )
                FilledIconButton(
                    onClick = onSend,
                    enabled = !isSending && draftText.isNotBlank(),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = AccentBlue,
                        contentColor = BgDark
                    ),
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .size(46.dp)
                ) {
                    if (isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = BgDark
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Отправить"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: MessageEntity,
    onReply: () -> Unit,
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
            modifier = Modifier.widthIn(max = 320.dp)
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
                    Surface(
                        color = SurfaceVariantDark,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable(enabled = hasLocal) {
                            message.mediaLocalPath?.let(onOpenMedia)
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (hasLocal) Icons.Default.FileDownloadDone else Icons.Default.AttachFile,
                                contentDescription = null,
                                tint = if (hasLocal) StealthGreen else TextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = if (hasLocal) {
                                    "media: ${message.mediaType} (открыть)"
                                } else {
                                    "media: ${message.mediaType}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (hasLocal) StealthGreen else TextSecondary
                            )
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

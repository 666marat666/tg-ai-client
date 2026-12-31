package com.tgaiclient.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.tgaiclient.ai.AiClient
import com.tgaiclient.ai.AiPromptPreset
import com.tgaiclient.data.db.PromptAttachmentEntity
import com.tgaiclient.data.db.ReplyPromptEntity
import com.tgaiclient.data.prefs.AiProvider
import com.tgaiclient.data.prefs.AppSettings
import com.tgaiclient.ui.components.ApiKeyHelpDialog
import com.tgaiclient.ui.components.MarkdownText
import com.tgaiclient.ui.components.ModelSelectorField
import com.tgaiclient.ui.theme.AccentPurple
import com.tgaiclient.ui.theme.DangerRed
import com.tgaiclient.ui.theme.StealthGreen
import com.tgaiclient.ui.theme.SurfaceVariantDark
import com.tgaiclient.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiAnalysisBottomSheet(
    settings: AppSettings,
    aiClient: AiClient,
    indexedCount: Int,
    attachableMediaCount: Int,
    hasDossier: Boolean,
    prompts: List<ReplyPromptEntity>,
    attachmentsByPrompt: Map<Long, List<PromptAttachmentEntity>>,
    activePromptId: Long?,
    aiState: AiPanelState,
    onDismiss: () -> Unit,
    onUseAsDraft: (String) -> Unit,
    onAnalyze: (
        provider: AiProvider,
        apiKey: String,
        model: String,
        openAiBaseUrl: String,
        messageLimit: Int,
        prompt: String,
        attachGeminiMedia: Boolean,
        selectedAttachmentIds: Set<Long>,
        includeDossier: Boolean
    ) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var providerName by rememberSaveable { mutableStateOf(settings.preferredProvider.name) }
    val provider = remember(providerName) {
        AiProvider.entries.firstOrNull { it.name == providerName } ?: AiProvider.GEMINI
    }

    var geminiModel by rememberSaveable { mutableStateOf(settings.geminiModel) }
    var geminiKey by rememberSaveable { mutableStateOf(settings.geminiApiKey) }

    var openAiModel by rememberSaveable { mutableStateOf(settings.openAiModel) }
    var openAiKey by rememberSaveable { mutableStateOf(settings.openAiApiKey) }
    var openAiBaseUrl by rememberSaveable { mutableStateOf(settings.openAiBaseUrl) }

    var showApiKey by rememberSaveable { mutableStateOf(false) }
    var showHelpDialog by rememberSaveable { mutableStateOf(false) }
    var messageLimitInput by rememberSaveable { mutableStateOf("1000") }
    var promptInput by rememberSaveable { mutableStateOf(AiPromptPreset.SUMMARY.prompt) }
    var selectedPreset by rememberSaveable { mutableStateOf<String?>(AiPromptPreset.SUMMARY.name) }
    var attachGeminiMedia by rememberSaveable { mutableStateOf(false) }
    var includeDossier by rememberSaveable { mutableStateOf(hasDossier) }

    val allAttachments = remember(prompts, attachmentsByPrompt) {
        val promptNames = prompts.associate { it.id to it.name }
        attachmentsByPrompt.entries.flatMap { (promptId, files) ->
            val pName = promptNames[promptId] ?: "Промпт #$promptId"
            files.map { att -> att to pName }
        }
    }
    var selectedDocIds by rememberSaveable { mutableStateOf(emptyList<Long>()) }

    LaunchedEffect(settings) {
        if (geminiKey.isBlank() && settings.geminiApiKey.isNotBlank()) geminiKey = settings.geminiApiKey
        if (openAiKey.isBlank() && settings.openAiApiKey.isNotBlank()) openAiKey = settings.openAiApiKey
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = AccentPurple
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "AI-анализ переписки",
                        style = MaterialTheme.typography.titleLarge
                    )
                }
                TextButton(onClick = { showHelpDialog = true }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Ключи")
                }
            }

            // Provider Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AiProvider.entries.forEach { item ->
                    FilterChip(
                        selected = provider == item,
                        onClick = { providerName = item.name },
                        label = {
                            Text(
                                if (item == AiProvider.GEMINI) "Gemini (AI Studio)" else "OpenAI / Compat"
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Model Selector with dropdown + live refresh + custom input
            ModelSelectorField(
                provider = provider,
                value = if (provider == AiProvider.GEMINI) geminiModel else openAiModel,
                onValueChange = {
                    if (provider == AiProvider.GEMINI) geminiModel = it else openAiModel = it
                },
                apiKey = if (provider == AiProvider.GEMINI) geminiKey else openAiKey,
                openAiBaseUrl = openAiBaseUrl,
                aiClient = aiClient
            )

            OutlinedTextField(
                value = if (provider == AiProvider.GEMINI) geminiKey else openAiKey,
                onValueChange = {
                    if (provider == AiProvider.GEMINI) geminiKey = it else openAiKey = it
                },
                label = { Text("API Key (можно переопределить)") },
                singleLine = true,
                visualTransformation = if (showApiKey) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { showApiKey = !showApiKey }) {
                        Icon(
                            imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = null
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            if (provider == AiProvider.OPENAI) {
                OutlinedTextField(
                    value = openAiBaseUrl,
                    onValueChange = { openAiBaseUrl = it },
                    label = { Text("Base URL (OpenAI / OpenRouter / локальный)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Message window size (0 = all indexed messages, no 5000 cap!)
            OutlinedTextField(
                value = messageLimitInput,
                onValueChange = { messageLimitInput = it.filter { ch -> ch.isDigit() } },
                label = { Text("Сообщений в анализ (0 = все $indexedCount в БД)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "300" to "300",
                    "1000" to "1000",
                    "5000" to "5000",
                    "10000" to "10000",
                    "0" to "Все ($indexedCount)"
                ).forEach { (presetVal, label) ->
                    FilterChip(
                        selected = messageLimitInput == presetVal,
                        onClick = { messageLimitInput = presetVal },
                        label = { Text(label) }
                    )
                }
            }

            if (hasDossier) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = includeDossier,
                        onCheckedChange = { includeDossier = it }
                    )
                    Text(
                        text = "Включить Досье собеседника в контекст анализа",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }

            if (provider == AiProvider.GEMINI) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = attachGeminiMedia,
                        onCheckedChange = { attachGeminiMedia = it }
                    )
                    Column(modifier = Modifier.padding(start = 4.dp)) {
                        Text(
                            text = "Прикрепить скачанные голосовые и фото",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Доступно локально: $attachableMediaCount файлов (.ogg/.jpg/.png, до 8 последних)",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                }
            }

            if (allAttachments.isNotEmpty()) {
                val activePromptFileIds = remember(attachmentsByPrompt, activePromptId) {
                    attachmentsByPrompt[activePromptId].orEmpty().map { it.id }
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Добавить файлы промптов в контекст (${selectedDocIds.size}/${allAttachments.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = StealthGreen
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (activePromptFileIds.isNotEmpty()) {
                                FilterChip(
                                    selected = selectedDocIds.toSet() == activePromptFileIds.toSet(),
                                    onClick = { selectedDocIds = activePromptFileIds },
                                    label = { Text("Активный промпт (${activePromptFileIds.size})") }
                                )
                            }
                            FilterChip(
                                selected = selectedDocIds.size == allAttachments.size,
                                onClick = { selectedDocIds = allAttachments.map { it.first.id } },
                                label = { Text("Все") }
                            )
                            if (selectedDocIds.isNotEmpty()) {
                                FilterChip(
                                    selected = false,
                                    onClick = { selectedDocIds = emptyList() },
                                    label = { Text("Снять все") }
                                )
                            }
                        }
                        allAttachments.forEach { (att, promptName) ->
                            val isChecked = att.id in selectedDocIds
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        selectedDocIds = if (checked) {
                                            (selectedDocIds + att.id).distinct()
                                        } else {
                                            selectedDocIds.filterNot { it == att.id }
                                        }
                                    }
                                )
                                Column(modifier = Modifier.padding(start = 4.dp)) {
                                    Text(
                                        text = att.fileName,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    val charsLabel = if (att.extractedText.length >= 1000) {
                                        "${att.extractedText.length / 1000}k симв."
                                    } else {
                                        "${att.extractedText.length} симв."
                                    }
                                    Text(
                                        text = "$promptName · $charsLabel",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Quick Prompt Presets
            Text(
                text = "Быстрые пресеты",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AiPromptPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset.name,
                        onClick = {
                            selectedPreset = preset.name
                            promptInput = preset.prompt
                        },
                        label = { Text(preset.title) }
                    )
                }
            }

            OutlinedTextField(
                value = promptInput,
                onValueChange = {
                    promptInput = it
                    selectedPreset = null
                },
                label = { Text("Промпт для анализа") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    val activeModel = if (provider == AiProvider.GEMINI) geminiModel else openAiModel
                    val activeKey = if (provider == AiProvider.GEMINI) geminiKey else openAiKey
                    val limit = messageLimitInput.toIntOrNull() ?: 1000
                    onAnalyze(
                        provider,
                        activeKey,
                        activeModel,
                        openAiBaseUrl,
                        limit,
                        promptInput,
                        attachGeminiMedia,
                        selectedDocIds.toSet(),
                        includeDossier && hasDossier
                    )
                },
                enabled = !aiState.isLoading && indexedCount > 0,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (aiState.isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Анализирую...")
                } else {
                    Text(
                        if (indexedCount == 0) "Сначала проиндексируйте чат"
                        else "Запустить AI-анализ"
                    )
                }
            }

            if (!aiState.error.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = aiState.error,
                        color = DangerRed,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if (!aiState.responseText.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val metaParts = buildList {
                                if (aiState.includedDossier) add("досье")
                                if (aiState.attachedDocsCount > 0) add("файлов: ${aiState.attachedDocsCount}")
                                if (aiState.attachedMediaCount > 0) add("медиа: ${aiState.attachedMediaCount}")
                            }.joinToString(", ")
                            Text(
                                text = if (metaParts.isNotEmpty()) {
                                    "Ответ AI ($metaParts)"
                                } else {
                                    "Ответ AI"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = AccentPurple,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        onUseAsDraft(aiState.responseText)
                                        onDismiss()
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Reply,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("В ответ")
                                }
                                OutlinedButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(
                                            ClipData.newPlainText("AI Analysis", aiState.responseText)
                                        )
                                        Toast.makeText(context, "Ответ скопирован", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        MarkdownText(markdown = aiState.responseText)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showHelpDialog) {
        ApiKeyHelpDialog(onDismiss = { showHelpDialog = false })
    }
}

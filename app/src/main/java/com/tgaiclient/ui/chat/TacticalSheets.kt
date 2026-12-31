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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tgaiclient.ai.WarGameResult
import com.tgaiclient.data.db.ContactDossierEntity
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.ui.components.MarkdownText
import com.tgaiclient.ui.theme.AccentBlue
import com.tgaiclient.ui.theme.AccentPurple
import com.tgaiclient.ui.theme.DangerRed
import com.tgaiclient.ui.theme.StealthGreen
import com.tgaiclient.ui.theme.SurfaceDark
import com.tgaiclient.ui.theme.SurfaceVariantDark
import com.tgaiclient.ui.theme.TextSecondary

data class DossierUiState(
    val isGenerating: Boolean = false,
    val isRunningRadar: Boolean = false,
    val radarReport: String? = null,
    val error: String? = null
)

data class WarGameUiState(
    val isRunning: Boolean = false,
    val testedDraft: String = "",
    val result: WarGameResult? = null,
    val error: String? = null
)

data class MediaIntelUiState(
    val isLoading: Boolean = false,
    val targetMessage: MessageEntity? = null,
    val reportMarkdown: String? = null,
    val error: String? = null
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContactDossierBottomSheet(
    chatTitle: String,
    indexedCount: Int,
    newMessagesSinceDossier: Int,
    dossier: ContactDossierEntity?,
    uiState: DossierUiState,
    onDismiss: () -> Unit,
    onGenerateInitial: (maxMessages: Int) -> Unit,
    onUpdateIncremental: () -> Unit,
    onRunRadar: () -> Unit,
    onSaveManual: (String) -> Unit,
    onToggleAutoInclude: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedLimit by rememberSaveable { mutableStateOf(2000) }
    var isEditing by rememberSaveable { mutableStateOf(false) }
    var editBuffer by rememberSaveable { mutableStateOf(dossier?.markdownContent.orEmpty()) }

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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Psychology,
                    contentDescription = null,
                    tint = StealthGreen
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Досье: $chatTitle",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Характер, привычки, сильные/слабые стороны, триггеры и обещания",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }
            }

            // Scope chips for full generation
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    500 to "500 сообщ.",
                    2000 to "2000 сообщ.",
                    5000 to "5000 сообщ.",
                    0 to "Все ($indexedCount)"
                ).forEach { (limitVal, label) ->
                    FilterChip(
                        selected = selectedLimit == limitVal,
                        onClick = { selectedLimit = limitVal },
                        label = { Text(label) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onGenerateInitial(selectedLimit) },
                    enabled = !uiState.isGenerating && indexedCount > 0,
                    modifier = Modifier.weight(1f)
                ) {
                    if (uiState.isGenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Собираю...")
                    } else {
                        Text(if (dossier == null) "Сгенерировать досье" else "Пересобрать с нуля")
                    }
                }

                if (dossier != null) {
                    OutlinedButton(
                        onClick = onUpdateIncremental,
                        enabled = !uiState.isGenerating && newMessagesSinceDossier > 0,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (newMessagesSinceDossier > 0) "Обновить (+$newMessagesSinceDossier)"
                            else "Нет новых"
                        )
                    }
                }
            }

            // Contradiction & Manipulation Radar button
            OutlinedButton(
                onClick = onRunRadar,
                enabled = !uiState.isRunningRadar && indexedCount > 0,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (uiState.isRunningRadar) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Сканирую на противоречия и манипуляции...")
                } else {
                    Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Радар противоречий и манипуляций")
                }
            }

            if (!uiState.error.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = uiState.error,
                        color = DangerRed,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (!uiState.radarReport.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Отчёт радара противоречий",
                            style = MaterialTheme.typography.titleMedium,
                            color = AccentPurple
                        )
                        MarkdownText(markdown = uiState.radarReport)
                    }
                }
            }

            if (dossier != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = dossier.autoIncludeInContext,
                        onCheckedChange = onToggleAutoInclude
                    )
                    Text(
                        text = "Автоматически учитывать досье в быстрых AI-ответах",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                if (isEditing) {
                    OutlinedTextField(
                        value = editBuffer,
                        onValueChange = { editBuffer = it },
                        label = { Text("Текст досье (Markdown)") },
                        minLines = 8,
                        maxLines = 18,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { isEditing = false },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Отмена")
                        }
                        Button(
                            onClick = {
                                onSaveManual(editBuffer)
                                isEditing = false
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Сохранить")
                        }
                    }
                } else {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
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
                                Text(
                                    text = "Профиль собеседника",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = StealthGreen
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            editBuffer = dossier.markdownContent
                                            isEditing = true
                                        }
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cb.setPrimaryClip(ClipData.newPlainText("Dossier", dossier.markdownContent))
                                            Toast.makeText(context, "Досье скопировано", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            MarkdownText(markdown = dossier.markdownContent)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WarGameBottomSheet(
    state: WarGameUiState,
    onDismiss: () -> Unit,
    onReplaceDraft: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Security, contentDescription = null, tint = AccentBlue)
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text("Спарринг черновика (War-Game)", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Симуляция реакций цифрового двойника собеседника до отправки",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Тестируемый черновик:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Text(state.testedDraft, style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (state.isRunning) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Моделирую реакции собеседника...", color = TextSecondary)
                }
            }

            if (!state.error.isNullOrBlank()) {
                Text(state.error, color = DangerRed, style = MaterialTheme.typography.bodyMedium)
            }

            val res = state.result
            if (res != null) {
                if (res.reactions.isNotEmpty()) {
                    Text(
                        text = "Вероятные ответы собеседника (в его стиле):",
                        style = MaterialTheme.typography.titleMedium,
                        color = AccentBlue
                    )
                    res.reactions.forEach { reaction ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = reaction.scenario,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AccentPurple
                                )
                                Text(
                                    text = "«${reaction.peerReply}»",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }

                if (res.weakSpots.isNotBlank()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Уязвимости твоего черновика:",
                                style = MaterialTheme.typography.titleMedium,
                                color = DangerRed
                            )
                            MarkdownText(markdown = res.weakSpots)
                        }
                    }
                }

                if (res.strongerDraft.isNotBlank()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Усиленная формулировка (с рычагом):",
                                style = MaterialTheme.typography.titleMedium,
                                color = StealthGreen
                            )
                            Text(
                                text = res.strongerDraft,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Button(
                                onClick = {
                                    onReplaceDraft(res.strongerDraft)
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Заменить черновик на усиленный")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaIntelBottomSheet(
    state: MediaIntelUiState,
    onDismiss: () -> Unit,
    onReplyToAnalyzedMessage: (MessageEntity, String) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
            Text(
                text = "Стелс-разбор медиа (без пометки прослушивания)",
                style = MaterialTheme.typography.titleLarge
            )

            if (state.isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Скачиваю в невидимке и разбираю через AI...", color = TextSecondary)
                }
            }

            if (!state.error.isNullOrBlank()) {
                Text(state.error, color = DangerRed, style = MaterialTheme.typography.bodyMedium)
            }

            if (!state.reportMarkdown.isNullOrBlank()) {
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
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val msg = state.targetMessage
                            if (msg != null) {
                                Button(
                                    onClick = {
                                        onReplyToAnalyzedMessage(msg, state.reportMarkdown)
                                        onDismiss()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Reply,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Ответить с учётом разбора")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("Media Intel", state.reportMarkdown))
                                    Toast.makeText(context, "Разбор скопирован", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        }

                        MarkdownText(markdown = state.reportMarkdown)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

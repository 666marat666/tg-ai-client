package com.tgaiclient.ui.chat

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tgaiclient.sync.SyncProgress
import com.tgaiclient.ui.theme.AccentBlue
import com.tgaiclient.ui.theme.DangerRed
import com.tgaiclient.ui.theme.StealthGreen
import com.tgaiclient.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SyncBottomSheet(
    chatId: Long,
    indexedCount: Int,
    syncProgress: SyncProgress,
    onDismiss: () -> Unit,
    onStartSync: (limit: Int, downloadMedia: Boolean, incrementalOnly: Boolean) -> Unit,
    onStopSync: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var limitInput by rememberSaveable { mutableStateOf("500") }
    var downloadMedia by rememberSaveable { mutableStateOf(false) }
    var incrementalOnly by rememberSaveable { mutableStateOf(indexedCount > 0) }

    val isSyncingThisChat = syncProgress.isRunning && syncProgress.chatId == chatId

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Пассивная индексация чата",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Режим невидимки: сообщения загружаются без пометки прочтения (viewMessages не вызывается).",
                style = MaterialTheme.typography.bodyMedium,
                color = StealthGreen
            )

            OutlinedTextField(
                value = limitInput,
                onValueChange = { limitInput = it.filter { ch -> ch.isDigit() } },
                label = { Text("Лимит сообщений (0 = вся история)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                enabled = !syncProgress.isRunning,
                modifier = Modifier.fillMaxWidth()
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("100" to "100", "500" to "500", "2000" to "2000", "0" to "Вся (0)").forEach { (value, label) ->
                    FilterChip(
                        selected = limitInput == value,
                        onClick = { if (!syncProgress.isRunning) limitInput = value },
                        label = { Text(label) }
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = downloadMedia,
                    onCheckedChange = { downloadMedia = it },
                    enabled = !syncProgress.isRunning
                )
                Column(modifier = Modifier.padding(start = 4.dp)) {
                    Text("Скачивать медиа", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Фото, голосовые (.ogg) и файлы в filesDir/media/$chatId/",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = incrementalOnly,
                    onCheckedChange = { incrementalOnly = it },
                    enabled = !syncProgress.isRunning
                )
                Column(modifier = Modifier.padding(start = 4.dp)) {
                    Text("Докачать только новые", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Загружать только сообщения новее уже сохранённых ($indexedCount в БД)",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }
            }

            if (syncProgress.chatId == chatId && (syncProgress.isRunning || syncProgress.finished)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = syncProgress.statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (syncProgress.error != null) DangerRed else AccentBlue
                    )
                    if (!syncProgress.error.isNullOrBlank()) {
                        Text(
                            text = syncProgress.error,
                            style = MaterialTheme.typography.labelMedium,
                            color = DangerRed
                        )
                    }
                    if (syncProgress.isRunning) {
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

            if (isSyncingThisChat) {
                Button(
                    onClick = onStopSync,
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Остановить синхронизацию")
                }
            } else {
                Button(
                    onClick = {
                        val parsedLimit = limitInput.toIntOrNull() ?: 500
                        onStartSync(parsedLimit, downloadMedia, incrementalOnly)
                    },
                    enabled = !syncProgress.isRunning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (syncProgress.isRunning) "Идёт синхронизация другого чата..."
                        else "Начать индексацию"
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

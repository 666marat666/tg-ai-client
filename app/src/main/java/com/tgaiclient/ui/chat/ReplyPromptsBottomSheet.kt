package com.tgaiclient.ui.chat

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tgaiclient.data.db.ReplyPromptEntity
import com.tgaiclient.ui.theme.AccentPurple
import com.tgaiclient.ui.theme.DangerRed
import com.tgaiclient.ui.theme.SurfaceDark
import com.tgaiclient.ui.theme.SurfaceVariantDark
import com.tgaiclient.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReplyPromptsBottomSheet(
    prompts: List<ReplyPromptEntity>,
    activePromptId: Long?,
    onDismiss: () -> Unit,
    onSelectPrompt: (ReplyPromptEntity) -> Unit,
    onSavePrompt: (
        existingId: Long?,
        name: String,
        instructions: String,
        defaultContextMessages: Int,
        matchMyStyle: Boolean
    ) -> Unit,
    onDeletePrompt: (Long) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var nameInput by rememberSaveable { mutableStateOf("") }
    var instructionsInput by rememberSaveable { mutableStateOf("") }
    var contextCountInput by rememberSaveable { mutableStateOf("50") }
    var matchMyStyle by rememberSaveable { mutableStateOf(true) }

    fun resetForm() {
        editingId = null
        nameInput = ""
        instructionsInput = ""
        contextCountInput = "50"
        matchMyStyle = true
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
            Text(
                text = "Промпты для быстрого AI-ответа",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Выбранный промпт запоминается отдельно для этого чата. Можно быстро переключаться между ними прямо над полем ввода.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            // Saved prompts list
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                prompts.forEach { prompt ->
                    val isActive = prompt.id == activePromptId
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isActive) Color(0xFF2B1F4A) else SurfaceVariantDark
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectPrompt(prompt)
                                onDismiss()
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isActive) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = AccentPurple,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = prompt.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (isActive) AccentPurple else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = prompt.instructions,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Контекст: ${prompt.defaultContextMessages} сообщ. · " +
                                        if (prompt.matchMyStyle) "мой стиль" else "нейтральный стиль",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary
                                )
                            }
                            IconButton(
                                onClick = {
                                    editingId = prompt.id
                                    nameInput = prompt.name
                                    instructionsInput = prompt.instructions
                                    contextCountInput = prompt.defaultContextMessages.toString()
                                    matchMyStyle = prompt.matchMyStyle
                                }
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Редактировать")
                            }
                            if (prompts.size > 1) {
                                IconButton(onClick = { onDeletePrompt(prompt.id) }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Удалить",
                                        tint = DangerRed
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Create / Edit form
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (editingId == null) "Новый кастомный промпт" else "Редактировать промпт",
                        style = MaterialTheme.typography.titleMedium
                    )

                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Название (напр., «Границы / рычаг»)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = instructionsInput,
                        onValueChange = { instructionsInput = it },
                        label = { Text("Цель и правила ответа") },
                        placeholder = {
                            Text("Например: всегда отвечай с позиции силы, держи личные границы, не оправдывайся...")
                        },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = contextCountInput,
                        onValueChange = { contextCountInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Последних сообщений в контексте (X)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("20", "50", "100", "200").forEach { count ->
                            FilterChip(
                                selected = contextCountInput == count,
                                onClick = { contextCountInput = count },
                                label = { Text("$count сообщ.") }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = matchMyStyle,
                            onCheckedChange = { matchMyStyle = it }
                        )
                        Column(modifier = Modifier.padding(start = 4.dp)) {
                            Text("Копировать мой стиль письма", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "AI повторяет длину, пунктуацию и тон твоих сообщений «Я:»",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (editingId != null) {
                            OutlinedButton(
                                onClick = { resetForm() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Отмена")
                            }
                        }
                        Button(
                            onClick = {
                                val cleanName = nameInput.trim()
                                val cleanInst = instructionsInput.trim()
                                if (cleanName.isNotEmpty() && cleanInst.isNotEmpty()) {
                                    val count = (contextCountInput.toIntOrNull() ?: 50).coerceIn(5, 2000)
                                    onSavePrompt(editingId, cleanName, cleanInst, count, matchMyStyle)
                                    resetForm()
                                }
                            },
                            enabled = nameInput.isNotBlank() && instructionsInput.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (editingId == null) "Сохранить и выбрать" else "Обновить")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

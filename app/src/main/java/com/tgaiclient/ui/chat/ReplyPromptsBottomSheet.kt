package com.tgaiclient.ui.chat

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.tgaiclient.data.db.PromptAttachmentEntity
import com.tgaiclient.data.db.ReplyPromptEntity
import com.tgaiclient.ui.theme.AccentBlue
import com.tgaiclient.ui.theme.AccentPurple
import com.tgaiclient.ui.theme.DangerRed
import com.tgaiclient.ui.theme.StealthGreen
import com.tgaiclient.ui.theme.SurfaceDark
import com.tgaiclient.ui.theme.SurfaceVariantDark
import com.tgaiclient.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReplyPromptsBottomSheet(
    prompts: List<ReplyPromptEntity>,
    attachmentsByPrompt: Map<Long, List<PromptAttachmentEntity>>,
    activePromptId: Long?,
    onDismiss: () -> Unit,
    onSelectPrompt: (ReplyPromptEntity) -> Unit,
    onSavePrompt: (
        existingId: Long?,
        name: String,
        instructions: String,
        defaultContextMessages: Int,
        matchMyStyle: Boolean,
        initialLongTextTitle: String?,
        initialLongTextBody: String?
    ) -> Unit,
    onDeletePrompt: (Long) -> Unit,
    onAttachDocumentFile: (promptId: Long, uri: Uri) -> Unit,
    onAttachProlongedText: (promptId: Long, title: String, content: String) -> Unit,
    onDeleteAttachment: (PromptAttachmentEntity) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var nameInput by rememberSaveable { mutableStateOf("") }
    var instructionsInput by rememberSaveable { mutableStateOf("") }
    var contextCountInput by rememberSaveable { mutableStateOf("50") }
    var matchMyStyle by rememberSaveable { mutableStateOf(true) }
    var initialLongTextTitle by rememberSaveable { mutableStateOf("") }
    var initialLongTextBody by rememberSaveable { mutableStateOf("") }

    var pendingFileTargetPromptId by rememberSaveable { mutableStateOf<Long?>(null) }
    var textDialogTargetPromptId by rememberSaveable { mutableStateOf<Long?>(null) }
    var dialogTextTitle by rememberSaveable { mutableStateOf("") }
    var dialogTextBody by rememberSaveable { mutableStateOf("") }

    val filePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val targetId = pendingFileTargetPromptId
        pendingFileTargetPromptId = null
        if (uri != null && targetId != null) {
            onAttachDocumentFile(targetId, uri)
        }
    }

    fun resetForm() {
        editingId = null
        nameInput = ""
        instructionsInput = ""
        contextCountInput = "50"
        matchMyStyle = true
        initialLongTextTitle = ""
        initialLongTextBody = ""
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
                text = "Промпты и файлы контекста",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "К каждому промпту можно прикрепить документы (.txt, .pdf, .docx, .doc, Google Docs) или длинный текст (сохраняется как .txt). Они автоматически передаются AI вместе с историей и вашим направлением.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            // Saved prompts list
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                prompts.forEach { prompt ->
                    val isActive = prompt.id == activePromptId
                    val files = attachmentsByPrompt[prompt.id].orEmpty()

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
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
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
                                            (if (prompt.matchMyStyle) "мой стиль" else "нейтральный стиль") +
                                            if (files.isNotEmpty()) " · файлов: ${files.size}" else "",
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

                            if (files.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    files.forEach { att ->
                                        Surface(
                                            color = SurfaceDark,
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Description,
                                                    contentDescription = null,
                                                    tint = StealthGreen,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = "${att.fileName} (${formatCharCount(att.extractedText.length)})",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = StealthGreen,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Удалить файл",
                                                    tint = TextSecondary,
                                                    modifier = Modifier
                                                        .size(16.dp)
                                                        .clickable { onDeleteAttachment(att) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        pendingFileTargetPromptId = prompt.id
                                        filePickerLauncher.launch(arrayOf("*/*"))
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AttachFile,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Файл", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        textDialogTargetPromptId = prompt.id
                                        dialogTextTitle = ""
                                        dialogTextBody = ""
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.NoteAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Текст → .txt", maxLines = 1)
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

                    if (editingId == null) {
                        Text(
                            text = "Опционально: длинный текст (сохранится как .txt файл к промпту)",
                            style = MaterialTheme.typography.labelMedium,
                            color = AccentBlue
                        )
                        OutlinedTextField(
                            value = initialLongTextTitle,
                            onValueChange = { initialLongTextTitle = it },
                            label = { Text("Имя файла (напр., rules.txt)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = initialLongTextBody,
                            onValueChange = { initialLongTextBody = it },
                            label = { Text("Длинный текст / заметки / досье / договорённости") },
                            minLines = 3,
                            maxLines = 8,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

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
                                    onSavePrompt(
                                        editingId,
                                        cleanName,
                                        cleanInst,
                                        count,
                                        matchMyStyle,
                                        initialLongTextTitle.takeIf { it.isNotBlank() },
                                        initialLongTextBody.takeIf { it.isNotBlank() }
                                    )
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

    val activeTextDialogPromptId = textDialogTargetPromptId
    if (activeTextDialogPromptId != null) {
        AlertDialog(
            onDismissRequest = { textDialogTargetPromptId = null },
            title = { Text("Прикрепить длинный текст как .txt") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = dialogTextTitle,
                        onValueChange = { dialogTextTitle = it },
                        label = { Text("Название файла (напр., context.txt)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = dialogTextBody,
                        onValueChange = { dialogTextBody = it },
                        label = { Text("Текст документа") },
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (dialogTextBody.isNotBlank()) {
                            onAttachProlongedText(
                                activeTextDialogPromptId,
                                dialogTextTitle,
                                dialogTextBody
                            )
                            textDialogTargetPromptId = null
                        }
                    },
                    enabled = dialogTextBody.isNotBlank()
                ) {
                    Text("Сохранить как .txt")
                }
            },
            dismissButton = {
                TextButton(onClick = { textDialogTargetPromptId = null }) {
                    Text("Отмена")
                }
            }
        )
    }
}

private fun formatCharCount(chars: Int): String {
    return if (chars >= 1000) "${chars / 1000}k симв." else "$chars симв."
}

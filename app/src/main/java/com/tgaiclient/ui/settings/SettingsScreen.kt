package com.tgaiclient.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tgaiclient.BuildConfig
import com.tgaiclient.data.prefs.AiProvider
import com.tgaiclient.ui.components.ApiKeyHelpDialog
import com.tgaiclient.ui.components.ModelSelectorField
import com.tgaiclient.ui.theme.BgDark
import com.tgaiclient.ui.theme.DangerRed
import com.tgaiclient.ui.theme.SurfaceDark
import com.tgaiclient.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val stats by viewModel.cacheStats.collectAsState()
    val isBackupBusy by viewModel.isBackupBusy.collectAsState()

    var includeChatMediaInZip by rememberSaveable { mutableStateOf(true) }

    var geminiKey by rememberSaveable { mutableStateOf(settings.geminiApiKey) }
    var geminiModel by rememberSaveable { mutableStateOf(settings.geminiModel) }
    var openAiKey by rememberSaveable { mutableStateOf(settings.openAiApiKey) }
    var openAiBaseUrl by rememberSaveable { mutableStateOf(settings.openAiBaseUrl) }
    var openAiModel by rememberSaveable { mutableStateOf(settings.openAiModel) }
    var preferredProviderName by rememberSaveable { mutableStateOf(settings.preferredProvider.name) }

    var showGeminiKey by rememberSaveable { mutableStateOf(false) }
    var showOpenAiKey by rememberSaveable { mutableStateOf(false) }
    var showApiKeyHelp by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(settings) {
        geminiKey = settings.geminiApiKey
        geminiModel = settings.geminiModel
        openAiKey = settings.openAiApiKey
        openAiBaseUrl = settings.openAiBaseUrl
        openAiModel = settings.openAiModel
        preferredProviderName = settings.preferredProvider.name
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackupToUri(
                uri = uri,
                includeChatMedia = includeChatMediaInZip,
                onSuccess = { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() },
                onError = { err -> Toast.makeText(context, err, Toast.LENGTH_LONG).show() }
            )
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importBackupFromUri(
                uri = uri,
                onSuccess = { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() },
                onError = { err -> Toast.makeText(context, err, Toast.LENGTH_LONG).show() }
            )
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* user decided notification permission */ }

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

    var isCheckingNewNow by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                title = { Text("Настройки", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BgDark)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // AI Providers Card
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("AI-провайдеры", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { showApiKeyHelp = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                                contentDescription = null
                            )
                            Text(" Как получить ключи")
                        }
                    }
                    Text(
                        text = "Все ключи шифруются через EncryptedSharedPreferences и хранятся только на устройстве.",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AiProvider.entries.forEach { provider ->
                            FilterChip(
                                selected = preferredProviderName == provider.name,
                                onClick = { preferredProviderName = provider.name },
                                label = {
                                    Text(
                                        if (provider == AiProvider.GEMINI) "По умолчанию: Gemini"
                                        else "По умолчанию: OpenAI"
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = geminiKey,
                        onValueChange = { geminiKey = it },
                        label = { Text("Google AI Studio (Gemini) API Key") },
                        singleLine = true,
                        visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showGeminiKey = !showGeminiKey }) {
                                Icon(
                                    if (showGeminiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    ModelSelectorField(
                        provider = AiProvider.GEMINI,
                        value = geminiModel,
                        onValueChange = { geminiModel = it },
                        apiKey = geminiKey,
                        openAiBaseUrl = openAiBaseUrl,
                        aiClient = viewModel.aiClient,
                        label = "Модель Gemini (список или свой ID)"
                    )

                    OutlinedTextField(
                        value = openAiKey,
                        onValueChange = { openAiKey = it },
                        label = { Text("OpenAI / OpenRouter API Key") },
                        singleLine = true,
                        visualTransformation = if (showOpenAiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showOpenAiKey = !showOpenAiKey }) {
                                Icon(
                                    if (showOpenAiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = openAiBaseUrl,
                        onValueChange = { openAiBaseUrl = it },
                        label = { Text("OpenAI-compatible Base URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    ModelSelectorField(
                        provider = AiProvider.OPENAI,
                        value = openAiModel,
                        onValueChange = { openAiModel = it },
                        apiKey = openAiKey,
                        openAiBaseUrl = openAiBaseUrl,
                        aiClient = viewModel.aiClient,
                        label = "Модель OpenAI / OpenRouter (список или свой ID)"
                    )

                    Button(
                        onClick = {
                            val prov = AiProvider.entries.firstOrNull { it.name == preferredProviderName }
                                ?: AiProvider.GEMINI
                            viewModel.saveAiSettings(
                                geminiApiKey = geminiKey,
                                geminiModel = geminiModel,
                                openAiApiKey = openAiKey,
                                openAiBaseUrl = openAiBaseUrl,
                                openAiModel = openAiModel,
                                preferredProvider = prov
                            )
                            Toast.makeText(context, "Настройки AI сохранены", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Сохранить настройки AI")
                    }
                }
            }

            // Auto-Sync & Notifications Card
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Авто-подгрузка синхронизированных чатов",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Автоматически сохраняет новые сообщения в локальную БД для чатов, которые вы ранее синхронизировали, и присылает уведомление (режим невидимки сохраняется — статус «прочитано» не отправляется).",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Авто-подгрузка новых сообщений", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "Фоновый мониторинг ранее синхронизированных чатов",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = settings.autoSyncSyncedChats,
                            onCheckedChange = { enabled ->
                                if (enabled) ensureNotificationPermission()
                                viewModel.setAutoSyncOptions(
                                    autoSyncEnabled = enabled,
                                    notifyEnabled = settings.notifyNewSyncedMessages
                                )
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Уведомления о новых сообщениях", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "Показывать push-уведомление при приходе нового сообщения",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = settings.notifyNewSyncedMessages,
                            enabled = settings.autoSyncSyncedChats,
                            onCheckedChange = { notify ->
                                if (notify) ensureNotificationPermission()
                                viewModel.setAutoSyncOptions(
                                    autoSyncEnabled = settings.autoSyncSyncedChats,
                                    notifyEnabled = notify
                                )
                            }
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            isCheckingNewNow = true
                            viewModel.pullNewSyncedMessagesNow { count ->
                                isCheckingNewNow = false
                                val msg = if (count > 0) {
                                    "Загружено новых сообщений: $count"
                                } else {
                                    "Новых сообщений в синхронизированных чатах нет"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = !isCheckingNewNow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isCheckingNewNow) "Проверяю..." else "Проверить новые сообщения сейчас")
                    }
                }
            }

            // Full ZIP Backup & Restore Card
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Полный бэкап в ZIP (всё в одном архиве)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Сохраняет ключи, настройки, все промпты (prompt.md), оригиналы прикреплённых документов (.pdf/.docx/.txt) и историю чатов (history.txt + .json) в обычный ZIP-архив. Его можно открыть на любом ПК или телефоне даже без приложения, а также восстановить за 1 тап (поддерживаются .zip и старые .json).",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = includeChatMediaInZip,
                            onCheckedChange = { includeChatMediaInZip = it },
                            enabled = !isBackupBusy
                        )
                        Text(
                            text = "Включать скачанные медиа из чатов (фото и голосовые)",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val dateStamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                exportBackupLauncher.launch("tg-ai-client-backup-$dateStamp.zip")
                            },
                            enabled = !isBackupBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (isBackupBusy) "Подождите..." else "Сохранить ZIP")
                        }
                        OutlinedButton(
                            onClick = {
                                importBackupLauncher.launch(
                                    arrayOf("application/zip", "application/json", "*/*")
                                )
                            },
                            enabled = !isBackupBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Восстановить")
                        }
                    }
                }
            }

            // Local Storage & Cache Card
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Локальная база и кэш", style = MaterialTheme.typography.titleMedium)
                    val mb = stats.mediaBytes / (1024.0 * 1024.0)
                    Text(
                        text = "Проиндексировано сообщений: ${stats.totalMessages}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = String.format(Locale.US, "Скачанные медиа и экспорты: %.2f МБ", mb),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.clearMediaCache()
                                Toast.makeText(context, "Медиа-кэш очищен", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Очистить медиа")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.clearMessageDatabase()
                                Toast.makeText(context, "База сообщений очищена", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Очистить БД")
                        }
                    }
                }
            }

            // Telegram Session Card
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Сессия Telegram (TDLib)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Версия приложения: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Text(
                        text = "Текущий api_id: ${if (settings.apiId > 0) settings.apiId else "не задан"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Button(
                        onClick = { viewModel.logOut(clearApiKeys = false) },
                        colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Выйти из аккаунта Telegram")
                    }
                    OutlinedButton(
                        onClick = { viewModel.logOut(clearApiKeys = true) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Выйти и сбросить api_id / api_hash")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showApiKeyHelp) {
        ApiKeyHelpDialog(onDismiss = { showApiKeyHelp = false })
    }
}

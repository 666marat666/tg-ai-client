package com.tgaiclient.ui.settings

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
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.tgaiclient.BuildConfig
import com.tgaiclient.data.prefs.AiProvider
import com.tgaiclient.ui.theme.BgDark
import com.tgaiclient.ui.theme.DangerRed
import com.tgaiclient.ui.theme.SurfaceDark
import com.tgaiclient.ui.theme.TextSecondary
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

    var geminiKey by rememberSaveable { mutableStateOf(settings.geminiApiKey) }
    var geminiModel by rememberSaveable { mutableStateOf(settings.geminiModel) }
    var openAiKey by rememberSaveable { mutableStateOf(settings.openAiApiKey) }
    var openAiBaseUrl by rememberSaveable { mutableStateOf(settings.openAiBaseUrl) }
    var openAiModel by rememberSaveable { mutableStateOf(settings.openAiModel) }
    var preferredProviderName by rememberSaveable { mutableStateOf(settings.preferredProvider.name) }

    var showGeminiKey by rememberSaveable { mutableStateOf(false) }
    var showOpenAiKey by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(settings) {
        geminiKey = settings.geminiApiKey
        geminiModel = settings.geminiModel
        openAiKey = settings.openAiApiKey
        openAiBaseUrl = settings.openAiBaseUrl
        openAiModel = settings.openAiModel
        preferredProviderName = settings.preferredProvider.name
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackupToUri(
                uri = uri,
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
                    Text("AI-провайдеры", style = MaterialTheme.typography.titleMedium)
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

                    OutlinedTextField(
                        value = geminiModel,
                        onValueChange = { geminiModel = it },
                        label = { Text("Модель Gemini") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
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

                    OutlinedTextField(
                        value = openAiModel,
                        onValueChange = { openAiModel = it },
                        label = { Text("Модель OpenAI") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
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

            // Backup & Restore Keys Card
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Резервная копия ключей и промптов", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Ключи автоматически участвуют в Android Auto Backup, но при полном удалении приложения без Google Backup удобно сохранить файл на телефон и восстановить его за 1 тап.",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { exportBackupLauncher.launch("tg-ai-client-backup.json") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Сохранить бэкап")
                        }
                        OutlinedButton(
                            onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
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
}

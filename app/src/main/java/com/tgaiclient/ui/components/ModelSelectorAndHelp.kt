package com.tgaiclient.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tgaiclient.ai.AiClient
import com.tgaiclient.ai.AiModelCatalog
import com.tgaiclient.ai.AiModelOption
import com.tgaiclient.data.prefs.AiProvider
import com.tgaiclient.ui.theme.AccentBlue
import com.tgaiclient.ui.theme.SurfaceVariantDark
import com.tgaiclient.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun ModelSelectorField(
    provider: AiProvider,
    value: String,
    onValueChange: (String) -> Unit,
    apiKey: String,
    openAiBaseUrl: String,
    aiClient: AiClient,
    label: String = "Модель (выберите из списка или введите вручную)",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var isFetchingLive by remember { mutableStateOf(false) }
    var liveOptions by remember(provider) { mutableStateOf<List<AiModelOption>>(emptyList()) }

    val combinedOptions = remember(provider, liveOptions) {
        val presets = AiModelCatalog.presetsFor(provider)
        val presetIds = presets.map { it.id }.toSet()
        presets + liveOptions.filter { it.id !in presetIds }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            singleLine = true,
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            if (isFetchingLive) return@IconButton
                            isFetchingLive = true
                            scope.launch {
                                try {
                                    val fetched = aiClient.fetchAvailableModels(
                                        provider = provider,
                                        apiKey = apiKey,
                                        openAiBaseUrl = openAiBaseUrl
                                    )
                                    liveOptions = fetched
                                    expanded = true
                                    Toast.makeText(
                                        context,
                                        "Загружено моделей с сервера: ${fetched.size}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } catch (e: Exception) {
                                    Toast.makeText(
                                        context,
                                        e.message ?: "Не удалось загрузить список моделей",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } finally {
                                    isFetchingLive = false
                                }
                            }
                        }
                    ) {
                        if (isFetchingLive) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Обновить список моделей с сервера"
                            )
                        }
                    }
                    IconButton(onClick = { expanded = !expanded }) {
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Выбрать модель"
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .heightIn(max = 360.dp)
        ) {
            combinedOptions.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                text = option.id,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (option.id == value) FontWeight.Bold else FontWeight.Medium,
                                color = if (option.id == value) AccentBlue else MaterialTheme.colorScheme.onSurface
                            )
                            if (option.subtitle.isNotBlank()) {
                                Text(
                                    text = option.subtitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary
                                )
                            }
                        }
                    },
                    onClick = {
                        onValueChange(option.id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun ApiKeyHelpDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    fun openUrl(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
            Toast.makeText(context, url, Toast.LENGTH_LONG).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Как получить API-ключи") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HelpProviderCard(
                    title = "1. Google Gemini (AI Studio)",
                    steps = "Откройте Google AI Studio → войдите в Google-аккаунт → нажмите «Get API key» → «Create API key». Поддерживает большой контекст (1M токенов), фото, PDF и голосовые .ogg.",
                    buttonLabel = "Открыть aistudio.google.com",
                    onClick = { openUrl("https://aistudio.google.com/apikey") }
                )
                HelpProviderCard(
                    title = "2. OpenAI (официальный API)",
                    steps = "Откройте OpenAI Platform → API Keys → «Create new secret key» (начинается с sk-...). Для работы требуется пополненный баланс API Billing (отдельно от подписки ChatGPT Plus).",
                    buttonLabel = "Открыть platform.openai.com",
                    onClick = { openUrl("https://platform.openai.com/api-keys") }
                )
                HelpProviderCard(
                    title = "3. OpenRouter (единый ключ к сотням моделей)",
                    steps = "Выберите провайдер «OpenAI / Compat», укажите Base URL: https://openrouter.ai/api/v1 и вставьте ключ с openrouter.ai. Нажмите 🔄 в поле модели, чтобы подтянуть весь список моделей.",
                    buttonLabel = "Открыть openrouter.ai/keys",
                    onClick = { openUrl("https://openrouter.ai/keys") }
                )
                HelpProviderCard(
                    title = "4. Telegram (api_id и api_hash)",
                    steps = "Зайдите на my.telegram.org по номеру телефона → «API development tools» → создайте приложение с любым названием и скопируйте числовой api_id и строку api_hash.",
                    buttonLabel = "Открыть my.telegram.org",
                    onClick = { openUrl("https://my.telegram.org") }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Понятно")
            }
        }
    )
}

@Composable
private fun HelpProviderCard(
    title: String,
    steps: String,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = AccentBlue)
            Text(text = steps, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            OutlinedButton(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(buttonLabel)
            }
        }
    }
}

package com.tgaiclient.ui.auth

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.tgaiclient.BuildConfig
import com.tgaiclient.tdlib.AuthUiState
import com.tgaiclient.ui.components.ApiKeyHelpDialog
import com.tgaiclient.ui.theme.AccentBlue
import com.tgaiclient.ui.theme.DangerRed
import com.tgaiclient.ui.theme.StealthGreen
import com.tgaiclient.ui.theme.SurfaceDark
import com.tgaiclient.ui.theme.TextSecondary

@Composable
fun AuthScreen(viewModel: AuthViewModel) {
    val context = LocalContext.current
    val authState by viewModel.authState.collectAsState()
    val authError by viewModel.authError.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val isSubmitting by viewModel.isSubmitting.collectAsState()

    var apiIdInput by rememberSaveable {
        mutableStateOf(if (settings.apiId > 0) settings.apiId.toString() else "")
    }
    var apiHashInput by rememberSaveable { mutableStateOf(settings.apiHash) }

    LaunchedEffect(settings.apiId, settings.apiHash) {
        if (settings.apiId > 0 && apiIdInput.isBlank()) apiIdInput = settings.apiId.toString()
        if (settings.apiHash.isNotBlank() && apiHashInput.isBlank()) apiHashInput = settings.apiHash
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.restoreBackupFromUri(
                uri = uri,
                onSuccess = { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() },
                onError = { err -> Toast.makeText(context, err, Toast.LENGTH_LONG).show() }
            )
        }
    }
    var showApiHash by rememberSaveable { mutableStateOf(false) }

    var phoneInput by rememberSaveable { mutableStateOf("") }
    var codeInput by rememberSaveable { mutableStateOf("") }
    var passwordInput by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var showHelpDialog by rememberSaveable { mutableStateOf(false) }
    var localValidationError by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.Shield,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(56.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "TG AI Client v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Приватная индексация без статуса прочтения",
                style = MaterialTheme.typography.bodyMedium,
                color = StealthGreen
            )
            Spacer(modifier = Modifier.height(24.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (val state = authState) {
                        is AuthUiState.NeedApiCredentials -> {
                            Text(
                                text = "Шаг 1: Ключи Telegram API",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Получите api_id и api_hash на my.telegram.org (API development tools). Ключи хранятся только локально в зашифрованном хранилище.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            OutlinedTextField(
                                value = apiIdInput,
                                onValueChange = {
                                    apiIdInput = it.filter { ch -> ch.isDigit() }
                                    localValidationError = null
                                },
                                label = { Text("api_id") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = apiHashInput,
                                onValueChange = {
                                    apiHashInput = it.trim()
                                    localValidationError = null
                                },
                                label = { Text("api_hash") },
                                singleLine = true,
                                visualTransformation = if (showApiHash) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { showApiHash = !showApiHash }) {
                                        Icon(
                                            imageVector = if (showApiHash) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = null
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    val parsed = apiIdInput.toIntOrNull()
                                    if (parsed == null || parsed <= 0) {
                                        localValidationError = "Введите корректный числовой api_id"
                                    } else if (apiHashInput.trim().length < 16) {
                                        localValidationError = "Введите корректный api_hash (обычно 32 символа)"
                                    } else {
                                        localValidationError = null
                                        viewModel.submitCredentials(apiIdInput, apiHashInput)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Продолжить")
                            }
                            OutlinedButton(
                                onClick = {
                                    restoreBackupLauncher.launch(
                                        arrayOf("application/zip", "application/json", "*/*")
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Восстановить из бэкапа (.zip / .json)")
                            }
                            TextButton(
                                onClick = { showHelpDialog = true },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text("Справка: как получить api_id, api_hash и AI-ключи")
                            }
                        }

                        is AuthUiState.Initializing,
                        is AuthUiState.LoggingOut -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = if (state is AuthUiState.LoggingOut) {
                                        "Завершение сессии..."
                                    } else {
                                        "Подключение к Telegram (TDLib)..."
                                    },
                                    color = TextSecondary
                                )
                            }
                        }

                        is AuthUiState.WaitPhoneNumber -> {
                            Text(
                                text = "Вход в Telegram",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Введите номер телефона в международном формате (например, +79991234567).",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            OutlinedTextField(
                                value = phoneInput,
                                onValueChange = {
                                    phoneInput = it
                                    viewModel.clearError()
                                },
                                label = { Text("Номер телефона") },
                                placeholder = { Text("+79991234567") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { viewModel.submitPhone(phoneInput) },
                                enabled = !isSubmitting && phoneInput.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isSubmitting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text("Отправить код")
                                }
                            }
                            TextButton(
                                onClick = { viewModel.resetCredentials() },
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text("Изменить api_id / api_hash")
                            }
                        }

                        is AuthUiState.WaitCode -> {
                            Text(
                                text = "Код подтверждения",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = buildString {
                                    append("Введите код, отправленный в Telegram или по SMS.")
                                    if (!state.deliveryHint.isNullOrBlank()) {
                                        append(" (${state.deliveryHint})")
                                    }
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            OutlinedTextField(
                                value = codeInput,
                                onValueChange = {
                                    codeInput = it.filter { ch -> ch.isDigit() }
                                    viewModel.clearError()
                                },
                                label = { Text("Код подтверждения") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { viewModel.submitCode(codeInput) },
                                enabled = !isSubmitting && codeInput.length >= 4,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isSubmitting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text("Подтвердить")
                                }
                            }
                        }

                        is AuthUiState.WaitPassword -> {
                            Text(
                                text = "Облачный пароль (2FA)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (!state.passwordHint.isNullOrBlank()) {
                                    "Подсказка: ${state.passwordHint}"
                                } else {
                                    "Введите пароль двухфакторной аутентификации."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            OutlinedTextField(
                                value = passwordInput,
                                onValueChange = {
                                    passwordInput = it
                                    viewModel.clearError()
                                },
                                label = { Text("Облачный пароль") },
                                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                                singleLine = true,
                                visualTransformation = if (showPassword) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { showPassword = !showPassword }) {
                                        Icon(
                                            imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = null
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { viewModel.submitPassword(passwordInput) },
                                enabled = !isSubmitting && passwordInput.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isSubmitting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text("Войти")
                                }
                            }
                        }

                        is AuthUiState.Error -> {
                            Text(
                                text = "Ошибка инициализации",
                                style = MaterialTheme.typography.titleMedium,
                                color = DangerRed
                            )
                            Text(text = state.message, color = TextSecondary)
                            Button(
                                onClick = { viewModel.resetCredentials() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Сбросить ключи и повторить")
                            }
                        }

                        is AuthUiState.Ready -> {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                        }
                    }

                    val displayedError = localValidationError ?: authError
                    if (!displayedError.isNullOrBlank()) {
                        Text(
                            text = displayedError,
                            color = DangerRed,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }

    if (showHelpDialog) {
        ApiKeyHelpDialog(onDismiss = { showHelpDialog = false })
    }
}

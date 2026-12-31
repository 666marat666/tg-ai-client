package com.tgaiclient.ai

import android.util.Base64
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.prefs.AiProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class AiAnalysisRequest(
    val provider: AiProvider,
    val apiKey: String,
    val model: String,
    val openAiBaseUrl: String,
    val userPrompt: String,
    val chatTitle: String,
    val messagesChronological: List<MessageEntity>,
    val attachGeminiMedia: Boolean = false,
    val maxGeminiMediaFiles: Int = 8,
    val systemInstruction: String? = null,
    val useExplicitRoleLabels: Boolean = false
)

data class AiAnalysisResult(
    val responseText: String,
    val attachedMediaCount: Int = 0
)

class AiClient {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(240, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun analyze(request: AiAnalysisRequest): AiAnalysisResult = withContext(Dispatchers.IO) {
        if (request.messagesChronological.isEmpty()) {
            throw IllegalArgumentException("Нет проиндексированных сообщений для анализа. Сначала выполните синхронизацию чата.")
        }
        val prompt = request.userPrompt.trim()
        if (prompt.isEmpty()) {
            throw IllegalArgumentException("Введите промпт или выберите один из пресетов.")
        }
        val model = request.model.trim()
        if (model.isEmpty()) {
            throw IllegalArgumentException("Укажите название модели AI.")
        }

        val transcript = if (request.useExplicitRoleLabels) {
            TranscriptFormatter.formatRoleExplicitTranscript(request.messagesChronological)
        } else {
            TranscriptFormatter.formatTranscript(request.messagesChronological)
        }
        val combinedInstruction = buildString {
            appendLine("Чат (собеседник): ${request.chatTitle}")
            appendLine("Количество сообщений в контексте: ${request.messagesChronological.size}")
            appendLine()
            appendLine("История переписки (хронологический порядок, от старых к новым):")
            appendLine(transcript)
            appendLine()
            appendLine("Инструкция:")
            appendLine(prompt)
        }

        when (request.provider) {
            AiProvider.GEMINI -> callGemini(
                apiKey = request.apiKey.trim(),
                model = model,
                systemInstruction = request.systemInstruction,
                instructionText = combinedInstruction,
                messages = request.messagesChronological,
                attachMedia = request.attachGeminiMedia,
                maxMediaFiles = request.maxGeminiMediaFiles
            )

            AiProvider.OPENAI -> callOpenAiCompatible(
                apiKey = request.apiKey.trim(),
                baseUrl = request.openAiBaseUrl.trim().trimEnd('/'),
                model = model,
                systemInstruction = request.systemInstruction,
                instructionText = combinedInstruction
            )
        }
    }

    /**
     * Fetches live model IDs available to the user's API key from Google AI Studio or an OpenAI-compatible server.
     */
    suspend fun fetchAvailableModels(
        provider: AiProvider,
        apiKey: String,
        openAiBaseUrl: String
    ): List<AiModelOption> = withContext(Dispatchers.IO) {
        when (provider) {
            AiProvider.GEMINI -> {
                val key = apiKey.trim()
                if (key.isEmpty()) {
                    throw IllegalArgumentException("Сначала введите API-ключ Gemini, чтобы загрузить список моделей.")
                }
                val encodedKey = URLEncoder.encode(key, "UTF-8")
                val url = "https://generativelanguage.googleapis.com/v1beta/models?key=$encodedKey"
                val req = Request.Builder().url(url).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = extractErrorMessage(body) ?: "HTTP ${resp.code}"
                        throw IllegalStateException("Ошибка загрузки моделей Gemini: $err")
                    }
                    val root = json.parseToJsonElement(body).jsonObject
                    val models = root["models"]?.jsonArray.orEmpty()
                    models.mapNotNull { elem ->
                        val obj = elem.jsonObject
                        val methods = obj["supportedGenerationMethods"]?.jsonArray
                            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                            .orEmpty()
                        if (methods.isNotEmpty() && "generateContent" !in methods) {
                            return@mapNotNull null
                        }
                        val rawName = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                        val id = rawName.removePrefix("models/")
                        val displayName = obj["displayName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        AiModelOption(id = id, subtitle = displayName)
                    }.sortedByDescending { it.id }
                }
            }

            AiProvider.OPENAI -> {
                val cleanBase = openAiBaseUrl.trim().ifBlank { "https://api.openai.com/v1" }
                    .trimEnd('/')
                    .removeSuffix("/chat/completions")
                val url = "$cleanBase/models"
                val builder = Request.Builder().url(url).get()
                if (apiKey.isNotBlank()) {
                    builder.header("Authorization", "Bearer ${apiKey.trim()}")
                }
                httpClient.newCall(builder.build()).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = extractErrorMessage(body) ?: "HTTP ${resp.code}"
                        throw IllegalStateException("Ошибка загрузки моделей: $err")
                    }
                    val root = json.parseToJsonElement(body).jsonObject
                    val data = root["data"]?.jsonArray.orEmpty()
                    data.mapNotNull { elem ->
                        val obj = elem.jsonObject
                        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                        val name = obj["name"]?.jsonPrimitive?.contentOrNull
                            ?: obj["owned_by"]?.jsonPrimitive?.contentOrNull
                            .orEmpty()
                        AiModelOption(id = id, subtitle = name)
                    }.sortedBy { it.id }
                }
            }
        }
    }

    /**
     * Stealth Voice / Audio / VideoNote / Photo Intelligence for a single message media file.
     * Analyzes transcript, meaning, vocal tone/emotions/hesitations/bluff (for voice/audio) or image details (for photo).
     */
    suspend fun analyzeSingleMediaFile(
        provider: AiProvider,
        apiKey: String,
        model: String,
        openAiBaseUrl: String,
        chatTitle: String,
        targetMessage: MessageEntity,
        mediaFile: File,
        recentContext: List<MessageEntity>
    ): String = withContext(Dispatchers.IO) {
        if (!mediaFile.exists() || mediaFile.length() <= 0L) {
            throw IllegalArgumentException("Медиафайл не найден на устройстве.")
        }
        if (mediaFile.length() > 18L * 1024 * 1024) {
            throw IllegalArgumentException("Файл слишком большой для inline-разбора (>18 МБ).")
        }

        val mime = resolveMultimodalMime(mediaFile.name, targetMessage.mediaType)
            ?: throw IllegalArgumentException("Формат файла (${mediaFile.extension}) не поддерживается для мультимодального разбора.")
        val bytes = mediaFile.readBytes()
        val base64Data = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val isAudioOrVideo = mime.startsWith("audio/") || mime.startsWith("video/")

        val contextBlock = if (recentContext.isNotEmpty()) {
            "Контекст последних сообщений чата «$chatTitle»:\n" +
                TranscriptFormatter.formatRoleExplicitTranscript(recentContext)
        } else {
            "Чат: $chatTitle"
        }

        val analysisInstruction = if (isAudioOrVideo) {
            buildString {
                appendLine(contextBlock)
                appendLine()
                appendLine("Разбери прикреплённое голосовое/аудио сообщение (${TranscriptFormatter.formatRoleExplicitLine(targetMessage)}) максимально подробно на русском языке по структуре:")
                appendLine("### 1. Суть в 2 строках")
                appendLine("Краткая выжимка, чего на самом деле хочет отправитель.")
                appendLine("### 2. Дословная расшифровка")
                appendLine("Точный текст сказанного.")
                appendLine("### 3. Интонация, эмоции и детектор блефа")
                appendLine("Разбери темп речи, уверенность/нервозность, паузы, вздохи, давление, скрытые сомнения или манипуляции на конкретных фразах.")
                appendLine("### 4. Рекомендация по позиции")
                append("Как выгоднее всего отреагировать с сохранением рычага и границ.")
            }
        } else {
            buildString {
                appendLine(contextBlock)
                appendLine()
                appendLine("Разбери прикреплённое изображение к сообщению (${TranscriptFormatter.formatRoleExplicitLine(targetMessage)}) на русском языке:")
                appendLine("1. Что именно изображено / какой текст есть на скриншоте или фото.")
                appendLine("2. Смысл и подтекст в рамках текущей переписки.")
                append("3. На какие детали стоит обратить внимание перед ответом.")
            }
        }

        when (provider) {
            AiProvider.GEMINI -> {
                if (apiKey.isBlank()) {
                    throw IllegalArgumentException("Укажите API-ключ Google AI Studio (Gemini) для разбора медиа.")
                }
                val payload = buildJsonObject {
                    put("contents", buildJsonArray {
                        add(buildJsonObject {
                            put("role", "user")
                            put("parts", buildJsonArray {
                                add(buildJsonObject { put("text", analysisInstruction) })
                                add(buildJsonObject {
                                    put("inline_data", buildJsonObject {
                                        put("mime_type", mime)
                                        put("data", base64Data)
                                    })
                                })
                            })
                        })
                    })
                    put("generationConfig", buildJsonObject { put("temperature", 0.3) })
                }
                executeGeminiPayload(apiKey.trim(), model.trim(), payload, attachedCount = 1).responseText
            }

            AiProvider.OPENAI -> {
                if (isAudioOrVideo) {
                    throw IllegalArgumentException(
                        "Прямой аудио-разбор интонации (.ogg/.mp4) поддерживается через Google Gemini. Добавьте ключ Gemini в Настройках или переключите провайдер на Gemini."
                    )
                }
                val cleanBase = openAiBaseUrl.trim().ifBlank { "https://api.openai.com/v1" }.trimEnd('/')
                val url = if (cleanBase.endsWith("/chat/completions")) cleanBase else "$cleanBase/chat/completions"
                val payload = buildJsonObject {
                    put("model", model.trim())
                    put("messages", buildJsonArray {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", buildJsonArray {
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", analysisInstruction)
                                })
                                add(buildJsonObject {
                                    put("type", "image_url")
                                    put("image_url", buildJsonObject {
                                        put("url", "data:$mime;base64,$base64Data")
                                    })
                                })
                            })
                        })
                    })
                }
                executeOpenAiPayload(apiKey.trim(), url, payload, allowRetryWithoutTemp = false).responseText
            }
        }
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        systemInstruction: String?,
        instructionText: String,
        messages: List<MessageEntity>,
        attachMedia: Boolean,
        maxMediaFiles: Int
    ): AiAnalysisResult {
        if (apiKey.isEmpty()) {
            throw IllegalArgumentException("Укажите API-ключ Google AI Studio (Gemini).")
        }

        val attachedFiles = if (attachMedia) {
            selectGeminiMediaAttachments(messages, maxMediaFiles)
        } else {
            emptyList()
        }

        val payload = buildJsonObject {
            if (!systemInstruction.isNullOrBlank()) {
                put("systemInstruction", buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", systemInstruction)
                        })
                    })
                })
            }
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", instructionText)
                        })
                        for (item in attachedFiles) {
                            add(buildJsonObject {
                                put(
                                    "text",
                                    "Вложение (${item.mimeType}) к сообщению ${TranscriptFormatter.formatLine(item.message)}:"
                                )
                            })
                            add(buildJsonObject {
                                put("inline_data", buildJsonObject {
                                    put("mime_type", item.mimeType)
                                    put("data", Base64.encodeToString(item.bytes, Base64.NO_WRAP))
                                })
                            })
                        }
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", 0.4)
            })
        }

        return executeGeminiPayload(apiKey, model, payload, attachedFiles.size)
    }

    private fun executeGeminiPayload(
        apiKey: String,
        model: String,
        payload: JsonObject,
        attachedCount: Int
    ): AiAnalysisResult {
        val encodedModel = URLEncoder.encode(model, "UTF-8")
        val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$encodedModel:generateContent?key=$encodedKey"

        val httpReq = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(httpReq).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val errMsg = extractErrorMessage(bodyStr) ?: "HTTP ${response.code}: ${response.message}"
                throw IllegalStateException("Ошибка Gemini API: $errMsg")
            }

            val root = json.parseToJsonElement(bodyStr).jsonObject
            val candidates = root["candidates"]?.jsonArray
            if (candidates.isNullOrEmpty()) {
                val blockReason = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.contentOrNull
                throw IllegalStateException(
                    "Gemini вернул пустой ответ" + (blockReason?.let { " (причина: $it)" } ?: "")
                )
            }
            val parts = candidates[0].jsonObject["content"]?.jsonObject?.get("parts")?.jsonArray
            val text = parts
                ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                ?.joinToString("\n")
                .orEmpty()
                .trim()

            if (text.isEmpty()) {
                throw IllegalStateException("Gemini вернул ответ без текстового содержимого.")
            }

            return AiAnalysisResult(
                responseText = text,
                attachedMediaCount = attachedCount
            )
        }
    }

    private fun callOpenAiCompatible(
        apiKey: String,
        baseUrl: String,
        model: String,
        systemInstruction: String?,
        instructionText: String
    ): AiAnalysisResult {
        val cleanBase = baseUrl.ifBlank { "https://api.openai.com/v1" }.trimEnd('/')
        val url = if (cleanBase.endsWith("/chat/completions")) {
            cleanBase
        } else {
            "$cleanBase/chat/completions"
        }

        val resolvedSystem = systemInstruction?.takeIf { it.isNotBlank() }
            ?: "Ты — аналитический ассистент, помогающий пользователю разбирать личную историю переписки из Telegram. Отвечай чётко, структурно и по делу."

        fun buildPayload(includeTemperature: Boolean): JsonObject = buildJsonObject {
            put("model", model)
            if (includeTemperature) {
                put("temperature", 0.4)
            }
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", resolvedSystem)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", instructionText)
                })
            })
        }

        return try {
            executeOpenAiPayload(
                apiKey = apiKey,
                url = url,
                payload = buildPayload(includeTemperature = true),
                allowRetryWithoutTemp = true,
                fallbackPayloadProvider = { buildPayload(includeTemperature = false) }
            )
        } catch (e: Exception) {
            throw e
        }
    }

    private fun executeOpenAiPayload(
        apiKey: String,
        url: String,
        payload: JsonObject,
        allowRetryWithoutTemp: Boolean,
        fallbackPayloadProvider: (() -> JsonObject)? = null
    ): AiAnalysisResult {
        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMediaType))

        if (apiKey.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                // Reasoning models sometimes reject temperature != 1; retry automatically without temperature
                if (allowRetryWithoutTemp &&
                    response.code == 400 &&
                    bodyStr.contains("temperature", ignoreCase = true) &&
                    fallbackPayloadProvider != null
                ) {
                    return executeOpenAiPayload(
                        apiKey = apiKey,
                        url = url,
                        payload = fallbackPayloadProvider(),
                        allowRetryWithoutTemp = false
                    )
                }
                val errMsg = extractErrorMessage(bodyStr) ?: "HTTP ${response.code}: ${response.message}"
                throw IllegalStateException("Ошибка OpenAI API: $errMsg")
            }

            val root = json.parseToJsonElement(bodyStr).jsonObject
            val choices = root["choices"]?.jsonArray
            if (choices.isNullOrEmpty()) {
                throw IllegalStateException("AI-сервер вернул пустой список choices.")
            }
            val messageObj = choices[0].jsonObject["message"]?.jsonObject
            val contentElem = messageObj?.get("content")
            val text = when (contentElem) {
                is JsonPrimitive -> contentElem.contentOrNull.orEmpty()
                is JsonArray -> contentElem.mapNotNull {
                    it.jsonObject["text"]?.jsonPrimitive?.contentOrNull
                }.joinToString("\n")
                else -> ""
            }.trim()

            if (text.isEmpty()) {
                throw IllegalStateException("AI-сервер вернул пустой текст ответа.")
            }

            return AiAnalysisResult(responseText = text, attachedMediaCount = 0)
        }
    }

    private data class MediaAttachment(
        val message: MessageEntity,
        val mimeType: String,
        val bytes: ByteArray
    )

    private fun selectGeminiMediaAttachments(
        messages: List<MessageEntity>,
        maxFiles: Int,
        maxTotalBytes: Long = 14L * 1024 * 1024
    ): List<MediaAttachment> {
        val selected = mutableListOf<MediaAttachment>()
        var runningBytes = 0L

        for (msg in messages.asReversed()) {
            if (selected.size >= maxFiles) break
            val path = msg.mediaLocalPath ?: continue
            val file = File(path)
            if (!file.exists() || !file.isFile) continue
            val mime = supportedGeminiMimeType(file.name) ?: continue
            val len = file.length()
            if (len <= 0L || len > 8L * 1024 * 1024) continue
            if (runningBytes + len > maxTotalBytes) continue

            try {
                val bytes = file.readBytes()
                selected += MediaAttachment(msg, mime, bytes)
                runningBytes += bytes.size
            } catch (_: Throwable) {
            }
        }
        return selected.asReversed()
    }

    private fun supportedGeminiMimeType(fileName: String): String? {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "ogg", "oga", "opus" -> "audio/ogg"
            "mp3" -> "audio/mp3"
            "m4a", "aac" -> "audio/aac"
            "wav" -> "audio/wav"
            else -> null
        }
    }

    private fun resolveMultimodalMime(fileName: String, mediaType: String?): String? {
        supportedGeminiMimeType(fileName)?.let { return it }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext == "mp4") return "video/mp4"
        return when (mediaType) {
            "voice" -> "audio/ogg"
            "audio" -> "audio/mp3"
            "video_note", "video" -> "video/mp4"
            "photo" -> "image/jpeg"
            else -> null
        }
    }

    private fun extractErrorMessage(body: String): String? {
        if (body.isBlank()) return null
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val err = root["error"]
            when (err) {
                is JsonObject -> err["message"]?.jsonPrimitive?.contentOrNull
                is JsonPrimitive -> err.contentOrNull
                else -> root["message"]?.jsonPrimitive?.contentOrNull
            }
        } catch (_: Throwable) {
            body.take(240)
        }
    }
}

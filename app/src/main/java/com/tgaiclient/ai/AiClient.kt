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
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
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
                attachedMediaCount = attachedFiles.size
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

        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0.4)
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

        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMediaType))

        if (apiKey.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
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

        // Iterate from newest to oldest so we include the most recent voice notes & photos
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

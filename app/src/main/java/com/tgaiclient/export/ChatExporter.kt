package com.tgaiclient.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.tgaiclient.ai.TranscriptFormatter
import com.tgaiclient.data.db.ChatEntity
import com.tgaiclient.data.db.MessageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ExportFormat(val ext: String, val mimeType: String) {
    TXT("txt", "text/plain"),
    JSON("json", "application/json")
}

@Serializable
private data class ExportPayload(
    val chatId: Long,
    val chatTitle: String,
    val chatType: String,
    val exportedAtEpochSec: Long,
    val messageCount: Int,
    val messages: List<ExportedMessage>
)

@Serializable
private data class ExportedMessage(
    val id: Long,
    val date: String,
    val dateEpochSec: Long,
    val senderId: Long?,
    val senderName: String,
    val isOutgoing: Boolean,
    val text: String,
    val replyToMsgId: Long?,
    val mediaType: String?,
    val mediaLocalPath: String?
)

object ChatExporter {
    private val prettyJson = Json { prettyPrint = true }

    suspend fun exportAndCreateShareIntent(
        context: Context,
        chat: ChatEntity,
        messagesAsc: List<MessageEntity>,
        format: ExportFormat
    ): Intent = withContext(Dispatchers.IO) {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeTitle = chat.title
            .replace(Regex("[^\\p{L}\\p{N}_-]+"), "_")
            .trim('_')
            .take(36)
            .ifBlank { "chat_${chat.id}" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(exportDir, "${safeTitle}_${stamp}.${format.ext}")

        when (format) {
            ExportFormat.TXT -> {
                val content = buildString {
                    appendLine("# Чат: ${chat.title}")
                    appendLine("# Тип: ${chat.chatType}")
                    appendLine("# Сообщений: ${messagesAsc.size}")
                    appendLine()
                    append(TranscriptFormatter.formatTranscript(messagesAsc))
                }
                outFile.writeText(content, Charsets.UTF_8)
            }

            ExportFormat.JSON -> {
                val payload = ExportPayload(
                    chatId = chat.id,
                    chatTitle = chat.title,
                    chatType = chat.chatType,
                    exportedAtEpochSec = System.currentTimeMillis() / 1000L,
                    messageCount = messagesAsc.size,
                    messages = messagesAsc.map { m ->
                        ExportedMessage(
                            id = m.id,
                            date = TranscriptFormatter.formatTimestamp(m.dateEpochSec),
                            dateEpochSec = m.dateEpochSec,
                            senderId = m.senderId,
                            senderName = if (m.isOutgoing) "Я" else m.senderName,
                            isOutgoing = m.isOutgoing,
                            text = m.text,
                            replyToMsgId = m.replyToMsgId,
                            mediaType = m.mediaType,
                            mediaLocalPath = m.mediaLocalPath
                        )
                    }
                )
                outFile.writeText(prettyJson.encodeToString(payload), Charsets.UTF_8)
            }
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Экспорт чата: ${chat.title}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Intent.createChooser(shareIntent, "Экспорт чата (${format.ext.uppercase()})")
    }

    fun createOpenMediaIntent(context: Context, localPath: String): Intent? {
        val file = File(localPath)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val mime = when (file.extension.lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "ogg", "oga", "opus" -> "audio/ogg"
            "mp3" -> "audio/mpeg"
            "mp4" -> "video/mp4"
            "pdf" -> "application/pdf"
            else -> "*/*"
        }
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

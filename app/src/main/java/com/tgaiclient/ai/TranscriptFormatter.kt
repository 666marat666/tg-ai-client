package com.tgaiclient.ai

import com.tgaiclient.data.db.MessageEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class AiPromptPreset(
    val title: String,
    val prompt: String
) {
    SUMMARY(
        title = "Резюме",
        prompt = "Сделай краткую структурированную выжимку переписки: главные темы, ключевые факты и основные итоги. Отвечай на русском языке."
    ),
    AGREEMENTS(
        title = "Договорённости",
        prompt = "Выдели все договорённости, обещания, задачи, дедлайны и открытые вопросы из этой переписки. Укажи, кто и за что отвечает. Отвечай на русском языке."
    ),
    TONE_ANALYSIS(
        title = "Анализ тона",
        prompt = "Проанализируй эмоциональную динамику переписки, тон участников, противоречия и возможные скрытые смыслы. Подкрепи ключевые наблюдения короткими точными цитатами. Отвечай на русском языке."
    ),
    REPLY_DRAFT(
        title = "Черновик ответа",
        prompt = "Напиши естественный, лаконичный и уместный ответ от моего лица на последние сообщения собеседника, сохраняя стиль переписки. Верни только готовый текст ответа без пояснений и кавычек."
    )
}

object TranscriptFormatter {
    private val formatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())

    fun formatTimestamp(epochSec: Long): String {
        return formatter.format(Instant.ofEpochSecond(epochSec))
    }

    fun formatLine(message: MessageEntity): String {
        val ts = formatTimestamp(message.dateEpochSec)
        val sender = if (message.isOutgoing) "Я" else message.senderName.ifBlank { "Собеседник" }
        val cleanText = message.text.trim()
        val mediaTag = message.mediaType?.let { "[media: $it]" }.orEmpty()
        val body = when {
            cleanText.isNotEmpty() && mediaTag.isNotEmpty() -> "$cleanText $mediaTag"
            cleanText.isNotEmpty() -> cleanText
            mediaTag.isNotEmpty() -> mediaTag
            else -> "[пустое сообщение]"
        }
        return "[$ts] $sender: $body"
    }

    fun formatTranscript(messagesChronological: List<MessageEntity>): String {
        return messagesChronological.joinToString("\n") { formatLine(it) }
    }
}

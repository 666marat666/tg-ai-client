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

    fun formatTimeOnly(epochSec: Long): String {
        return DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochSecond(epochSec))
    }

    fun buildFastReplyPrompt(
        customInstructions: String,
        matchMyStyle: Boolean,
        replyToMessage: MessageEntity?,
        roughDraftNote: String?
    ): String {
        return buildString {
            appendLine("Твоя задача — написать ОДИН готовый ответ от моего лица («Я») для отправки в этот Telegram-чат.")
            appendLine()
            appendLine("Моя цель и правила для этого собеседника:")
            appendLine(customInstructions.trim())

            if (matchMyStyle) {
                appendLine()
                appendLine(
                    "Стиль: внимательно изучи мои предыдущие сообщения (помеченные как «Я:») в переписке ниже и точно повтори мой стиль письма — длину фраз, язык, степень формальности, пунктуацию, регистр и привычку (или её отсутствие) использовать эмодзи. Ответ должен звучать максимально естественно, как будто написал именно я."
                )
            }

            if (replyToMessage != null) {
                appendLine()
                appendLine("Ответ адресуется конкретно на это сообщение:")
                appendLine(formatLine(replyToMessage))
            }

            val note = roughDraftNote?.trim().orEmpty()
            if (note.isNotEmpty()) {
                appendLine()
                appendLine("Мой черновой тезис / направление ответа (перефразируй и доведи до идеала с учётом цели и стиля):")
                appendLine(note)
            }

            appendLine()
            append("Формат вывода: верни ТОЛЬКО готовый текст сообщения для отправки. Без кавычек, без пояснений, без префиксов вроде «Ответ:» и без вариантов.")
        }
    }
}

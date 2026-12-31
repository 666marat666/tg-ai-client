package com.tgaiclient.ai

import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.db.PromptAttachmentEntity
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

    fun formatRoleExplicitLine(message: MessageEntity): String {
        val ts = formatTimestamp(message.dateEpochSec)
        val roleTag = if (message.isOutgoing) {
            "Я (ВЛАДЕЛЕЦ АККАУНТА — ПИСАТЬ ОТ ЭТОГО ЛИЦА)"
        } else {
            "СОБЕСЕДНИК (${message.senderName.ifBlank { "Собеседник" }})"
        }
        val cleanText = message.text.trim()
        val mediaTag = message.mediaType?.let { "[media: $it]" }.orEmpty()
        val body = when {
            cleanText.isNotEmpty() && mediaTag.isNotEmpty() -> "$cleanText $mediaTag"
            cleanText.isNotEmpty() -> cleanText
            mediaTag.isNotEmpty() -> mediaTag
            else -> "[пустое сообщение]"
        }
        return "[$ts] [$roleTag]: $body"
    }

    fun formatTranscript(messagesChronological: List<MessageEntity>): String {
        return messagesChronological.joinToString("\n") { formatLine(it) }
    }

    fun formatRoleExplicitTranscript(messagesChronological: List<MessageEntity>): String {
        return messagesChronological.joinToString("\n") { formatRoleExplicitLine(it) }
    }

    fun formatTimeOnly(epochSec: Long): String {
        return DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochSecond(epochSec))
    }

    fun buildFastReplySystemInstruction(): String {
        return buildString {
            appendLine("Ты — личный ghostwriter владельца Telegram-аккаунта (помеченного в истории как «Я (ВЛАДЕЛЕЦ АККАУНТА)»).")
            appendLine("Твоя ЕДИНСТВЕННАЯ роль — сгенерировать следующее исходящее сообщение, которое ВЛАДЕЛЕЦ АККАУНТА («Я») отправит своему СОБЕСЕДНИКУ.")
            appendLine("СТРОГИЙ ЗАПРЕТ: НИКОГДА не пиши от лица собеседника! Никогда не отвечай владельцу аккаунта на его же собственные сообщения и не задавай ему вопросы о том, что он сам только что рассказал.")
            append("Возвращай ТОЛЬКО чистый текст одного сообщения для отправки, без кавычек, без префиксов и без пояснений.")
        }
    }

    fun formatAttachmentsContext(
        promptAttachments: List<PromptAttachmentEntity>,
        maxTotalChars: Int = 120_000
    ): String {
        if (promptAttachments.isEmpty()) return ""
        return buildString {
            appendLine("=== ПРИКРЕПЛЁННЫЕ ФАЙЛЫ И СПРАВОЧНЫЕ МАТЕРИАЛЫ ===")
            var remainingChars = maxTotalChars
            for (att in promptAttachments) {
                if (remainingChars <= 200) break
                val chunk = att.extractedText.trim().take(remainingChars)
                if (chunk.isNotEmpty()) {
                    appendLine("--- Файл: ${att.fileName} ---")
                    appendLine(chunk)
                    appendLine("--- Конец файла: ${att.fileName} ---")
                    remainingChars -= chunk.length
                }
            }
            append("Учитывай факты, правила, условия и формулировки из прикреплённых файлов выше, если они релевантны задаче.")
        }
    }

    fun buildFastReplyPrompt(
        customInstructions: String,
        matchMyStyle: Boolean,
        messagesChronological: List<MessageEntity>,
        replyToMessage: MessageEntity?,
        roughDraftNote: String?,
        promptAttachments: List<PromptAttachmentEntity> = emptyList(),
        dossierMarkdown: String? = null
    ): String {
        val trailingOwnCount = messagesChronological
            .asReversed()
            .takeWhile { it.isOutgoing }
            .size
        val lastPeerMessages = messagesChronological
            .filter { !it.isOutgoing }
            .takeLast(3)

        return buildString {
            appendLine("Напиши ОДНО исходящее сообщение от лица «Я (ВЛАДЕЛЕЦ АККАУНТА)» для отправки СОБЕСЕДНИКУ.")
            appendLine()
            appendLine("Моя цель и правила для этого собеседника (кастомный промпт):")
            appendLine(customInstructions.trim())

            if (!dossierMarkdown.isNullOrBlank()) {
                appendLine()
                appendLine("=== ДОСЬЕ НА СОБЕСЕДНИКА (ХАРАКТЕР, ПРИВЫЧКИ, ТРИГГЕРЫ, ФАКТЫ) ===")
                appendLine(dossierMarkdown.trim().take(20_000))
                appendLine("=== КОНЕЦ ДОСЬЕ ===")
            }

            val attachmentsBlock = formatAttachmentsContext(promptAttachments)
            if (attachmentsBlock.isNotEmpty()) {
                appendLine()
                appendLine(attachmentsBlock)
            }

            if (matchMyStyle) {
                appendLine()
                appendLine(
                    "Стиль: скопируй манеру письма именно из сообщений «Я (ВЛАДЕЛЕЦ АККАУНТА)» — длину фраз, язык, степень формальности, пунктуацию, регистр и эмодзи. НЕ копируй стиль собеседника."
                )
            }

            if (replyToMessage != null) {
                appendLine()
                appendLine("Я явно отвечаю (reply) на конкретное сообщение:")
                appendLine(formatRoleExplicitLine(replyToMessage))
            }

            if (trailingOwnCount > 0) {
                appendLine()
                appendLine(
                    "ВАЖНО (НЕ ПЕРЕПУТАЙ РОЛИ!): Последние $trailingOwnCount сообщ. в переписке уже отправлены МНОЙ («Я»), и собеседник на них ещё НЕ ответил. " +
                        "НЕ пиши ответ собеседника мне! Напиши МОЁ следующее сообщение (дополнение, развитие моей мысли или мягкий пинг собеседнику) от лица «Я»."
                )
            } else if (lastPeerMessages.isNotEmpty()) {
                appendLine()
                appendLine("Последние реплики СОБЕСЕДНИКА, на которые я («Я») сейчас отвечаю:")
                lastPeerMessages.forEach { appendLine(formatRoleExplicitLine(it)) }
            }

            val note = roughDraftNote?.trim().orEmpty()
            if (note.isNotEmpty()) {
                appendLine()
                appendLine("ГЛАВНОЕ НАПРАВЛЕНИЕ / ТЕЗИС ОТ ПОЛЬЗОВАТЕЛЯ (ОБЯЗАТЕЛЬНО РЕАЛИЗУЙ ЭТУ МЫСЛЬ В ОТВЕТЕ):")
                appendLine(note)
                appendLine("Объедини это направление + правила кастомного промпта + прикреплённые файлы + контекст истории переписки, и сформулируй естественный готовый ответ от моего лица («Я»).")
            }

            appendLine()
            append("Выведи ТОЛЬКО готовый текст моего исходящего сообщения. Без кавычек, без комментариев и без роли собеседника.")
        }
    }
}

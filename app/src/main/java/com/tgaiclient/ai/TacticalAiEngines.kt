package com.tgaiclient.ai

import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.db.PromptAttachmentEntity
import com.tgaiclient.export.SettingsBackupManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class WarGameReaction(
    val scenario: String,
    val peerReply: String
)

@Serializable
data class WarGameResult(
    val reactions: List<WarGameReaction> = emptyList(),
    val weakSpots: String = "",
    val strongerDraft: String = ""
)

@Serializable
data class TacticalVectorOption(
    val emoji: String = "⚡",
    val title: String,
    val replyText: String
)

@Serializable
private data class TriadEnvelope(
    val options: List<TacticalVectorOption> = emptyList()
)

object TacticalAiEngines {
    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    // -------------------------------------------------------------------------
    // 1. Contact Dossier (Generate / Incremental Update / Contradiction Radar)
    // -------------------------------------------------------------------------

    fun buildInitialDossierPrompt(chatTitle: String): String {
        return buildString {
            appendLine("Составь глубокое, практичное психологическое и переговорное ДОСЬЕ на СОБЕСЕДНИКА «$chatTitle» по истории переписки выше.")
            appendLine("ВАЖНО: анализируй именно СОБЕСЕДНИКА (не владельца аккаунта «Я»), опираясь на реальные факты, фразы и поведение в диалоге.")
            appendLine()
            appendLine("Оформи строго в Markdown на русском языке по разделам:")
            appendLine("## 1. Характер, психотип и базовая мотивация")
            appendLine("Кто этот человек в общении, что им движет, чего он боится или избегает.")
            appendLine("## 2. Привычки и паттерны коммуникации")
            appendLine("Как пишет, когда пропадает, как реагирует на давление, отказ или паузу, любимые приёмы.")
            appendLine("## 3. Сильные стороны")
            appendLine("В чём он силён, надёжен или компетентен.")
            appendLine("## 4. Слабые стороны, триггеры и рычаги влияния")
            appendLine("Уязвимости, на чём теряет позицию, какие аргументы и рамки работают с ним лучше всего.")
            appendLine("## 5. Ключевые факты, обещания и договорённости")
            appendLine("Конкретные факты о нём, цифры, сроки и обещания (с датами из переписки).")
            appendLine("## 6. Противоречия, манипуляции и красные флаги")
            append("Где менял показания, давил на вину/срочность, уходил от конкретики (с короткими цитатами).")
        }
    }

    fun buildIncrementalDossierPrompt(chatTitle: String, existingDossier: String): String {
        return buildString {
            appendLine("У меня уже есть текущее ДОСЬЕ на собеседника «$chatTitle»:")
            appendLine("=== ТЕКУЩЕЕ ДОСЬЕ ===")
            appendLine(existingDossier.trim())
            appendLine("=== КОНЕЦ ТЕКУЩЕГО ДОСЬЕ ===")
            appendLine()
            appendLine("Выше приведены НОВЫЕ сообщения из переписки, появившиеся после прошлой сборки досье.")
            appendLine("Твоя задача — ОБНОВИТЬ и дополнить досье:")
            appendLine("1. Сохрани все важные факты, разделы и наблюдения из текущего досье.")
            appendLine("2. Дополни разделы (характер, привычки, сильные/слабые стороны, обещания) новыми деталями из свежих сообщений.")
            appendLine("3. Если в новых сообщениях собеседник ПРОТИВОРЕЧИТ тому, что было в досье раньше, обязательно зафиксируй это в разделе «Противоречия, манипуляции и красные флаги» с датами.")
            append("Верни полный обновлённый текст досье в Markdown на русском языке.")
        }
    }

    fun buildContradictionRadarPrompt(chatTitle: String, existingDossier: String?): String {
        return buildString {
            if (!existingDossier.isNullOrBlank()) {
                appendLine("=== ДОСЬЕ НА СОБЕСЕДНИКА ($chatTitle) ===")
                appendLine(existingDossier.trim())
                appendLine("=== КОНЕЦ ДОСЬЕ ===")
                appendLine()
            }
            appendLine("Проведи жёсткий аудит последних сообщений собеседника «$chatTitle» (Радар противоречий и манипуляций):")
            appendLine("1. **Противоречия**: расходится ли то, что он пишет сейчас, с его прошлыми словами, цифрами или обещаниями? Приведи точные цитаты и даты.")
            appendLine("2. **Манипуляции и давление**: есть ли ложная срочность, перекладывание ответственности, газлайтинг, обесценивание или попытка прогнуть границы?")
            appendLine("3. **Скрытый интерес**: чего он добивается на самом деле и где блефует?")
            append("4. **Контр-ход**: как спокойно и с позиции силы нейтрализовать это в следующем ответе.")
        }
    }

    // -------------------------------------------------------------------------
    // 2. Shadow War-Game (Спарринг черновика на цифровом двойнике собеседника)
    // -------------------------------------------------------------------------

    fun buildWarGameSystemInstruction(): String {
        return "Ты — тактический симулятор переговоров. Ты анализируешь черновик сообщения владельца аккаунта («Я») перед отправкой реальному собеседнику, моделируешь 3 реалистичные реакции ЭТОГО собеседника в его подлинном стиле из истории чата, находишь слабые места черновика и даёшь усиленную формулировку. Отвечай СТРОГО валидным JSON без markdown-обёрток."
    }

    fun buildWarGamePrompt(
        draftToTest: String,
        customPromptInstructions: String?,
        promptAttachments: List<PromptAttachmentEntity>,
        dossierMarkdown: String?
    ): String {
        return buildString {
            if (!customPromptInstructions.isNullOrBlank()) {
                appendLine("Моя стратегия и границы в этом чате:")
                appendLine(customPromptInstructions.trim())
                appendLine()
            }
            if (!dossierMarkdown.isNullOrBlank()) {
                appendLine("=== ДОСЬЕ НА СОБЕСЕДНИКА ===")
                appendLine(dossierMarkdown.trim().take(15_000))
                appendLine("=== КОНЕЦ ДОСЬЕ ===")
                appendLine()
            }
            val attBlock = TranscriptFormatter.formatAttachmentsContext(promptAttachments, maxTotalChars = 40_000)
            if (attBlock.isNotEmpty()) {
                appendLine(attBlock)
                appendLine()
            }
            appendLine("МОЙ ЧЕРНОВИК, КОТОРЫЙ Я ХОЧУ ОТПРАВИТЬ СОБЕСЕДНИКУ:")
            appendLine("«${draftToTest.trim()}»")
            appendLine()
            appendLine("Задача:")
            appendLine("1. Смоделируй 3 реалистичных ответа ЭТОГО конкретного собеседника (точно копируя его реальную лексику, характер и привычки из переписки): конструктивный, уход/торг и манипулятивный/жёсткий.")
            appendLine("2. Укажи уязвимости моего черновика (где я оправдываюсь, звучу нуждающимся, даю лишнюю информацию или отдаю инициативу).")
            appendLine("3. Напиши усиленную версию моего черновика (в моём стиле «Я», удерживая рычаг и границы).")
            appendLine()
            appendLine("Верни СТРОГО JSON следующего вида:")
            appendLine(
                """
                {
                  "reactions": [
                    {"scenario": "🟢 Лучший / Конструктив", "peerReply": "текст ответа собеседника в его стиле"},
                    {"scenario": "🟡 Торг / Уход от сути", "peerReply": "текст ответа собеседника в его стиле"},
                    {"scenario": "🔴 Манипуляция / Давление", "peerReply": "текст ответа собеседника в его стиле"}
                  ],
                  "weakSpots": "разбор слабых мест моего черновика",
                  "strongerDraft": "готовый усиленный текст моего сообщения без кавычек"
                }
                """.trimIndent()
            )
        }
    }

    fun parseWarGameResponse(raw: String, fallbackDraft: String): WarGameResult {
        val cleaned = stripMarkdownCodeFence(raw)
        val jsonObj = SettingsBackupManager.extractFirstJsonObject(cleaned) ?: cleaned
        return try {
            val parsed = lenientJson.decodeFromString<WarGameResult>(jsonObj)
            parsed.copy(
                strongerDraft = parsed.strongerDraft.trim().removeSurrounding("\"").removeSurrounding("«", "»").ifBlank { fallbackDraft }
            )
        } catch (_: Throwable) {
            WarGameResult(
                reactions = emptyList(),
                weakSpots = cleaned,
                strongerDraft = fallbackDraft
            )
        }
    }

    // -------------------------------------------------------------------------
    // 3. Tactical Triad (Веер из 3 векторов ответа одним тапом)
    // -------------------------------------------------------------------------

    fun buildTacticalTriadSystemInstruction(): String {
        return "Ты — личный ghostwriter владельца аккаунта («Я (ВЛАДЕЛЕЦ АККАУНТА)»). Твоя задача — написать 3 тактически разных варианта следующего исходящего сообщения ОТ ЛИЦА «Я» к СОБЕСЕДНИКУ, сохраняя живой стиль письма «Я». НИКОГДА не пиши от лица собеседника! Отвечай СТРОГО валидным JSON."
    }

    fun buildTacticalTriadPrompt(
        customInstructions: String,
        matchMyStyle: Boolean,
        messagesChronological: List<MessageEntity>,
        replyToMessage: MessageEntity?,
        roughDirection: String?,
        promptAttachments: List<PromptAttachmentEntity>,
        dossierMarkdown: String?
    ): String {
        val trailingOwnCount = messagesChronological.asReversed().takeWhile { it.isOutgoing }.size
        return buildString {
            appendLine("Сгенерируй 3 готовых варианта МОЕГО («Я») следующего сообщения собеседнику по 3 разным тактическим векторам.")
            appendLine()
            appendLine("Базовые правила и цель для этого чата:")
            appendLine(customInstructions.trim())

            if (!dossierMarkdown.isNullOrBlank()) {
                appendLine()
                appendLine("=== ДОСЬЕ НА СОБЕСЕДНИКА ===")
                appendLine(dossierMarkdown.trim().take(15_000))
                appendLine("=== КОНЕЦ ДОСЬЕ ===")
            }

            val attBlock = TranscriptFormatter.formatAttachmentsContext(promptAttachments, maxTotalChars = 50_000)
            if (attBlock.isNotEmpty()) {
                appendLine()
                appendLine(attBlock)
            }

            if (matchMyStyle) {
                appendLine()
                appendLine("Стиль: во всех 3 вариантах точно копируй длину фраз, пунктуацию, регистр и манеру письма именно из сообщений «Я (ВЛАДЕЛЕЦ АККАУНТА)».")
            }

            if (replyToMessage != null) {
                appendLine()
                appendLine("Ответ адресуется на сообщение: ${TranscriptFormatter.formatRoleExplicitLine(replyToMessage)}")
            }

            if (trailingOwnCount > 0) {
                appendLine()
                appendLine("ВНИМАНИЕ: последние $trailingOwnCount сообщ. уже мои («Я»). НЕ пиши ответ собеседника мне — пиши 3 варианта МОЕГО следующего сообщения собеседнику!")
            }

            if (!roughDirection.isNullOrBlank()) {
                appendLine()
                appendLine("МОЁ НАПРАВЛЕНИЕ / МЫСЛЬ (реализуй её во всех 3 векторах под разным углом):")
                appendLine(roughDirection.trim())
            }

            appendLine()
            appendLine("Верни СТРОГО JSON с 3 вариантами:")
            append(
                """
                {
                  "options": [
                    {"emoji": "🧊", "title": "Жёсткие границы", "replyText": "коротко, спокойно, без оправданий, мяч на его стороне"},
                    {"emoji": "♟️", "title": "Перехват рамки", "replyText": "дипломатично и мягко развернуть диалог в выгодные мне условия"},
                    {"emoji": "🎯", "title": "Конкретика / Дожим", "replyText": "зафиксировать условия/сроки и закрыть на чёткое да или нет"}
                  ]
                }
                """.trimIndent()
            )
        }
    }

    fun parseTacticalTriadResponse(raw: String): List<TacticalVectorOption> {
        val cleaned = stripMarkdownCodeFence(raw)
        val jsonObj = SettingsBackupManager.extractFirstJsonObject(cleaned) ?: cleaned
        try {
            val env = lenientJson.decodeFromString<TriadEnvelope>(jsonObj)
            if (env.options.isNotEmpty()) {
                return env.options.map {
                    it.copy(
                        replyText = it.replyText.trim().removeSurrounding("\"").removeSurrounding("«", "»")
                    )
                }.filter { it.replyText.isNotEmpty() }
            }
        } catch (_: Throwable) {
        }

        // Fallback if model returned plain numbered paragraphs
        val fallbackLines = cleaned.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("{") && !it.startsWith("}") }
        if (fallbackLines.isNotEmpty()) {
            return fallbackLines.take(3).mapIndexed { idx, line ->
                val labels = listOf("🧊" to "Границы", "♟️" to "Перехват рамки", "🎯" to "Дожим")
                val (em, title) = labels.getOrElse(idx) { "⚡" to "Вариант ${idx + 1}" }
                TacticalVectorOption(
                    emoji = em,
                    title = title,
                    replyText = line.replace(Regex("^[1-3][.)]\\s*"), "").trim()
                )
            }
        }
        throw IllegalStateException("Не удалось разобрать 3 варианта ответа от AI")
    }

    internal fun stripMarkdownCodeFence(raw: String): String {
        return raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    }
}

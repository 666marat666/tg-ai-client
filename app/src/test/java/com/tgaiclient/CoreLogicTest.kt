package com.tgaiclient

import com.tgaiclient.ai.AiModelCatalog
import com.tgaiclient.ai.PacingCalculator
import com.tgaiclient.ai.TacticalAiEngines
import com.tgaiclient.ai.TranscriptFormatter
import com.tgaiclient.data.db.FtsQuerySanitizer
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.db.PromptAttachmentEntity
import com.tgaiclient.data.prefs.AiProvider
import com.tgaiclient.export.DocumentTextExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {

    @Test
    fun ftsQuerySanitizer_handlesCyrillicAndPunctuation() {
        assertNull(FtsQuerySanitizer.toFtsQuery("   "))
        assertNull(FtsQuerySanitizer.toFtsQuery("!!! ---"))
        assertEquals("договор* дедлайн*", FtsQuerySanitizer.toFtsQuery("договор, дедлайн!"))
        assertEquals("hello* world123*", FtsQuerySanitizer.toFtsQuery("  \"hello\" (world123) "))
    }

    @Test
    fun transcriptFormatter_formatsOutgoingIncomingAndMedia() {
        val incoming = MessageEntity(
            chatId = 1L,
            id = 10L,
            senderId = 42L,
            senderName = "Алексей",
            isOutgoing = false,
            dateEpochSec = 1_700_000_000L,
            text = "Привет, созвонимся в 15:00?",
            replyToMsgId = null,
            mediaType = null,
            mediaLocalPath = null
        )
        val outgoingWithMedia = MessageEntity(
            chatId = 1L,
            id = 11L,
            senderId = 1L,
            senderName = "Иван",
            isOutgoing = true,
            dateEpochSec = 1_700_000_060L,
            text = "Да, скидываю схему",
            replyToMsgId = 10L,
            mediaType = "photo",
            mediaLocalPath = "/data/files/media/1/msg_11.jpg"
        )

        val line1 = TranscriptFormatter.formatLine(incoming)
        val line2 = TranscriptFormatter.formatLine(outgoingWithMedia)

        assertTrue(line1.contains("] Алексей: Привет, созвонимся в 15:00?"))
        assertTrue(line2.contains("] Я: Да, скидываю схему [media: photo]"))
    }

    @Test
    fun fastReplyPromptBuilder_includesCustomGoalStyleAndRoughDraft() {
        val target = MessageEntity(
            chatId = 1L,
            id = 55L,
            senderId = 7L,
            senderName = "Мария",
            isOutgoing = false,
            dateEpochSec = 1_700_000_000L,
            text = "Можешь сделать это сегодня вечером бесплатно?",
            replyToMsgId = null,
            mediaType = null,
            mediaLocalPath = null
        )

        val prompt = TranscriptFormatter.buildFastReplyPrompt(
            customInstructions = "Удерживай границы и рычаг в переговорах",
            matchMyStyle = true,
            messagesChronological = listOf(target),
            replyToMessage = target,
            roughDraftNote = "нет, только по тарифу и на следующей неделе"
        )

        assertTrue(prompt.contains("Удерживай границы и рычаг в переговорах"))
        assertTrue(prompt.contains("Я (ВЛАДЕЛЕЦ АККАУНТА)"))
        assertTrue(prompt.contains("СОБЕСЕДНИК (Мария)"))
        assertTrue(prompt.contains("нет, только по тарифу и на следующей неделе"))
    }

    @Test
    fun fastReplyPromptBuilder_handlesTrailingOutgoingMessagesWithoutFlippingPersona() {
        val peerMsg = MessageEntity(1L, 1L, 2L, "Друг", false, 1_700_000_000L, "Как дела?", null, null, null)
        val myMsg1 = MessageEntity(1L, 2L, 1L, "Я", true, 1_700_000_010L, "Норм, я тут игру делаю", null, null, null)
        val myMsg2 = MessageEntity(1L, 3L, 1L, "Я", true, 1_700_000_020L, "Уже прототип почти готов", null, null, null)
        val myMsg3 = MessageEntity(1L, 4L, 1L, "Я", true, 1_700_000_030L, "Скоро покажу", null, null, null)

        val prompt = TranscriptFormatter.buildFastReplyPrompt(
            customInstructions = "Пиши естественно",
            matchMyStyle = true,
            messagesChronological = listOf(peerMsg, myMsg1, myMsg2, myMsg3),
            replyToMessage = null,
            roughDraftNote = null
        )

        assertTrue(prompt.contains("Последние 3 сообщ. в переписке уже отправлены МНОЙ"))
        assertTrue(prompt.contains("НЕ пиши ответ собеседника мне!"))
    }

    @Test
    fun fastReplyPromptBuilder_combinesPromptFilesDirectionAndHistory() {
        val peerMsg = MessageEntity(1L, 1L, 2L, "Клиент", false, 1_700_000_000L, "Давай созвонимся в субботу", null, null, null)
        val attachment = PromptAttachmentEntity(
            id = 1L,
            promptId = 10L,
            fileName = "boundaries.txt",
            mimeType = "text/plain",
            extractedText = "По выходным созвоны не провожу, рабочие слоты пн-пт 10-18.",
            localFilePath = null,
            sizeBytes = 100L
        )

        val prompt = TranscriptFormatter.buildFastReplyPrompt(
            customInstructions = "Удерживай рабочие границы",
            matchMyStyle = true,
            messagesChronological = listOf(peerMsg),
            replyToMessage = null,
            roughDraftNote = "предложи вторник в 14:00",
            promptAttachments = listOf(attachment)
        )

        assertTrue(prompt.contains("boundaries.txt"))
        assertTrue(prompt.contains("По выходным созвоны не провожу"))
        assertTrue(prompt.contains("ГЛАВНОЕ НАПРАВЛЕНИЕ / ТЕЗИС ОТ ПОЛЬЗОВАТЕЛЯ"))
        assertTrue(prompt.contains("предложи вторник в 14:00"))
    }

    @Test
    fun documentTextExtractor_stripsHtmlAndRtfCleanly() {
        val html = "<html><body><h1>Правила</h1><p>Держи <b>границы</b>&nbsp;всегда.</p></body></html>"
        val plainHtml = DocumentTextExtractor.stripHtml(html)
        assertTrue(plainHtml.contains("Правила"))
        assertTrue(plainHtml.contains("Держи границы всегда."))

        val rtf = "{\\rtf1\\ansi Hello world\\par Second line}"
        val plainRtf = DocumentTextExtractor.stripRtf(rtf)
        assertTrue(plainRtf.contains("Hello world"))
        assertTrue(plainRtf.contains("Second line"))
    }

    @Test
    fun pacingCalculator_computesLeverageDelayAndAvoidsRoundFiveMinuteMarks() {
        val base = 1_700_000_000L
        // Peer replies in 20m, 30m, 40m -> median = 30m -> ~1.2x = 36m (or jittered non-multiple of 5)
        val history = listOf(
            MessageEntity(1L, 1L, 1L, "Я", true, base, "Привет", null, null, null),
            MessageEntity(1L, 2L, 2L, "Друг", false, base + 20 * 60, "Хей", null, null, null),
            MessageEntity(1L, 3L, 1L, "Я", true, base + 25 * 60, "Как проект?", null, null, null),
            MessageEntity(1L, 4L, 2L, "Друг", false, base + 55 * 60, "В процессе", null, null, null),
            MessageEntity(1L, 5L, 1L, "Я", true, base + 60 * 60, "Ок", null, null, null),
            MessageEntity(1L, 6L, 2L, "Друг", false, base + 100 * 60, "Созвон завтра", null, null, null)
        )

        val suggestion = PacingCalculator.suggestLeveragePacing(history, nowEpochSec = base + 120 * 60)
        assertEquals(30, suggestion.peerMedianMinutes)
        assertTrue(suggestion.suggestedDelayMinutes in 35..40)

        // Verify target minute is never a multiple of 5
        val targetMinute = java.time.Instant.ofEpochSecond((base + 120 * 60) + suggestion.suggestedDelayMinutes * 60L)
            .atZone(java.time.ZoneId.systemDefault())
            .minute
        assertNotEquals(0, targetMinute % 5)
    }

    @Test
    fun tacticalAiEngines_parsesFencedWarGameAndTriadResponses() {
        val fencedWarGame = """
            ```json
            {
              "reactions": [
                {"scenario": "🟢 Конструктив", "peerReply": "Ладно, давай во вторник"},
                {"scenario": "🟡 Торг", "peerReply": "А если в воскресенье вечером?"},
                {"scenario": "🔴 Давление", "peerReply": "Мне нужно срочно сегодня!"}
              ],
              "weakSpots": "Лишнее извинение в начале фразы.",
              "strongerDraft": "В выходные не на связи, давай во вторник в 14:00."
            }
            ```
        """.trimIndent()

        val wg = TacticalAiEngines.parseWarGameResponse(fencedWarGame, "fallback")
        assertEquals(3, wg.reactions.size)
        assertTrue(wg.weakSpots.contains("извинение"))
        assertEquals("В выходные не на связи, давай во вторник в 14:00.", wg.strongerDraft)

        val fencedTriad = """
            ```json
            {
              "options": [
                {"emoji": "🧊", "title": "Жёсткие границы", "replyText": "По выходным не работаю. Вторник 14:00."},
                {"emoji": "♟️", "title": "Перехват рамки", "replyText": "Чтобы сделать качественно, созвонимся во вторник со свежей головой."},
                {"emoji": "🎯", "title": "Конкретика", "replyText": "Фиксируем вторник 14:00, подходит?"}
              ]
            }
            ```
        """.trimIndent()

        val triad = TacticalAiEngines.parseTacticalTriadResponse(fencedTriad)
        assertEquals(3, triad.size)
        assertEquals("🧊", triad[0].emoji)
        assertTrue(triad[2].replyText.contains("вторник 14:00"))
    }

    @Test
    fun aiModelCatalog_includesModernGeminiAndOpenAiPresets() {
        val geminiIds = AiModelCatalog.presetsFor(AiProvider.GEMINI).map { it.id }
        val openAiIds = AiModelCatalog.presetsFor(AiProvider.OPENAI).map { it.id }

        assertTrue("gemini-4-hydrogen" in geminiIds)
        assertTrue("gemini-3.5-flash" in geminiIds)
        assertTrue("gpt-6.2-sol" in openAiIds)
        assertTrue("gpt-6.3-astra" in openAiIds)
    }
}

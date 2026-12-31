package com.tgaiclient

import com.tgaiclient.ai.TranscriptFormatter
import com.tgaiclient.data.db.FtsQuerySanitizer
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.db.PromptAttachmentEntity
import com.tgaiclient.export.DocumentTextExtractor
import org.junit.Assert.assertEquals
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
}

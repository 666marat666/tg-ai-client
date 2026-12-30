package com.tgaiclient

import com.tgaiclient.ai.TranscriptFormatter
import com.tgaiclient.data.db.FtsQuerySanitizer
import com.tgaiclient.data.db.MessageEntity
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
            replyToMessage = target,
            roughDraftNote = "нет, только по тарифу и на следующей неделе"
        )

        assertTrue(prompt.contains("Удерживай границы и рычаг в переговорах"))
        assertTrue(prompt.contains("помеченные как «Я:»"))
        assertTrue(prompt.contains("Мария: Можешь сделать это сегодня вечером бесплатно?"))
        assertTrue(prompt.contains("нет, только по тарифу и на следующей неделе"))
    }
}

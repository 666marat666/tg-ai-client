package com.tgaiclient

import com.tgaiclient.data.db.ChatEntity
import com.tgaiclient.data.db.ContactDossierEntity
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.prefs.AppSettings
import com.tgaiclient.data.prefs.PortableSettingsSnapshot
import com.tgaiclient.export.BackupChatReplyPref
import com.tgaiclient.export.BackupPromptAttachment
import com.tgaiclient.export.BackupReplyPrompt
import com.tgaiclient.export.FullBackupFile
import com.tgaiclient.export.SettingsBackupManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files

class SettingsBackupTest {

    @Test
    fun parseBackupJson_importsV130BackupIntoCurrentSchema() {
        val v130Json = """
            {
                "version": 1,
                "settings": {
                    "apiId": 12345678,
                    "apiHash": "0123456789abcdef0123456789abcdef",
                    "geminiApiKey": "AIzaSyTestKey123",
                    "geminiModel": "gemini-2.5-flash",
                    "openAiApiKey": "sk-test-key",
                    "openAiBaseUrl": "https://api.openai.com/v1",
                    "openAiModel": "gpt-4o-mini",
                    "preferredProvider": "GEMINI"
                },
                "replyPrompts": [
                    {
                        "name": "Границы и позиция",
                        "instructions": "Держи границы спокойно и уверенно",
                        "defaultContextMessages": 60,
                        "matchMyStyle": true
                    }
                ]
            }
        """.trimIndent()

        val parsed = SettingsBackupManager.parseBackupJson(v130Json)

        assertEquals(1, parsed.version)
        assertEquals(12345678, parsed.settings.apiId)
        assertEquals("0123456789abcdef0123456789abcdef", parsed.settings.apiHash)
        assertEquals("AIzaSyTestKey123", parsed.settings.geminiApiKey)
        assertEquals("sk-test-key", parsed.settings.openAiApiKey)
        assertFalse(parsed.settings.autoSyncSyncedChats)
        assertTrue(parsed.settings.notifyNewSyncedMessages)
        assertEquals(1, parsed.replyPrompts.size)
        assertEquals("Границы и позиция", parsed.replyPrompts[0].name)
        assertTrue(parsed.replyPrompts[0].attachments.isEmpty())
    }

    @Test
    fun parseBackupJson_roundTripsV2BackupWithAttachmentsAndSpecialChars() {
        val original = FullBackupFile(
            version = 2,
            settings = PortableSettingsSnapshot(
                apiId = 998877,
                apiHash = "fedcba9876543210fedcba9876543210",
                geminiApiKey = "gem-key-xyz",
                geminiModel = "gemini-2.5-pro",
                openAiApiKey = "oa-key",
                openAiBaseUrl = "https://openrouter.ai/api/v1",
                openAiModel = "openai/gpt-4o-mini",
                preferredProvider = "OPENAI",
                autoSyncSyncedChats = true,
                notifyNewSyncedMessages = true
            ),
            replyPrompts = listOf(
                BackupReplyPrompt(
                    name = "Переговоры",
                    instructions = "Используй формулы вроде {\"key\": \"value\"} и кавычки \"вот так\"",
                    defaultContextMessages = 100,
                    matchMyStyle = true,
                    attachments = listOf(
                        BackupPromptAttachment(
                            fileName = "contract.pdf",
                            mimeType = "application/pdf",
                            extractedText = "Пункт 1: оплата 50% аванс.\nПункт 2: {строгие сроки}.",
                            sizeBytes = 4096L
                        )
                    )
                )
            )
        )

        val serialized = SettingsBackupManager.serializeBackup(original)
        val restored = SettingsBackupManager.parseBackupJson(serialized)

        assertEquals(original, restored)
    }

    @Test
    fun parseBackupJson_recoversFromAndroidNonTruncatedTrailingBytes() {
        val valid = SettingsBackupManager.serializeBackup(
            FullBackupFile(
                version = 1,
                settings = PortableSettingsSnapshot(
                    apiId = 555111,
                    apiHash = "abcdefabcdefabcdefabcdefabcdef12",
                    geminiApiKey = "gem-key"
                ),
                replyPrompts = listOf(
                    BackupReplyPrompt(
                        name = "Стиль",
                        instructions = "Отвечай с \"кавычками\" и скобками {test}"
                    )
                )
            )
        )
        // Simulate leftover bytes at EOF when Android SAF overwrote a longer file without "wt"
        val corruptedWithTrailing = valid + "\",\n      \"defaultContextMessages\": 50\n    }\n  ]\n}"

        val parsed = SettingsBackupManager.parseBackupJson(corruptedWithTrailing)

        assertEquals(555111, parsed.settings.apiId)
        assertEquals("gem-key", parsed.settings.geminiApiKey)
        assertEquals(1, parsed.replyPrompts.size)
        assertEquals("Отвечай с \"кавычками\" и скобками {test}", parsed.replyPrompts[0].instructions)
    }

    @Test
    fun parseBackupJson_handlesUtf8BomNullFieldsAndUnknownKeys() {
        val bomAndNulls = "\uFEFF" + """
            {
                "version": 1,
                "legacyUnknownField": 123,
                "settings": {
                    "apiId": 77777,
                    "apiHash": "hash1234567890abcdef1234567890ab",
                    "geminiApiKey": "my-gem-key",
                    "geminiModel": null,
                    "openAiApiKey": null,
                    "preferredProvider": "GEMINI"
                },
                "replyPrompts": []
            }
        """.trimIndent() + "\u0000\u0000"

        val parsed = SettingsBackupManager.parseBackupJson(bomAndNulls)

        assertEquals(77777, parsed.settings.apiId)
        assertEquals("my-gem-key", parsed.settings.geminiApiKey)
        assertEquals(AppSettings.DEFAULT_GEMINI_MODEL, parsed.settings.geminiModel)
        assertEquals("", parsed.settings.openAiApiKey)
    }

    @Test
    fun parseBackupJson_supportsFlatSettingsSnapshotJson() {
        val flatJson = """
            {
                "apiId": 424242,
                "apiHash": "11112222333344445555666677778888",
                "geminiApiKey": "flat-gem-key"
            }
        """.trimIndent()

        val parsed = SettingsBackupManager.parseBackupJson(flatJson)

        assertEquals(424242, parsed.settings.apiId)
        assertEquals("flat-gem-key", parsed.settings.geminiApiKey)
        assertTrue(parsed.replyPrompts.isEmpty())
    }

    @Test
    fun parseBackupJson_givesClearErrorForChatExportJson() {
        val chatExportJson = """
            {
                "chatId": 12345,
                "chatTitle": "Алексей",
                "chatType": "private",
                "exportedAtEpochSec": 1700000000,
                "messageCount": 1,
                "messages": []
            }
        """.trimIndent()

        try {
            SettingsBackupManager.parseBackupJson(chatExportJson)
            fail("Expected IllegalArgumentException for chat export JSON")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("экспорта"))
        }
    }

    @Test
    fun parseBackupJson_givesClearErrorForEmptyFile() {
        try {
            SettingsBackupManager.parseBackupJson("   \uFEFF  ")
            fail("Expected IllegalArgumentException for empty file")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("пустой"))
        }
    }

    @Test
    fun fullZipArchive_preservesHumanReadableFilesOriginalBinariesChatsAndManifest() {
        val tempDir = Files.createTempDirectory("tg_ai_zip_test").toFile()
        try {
            val pdfBytes = "%PDF-1.5\nFake binary PDF bytes \u0001\u0002\u0003".toByteArray(Charsets.ISO_8859_1)
            val pdfFile = tempDir.resolve("contract.pdf").apply { writeBytes(pdfBytes) }

            val mediaBytes = "OggS\u0000\u0002fake_voice_stream".toByteArray(Charsets.ISO_8859_1)
            val voiceFile = tempDir.resolve("msg_501.ogg").apply { writeBytes(mediaBytes) }

            val settings = PortableSettingsSnapshot(
                apiId = 314159,
                apiHash = "pi_hash_0123456789abcdef01234567",
                geminiApiKey = "AIzaZipTest",
                autoSyncSyncedChats = true
            )

            val prompt = BackupReplyPrompt(
                name = "Переговоры и границы",
                instructions = "Отвечай спокойно и удерживай рычаг.",
                defaultContextMessages = 80,
                matchMyStyle = true,
                attachments = listOf(
                    BackupPromptAttachment(
                        fileName = "contract.pdf",
                        mimeType = "application/pdf",
                        extractedText = "Условия договора: 100% предоплата.",
                        sizeBytes = pdfBytes.size.toLong()
                    ),
                    BackupPromptAttachment(
                        fileName = "notes.txt",
                        mimeType = "text/plain",
                        extractedText = "Заметка без физического файла на диске",
                        sizeBytes = 64L
                    )
                )
            )

            val chat = ChatEntity(
                id = 777L,
                title = "Борис Партнёр",
                username = "boris_p",
                chatType = "private",
                lastSyncedAt = 1_700_000_999_000L
            )

            val messages = listOf(
                MessageEntity(
                    chatId = 777L,
                    id = 500L,
                    senderId = 777L,
                    senderName = "Борис",
                    isOutgoing = false,
                    dateEpochSec = 1_700_000_100L,
                    text = "Скинь драфт условий",
                    replyToMsgId = null,
                    mediaType = null,
                    mediaLocalPath = null
                ),
                MessageEntity(
                    chatId = 777L,
                    id = 501L,
                    senderId = 1L,
                    senderName = "Я",
                    isOutgoing = true,
                    dateEpochSec = 1_700_000_200L,
                    text = "Голосовое с деталями",
                    replyToMsgId = 500L,
                    mediaType = "voice",
                    mediaLocalPath = voiceFile.absolutePath
                )
            )

            val chatPrefs = listOf(
                BackupChatReplyPref(
                    chatId = 777L,
                    activePromptName = "Переговоры и границы",
                    contextMessageCount = 80
                )
            )

            val dossier = ContactDossierEntity(
                chatId = 777L,
                markdownContent = "## Характер\nЛюбит торговаться в последний момент.",
                lastAnalyzedMsgId = 501L,
                autoIncludeInContext = true
            )

            val zipBuffer = ByteArrayOutputStream()
            SettingsBackupManager.writeFullZipArchive(
                outputStream = zipBuffer,
                settings = settings,
                promptsWithFiles = listOf(prompt to listOf(pdfFile, null)),
                chatReplyPrefs = chatPrefs,
                chats = listOf(chat),
                messages = messages,
                includeChatMedia = true,
                dossiers = listOf(dossier)
            )

            val zipBytes = zipBuffer.toByteArray()
            assertTrue(SettingsBackupManager.isZipMagicBytes(zipBytes, zipBytes.size))
            assertFalse(SettingsBackupManager.isZipMagicBytes("{ \"version\": 2 }".toByteArray(), 16))

            val unpacked = SettingsBackupManager.readZipBackupToMemory(ByteArrayInputStream(zipBytes))

            // 1. Human-readable README.txt
            val readme = unpacked.binaryEntries["README.txt"]?.toString(Charsets.UTF_8)
            assertNotNull(readme)
            assertTrue(readme!!.contains("Кастомных промптов : 1"))
            assertTrue(readme.contains("Сообщений в базе   : 2"))

            // 2. Human-readable prompt.md + binary PDF byte-for-byte + extracted sidecar + fallback txt
            val promptMdEntry = unpacked.binaryEntries.keys.firstOrNull { it.endsWith("/prompt.md") }
            assertNotNull(promptMdEntry)
            val promptMd = unpacked.binaryEntries[promptMdEntry]!!.toString(Charsets.UTF_8)
            assertTrue(promptMd.contains("# Переговоры и границы"))
            assertTrue(promptMd.contains("Отвечай спокойно и удерживай рычаг."))

            val savedPdfPath = unpacked.manifestData.replyPrompts[0].attachments[0].zipEntryPath
            assertNotNull(savedPdfPath)
            assertArrayEquals(pdfBytes, unpacked.binaryEntries[savedPdfPath])

            val sidecarTxt = unpacked.binaryEntries["$savedPdfPath.extracted.txt"]?.toString(Charsets.UTF_8)
            assertEquals("Условия договора: 100% предоплата.", sidecarTxt)

            val fallbackNotesPath = unpacked.manifestData.replyPrompts[0].attachments[1].zipEntryPath
            assertNotNull(fallbackNotesPath)
            assertEquals(
                "Заметка без физического файла на диске",
                unpacked.binaryEntries[fallbackNotesPath]?.toString(Charsets.UTF_8)
            )

            // 3. Human-readable chat history.txt + history.json + voice media
            val historyTxtEntry = unpacked.binaryEntries.keys.firstOrNull { it.endsWith("/history.txt") }
            assertNotNull(historyTxtEntry)
            val historyTxt = unpacked.binaryEntries[historyTxtEntry]!!.toString(Charsets.UTF_8)
            assertTrue(historyTxt.contains("Борис: Скинь драфт условий"))
            assertTrue(historyTxt.contains("Я: Голосовое с деталями [media: voice]"))

            val savedMediaPath = unpacked.manifestData.messages[1].zipMediaEntryPath
            assertNotNull(savedMediaPath)
            assertArrayEquals(mediaBytes, unpacked.binaryEntries[savedMediaPath])

            // 4. Full manifest + human-readable dossier.md round-trip
            val dossierMdEntry = unpacked.binaryEntries.keys.firstOrNull { it.endsWith("/dossier.md") }
            assertNotNull(dossierMdEntry)
            assertTrue(
                unpacked.binaryEntries[dossierMdEntry]!!.toString(Charsets.UTF_8)
                    .contains("Любит торговаться")
            )
            assertEquals(1, unpacked.manifestData.dossiers.size)
            assertEquals(314159, unpacked.manifestData.settings.apiId)
            assertEquals(1, unpacked.manifestData.chatReplyPrefs.size)
            assertEquals("Переговоры и границы", unpacked.manifestData.chatReplyPrefs[0].activePromptName)
            assertEquals(1, unpacked.manifestData.chats.size)
            assertEquals(2, unpacked.manifestData.messages.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun writeFullZipArchive_deduplicatesIdenticalFileAndPromptNames() {
        val p1 = BackupReplyPrompt(
            name = "Границы",
            instructions = "Версия 1",
            attachments = listOf(
                BackupPromptAttachment("rules.txt", "text/plain", "Текст 1"),
                BackupPromptAttachment("rules.txt", "text/plain", "Текст 2")
            )
        )
        val p2 = BackupReplyPrompt(
            name = "Границы",
            instructions = "Версия 2"
        )

        val out = ByteArrayOutputStream()
        SettingsBackupManager.writeFullZipArchive(
            outputStream = out,
            settings = PortableSettingsSnapshot(apiId = 1),
            promptsWithFiles = listOf(p1 to listOf(null, null), p2 to emptyList()),
            chatReplyPrefs = emptyList(),
            chats = emptyList(),
            messages = emptyList(),
            includeChatMedia = false
        )

        val unpacked = SettingsBackupManager.readZipBackupToMemory(ByteArrayInputStream(out.toByteArray()))
        assertEquals(2, unpacked.manifestData.replyPrompts.size)
        val path1 = unpacked.manifestData.replyPrompts[0].attachments[0].zipEntryPath
        val path2 = unpacked.manifestData.replyPrompts[0].attachments[1].zipEntryPath
        assertNotNull(path1)
        assertNotNull(path2)
        assertTrue(path1 != path2)
    }

    @Test
    fun sanitizeZipEntryPath_rejectsZipSlipTraversal() {
        assertNull(SettingsBackupManager.sanitizeZipEntryPath("../secret.txt"))
        assertNull(SettingsBackupManager.sanitizeZipEntryPath("prompts/../../etc/passwd"))
        assertNull(SettingsBackupManager.sanitizeZipEntryPath("   "))
        assertEquals(
            "prompts/01_test/files/doc.pdf",
            SettingsBackupManager.sanitizeZipEntryPath("/prompts/01_test/files/doc.pdf")
        )
    }
}

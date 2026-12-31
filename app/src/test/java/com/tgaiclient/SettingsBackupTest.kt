package com.tgaiclient

import com.tgaiclient.data.prefs.PortableSettingsSnapshot
import com.tgaiclient.export.BackupPromptAttachment
import com.tgaiclient.export.BackupReplyPrompt
import com.tgaiclient.export.FullBackupFile
import com.tgaiclient.export.SettingsBackupManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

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
        assertEquals("gemini-2.5-flash", parsed.settings.geminiModel)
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
            assertTrue(e.message.orEmpty().contains("экспорта переписки"))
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
}

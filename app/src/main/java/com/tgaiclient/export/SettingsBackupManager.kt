package com.tgaiclient.export

import android.content.Context
import android.net.Uri
import com.tgaiclient.data.db.PromptAttachmentEntity
import com.tgaiclient.data.db.ReplyPromptDao
import com.tgaiclient.data.db.ReplyPromptEntity
import com.tgaiclient.data.prefs.AppSettings
import com.tgaiclient.data.prefs.PortableSettingsSnapshot
import com.tgaiclient.data.prefs.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File

@Serializable
data class BackupPromptAttachment(
    val fileName: String,
    val mimeType: String = "text/plain",
    val extractedText: String,
    val sizeBytes: Long = 0L
)

@Serializable
data class BackupReplyPrompt(
    val name: String,
    val instructions: String,
    val defaultContextMessages: Int = 50,
    val matchMyStyle: Boolean = true,
    val attachments: List<BackupPromptAttachment> = emptyList()
)

@Serializable
data class PromptsVaultPayload(
    val version: Int = 2,
    val replyPrompts: List<BackupReplyPrompt> = emptyList()
)

@Serializable
data class FullBackupFile(
    val version: Int = 2,
    val settings: PortableSettingsSnapshot = PortableSettingsSnapshot(),
    val replyPrompts: List<BackupReplyPrompt> = emptyList()
)

data class BackupRestoreSummary(
    val settings: AppSettings,
    val importedPromptsCount: Int,
    val updatedPromptsCount: Int = 0,
    val importedAttachmentsCount: Int
)

object SettingsBackupManager {
    private const val PROMPTS_VAULT_FILE = "tg_ai_prompts_vault.bin"

    internal val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
        coerceInputValues = true
    }

    fun serializeBackup(backup: FullBackupFile): String {
        return json.encodeToString(backup)
    }

    /**
     * Parses backup JSON from v1.3.0, v1.4.0, v1.5.0+ and gracefully recovers from:
     * - UTF-8 BOM or stray NUL bytes
     * - trailing garbage left behind by Android SAF non-truncated overwrites ("w" vs "wt")
     * - flat PortableSettingsSnapshot JSON without the outer "settings" wrapper
     * - null values for defaulted fields
     */
    fun parseBackupJson(raw: String): FullBackupFile {
        val cleaned = raw
            .replace("\uFEFF", "")
            .replace("\u0000", "")
            .trim()

        if (cleaned.isEmpty()) {
            throw IllegalArgumentException(
                "Файл бэкапа пустой (0 байт). Сохраните бэкап заново и дождитесь уведомления «Бэкап сохранён»."
            )
        }

        // First extract balanced top-level JSON object if there is trailing garbage after '}'
        val candidate = extractFirstJsonObject(cleaned) ?: cleaned

        // Check for common mistake: user picked a chat export JSON instead of a settings backup
        val rootObj = try {
            json.parseToJsonElement(candidate).jsonObject
        } catch (e: Exception) {
            throw IllegalArgumentException(
                "Файл не является корректным JSON-бэкапом настроек (${e.message?.take(120)})"
            )
        }

        if ("chatId" in rootObj && "messages" in rootObj && "settings" !in rootObj) {
            throw IllegalArgumentException(
                "Это файл экспорта переписки чата, а не бэкап настроек/ключей. Выберите файл tg-ai-client-backup.json."
            )
        }

        // Support flat settings snapshot JSON if user saved/edited only the settings object
        if ("settings" !in rootObj && ("apiId" in rootObj || "apiHash" in rootObj || "geminiApiKey" in rootObj || "openAiApiKey" in rootObj)) {
            val flatSettings = json.decodeFromString<PortableSettingsSnapshot>(candidate)
            return FullBackupFile(version = 1, settings = flatSettings, replyPrompts = emptyList())
        }

        return json.decodeFromString<FullBackupFile>(candidate)
    }

    /**
     * Extracts the first balanced top-level `{ ... }` object, ignoring braces inside quoted strings.
     * Recovers backups that were overwritten on Android without "wt" truncation and have trailing bytes.
     */
    internal fun extractFirstJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0) return null

        var depth = 0
        var inString = false
        var escaped = false

        for (i in start until text.length) {
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return text.substring(start, i + 1)
                        }
                    }
                }
            }
        }
        return null
    }

    suspend fun mirrorPromptsToAutoBackupVault(
        context: Context,
        securePrefs: SecurePrefs,
        replyPromptDao: ReplyPromptDao
    ) = withContext(Dispatchers.IO) {
        try {
            val backupPrompts = buildBackupPrompts(replyPromptDao)
            val payload = PromptsVaultPayload(version = 2, replyPrompts = backupPrompts)
            val plain = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val encrypted = securePrefs.encryptPortableBytes(plain)
            File(context.filesDir, PROMPTS_VAULT_FILE).writeBytes(encrypted)
        } catch (_: Throwable) {
        }
    }

    suspend fun restorePromptsFromAutoBackupVaultIfEmpty(
        context: Context,
        securePrefs: SecurePrefs,
        replyPromptDao: ReplyPromptDao
    ): Boolean = withContext(Dispatchers.IO) {
        if (replyPromptDao.getPromptCount() > 0) return@withContext false
        val vaultFile = File(context.filesDir, PROMPTS_VAULT_FILE)
        if (!vaultFile.exists()) return@withContext false
        try {
            val plainBytes = securePrefs.decryptPortableBytes(vaultFile.readBytes()) ?: return@withContext false
            val payload = json.decodeFromString<PromptsVaultPayload>(plainBytes.toString(Charsets.UTF_8))
            if (payload.replyPrompts.isEmpty()) return@withContext false
            importPromptsWithAttachments(context, replyPromptDao, payload.replyPrompts)
            true
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        securePrefs: SecurePrefs,
        replyPromptDao: ReplyPromptDao
    ) = withContext(Dispatchers.IO) {
        val prompts = buildBackupPrompts(replyPromptDao)
        val payload = FullBackupFile(
            version = 2,
            settings = securePrefs.exportSnapshot(),
            replyPrompts = prompts
        )
        val encoded = serializeBackup(payload).toByteArray(Charsets.UTF_8)
        // Use "wt" mode so overwriting an existing backup file always truncates old trailing bytes on Android 10+
        val stream = try {
            context.contentResolver.openOutputStream(uri, "wt")
        } catch (_: Throwable) {
            context.contentResolver.openOutputStream(uri)
        } ?: throw IllegalStateException("Не удалось открыть файл для записи")

        stream.use { out ->
            out.write(encoded)
            out.flush()
        }
    }

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        securePrefs: SecurePrefs,
        replyPromptDao: ReplyPromptDao
    ): BackupRestoreSummary = withContext(Dispatchers.IO) {
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.readBytes().toString(Charsets.UTF_8)
        } ?: throw IllegalStateException("Не удалось прочитать файл бэкапа")

        val backup = parseBackupJson(raw)
        val restoredSettings = securePrefs.importSnapshot(backup.settings)
        val (addedPrompts, updatedPrompts, addedAttachments) = importPromptsWithAttachments(
            context = context,
            replyPromptDao = replyPromptDao,
            prompts = backup.replyPrompts
        )
        mirrorPromptsToAutoBackupVault(context, securePrefs, replyPromptDao)

        BackupRestoreSummary(
            settings = restoredSettings,
            importedPromptsCount = addedPrompts,
            updatedPromptsCount = updatedPrompts,
            importedAttachmentsCount = addedAttachments
        )
    }

    private suspend fun buildBackupPrompts(replyPromptDao: ReplyPromptDao): List<BackupReplyPrompt> {
        val prompts = replyPromptDao.getAllPromptsList()
        val attachmentsByPrompt = replyPromptDao.getAllAttachments().groupBy { it.promptId }
        return prompts.map { prompt ->
            BackupReplyPrompt(
                name = prompt.name,
                instructions = prompt.instructions,
                defaultContextMessages = prompt.defaultContextMessages,
                matchMyStyle = prompt.matchMyStyle,
                attachments = attachmentsByPrompt[prompt.id].orEmpty().map { att ->
                    BackupPromptAttachment(
                        fileName = att.fileName,
                        mimeType = att.mimeType,
                        extractedText = att.extractedText,
                        sizeBytes = att.sizeBytes
                    )
                }
            )
        }
    }

    private suspend fun importPromptsWithAttachments(
        context: Context,
        replyPromptDao: ReplyPromptDao,
        prompts: List<BackupReplyPrompt>
    ): Triple<Int, Int, Int> {
        if (prompts.isEmpty()) return Triple(0, 0, 0)
        val existingByName = replyPromptDao.getAllPromptsList()
            .associateBy { it.name.trim().lowercase() }
            .toMutableMap()

        var addedPrompts = 0
        var updatedPrompts = 0
        var addedAttachments = 0

        for (bp in prompts) {
            val cleanName = bp.name.trim()
            val cleanInst = bp.instructions.trim()
            if (cleanName.isEmpty() || cleanInst.isEmpty()) continue

            val key = cleanName.lowercase()
            val existing = existingByName[key]
            val promptId = if (existing != null) {
                val safeCtx = bp.defaultContextMessages.coerceIn(5, 2000)
                if (existing.instructions != cleanInst ||
                    existing.defaultContextMessages != safeCtx ||
                    existing.matchMyStyle != bp.matchMyStyle
                ) {
                    replyPromptDao.upsertPrompt(
                        existing.copy(
                            instructions = cleanInst,
                            defaultContextMessages = safeCtx,
                            matchMyStyle = bp.matchMyStyle
                        )
                    )
                    updatedPrompts++
                }
                existing.id
            } else {
                val id = replyPromptDao.upsertPrompt(
                    ReplyPromptEntity(
                        name = cleanName,
                        instructions = cleanInst,
                        defaultContextMessages = bp.defaultContextMessages.coerceIn(5, 2000),
                        matchMyStyle = bp.matchMyStyle
                    )
                )
                addedPrompts++
                id
            }

            if (bp.attachments.isNotEmpty()) {
                val existingFileNames = replyPromptDao.getAttachmentsForPrompt(promptId)
                    .map { it.fileName.trim().lowercase() }
                    .toSet()
                for (att in bp.attachments) {
                    if (att.fileName.isBlank() || att.extractedText.isBlank()) continue
                    if (att.fileName.trim().lowercase() in existingFileNames) continue
                    val restoredPath = DocumentTextExtractor.writeExtractedCopyForRestore(
                        context = context,
                        promptId = promptId,
                        fileName = att.fileName,
                        extractedText = att.extractedText
                    )
                    replyPromptDao.insertAttachment(
                        PromptAttachmentEntity(
                            promptId = promptId,
                            fileName = att.fileName.trim(),
                            mimeType = att.mimeType.ifBlank { "text/plain" },
                            extractedText = att.extractedText,
                            localFilePath = restoredPath,
                            sizeBytes = if (att.sizeBytes > 0L) att.sizeBytes else att.extractedText.toByteArray().size.toLong()
                        )
                    )
                    addedAttachments++
                }
            }
        }
        return Triple(addedPrompts, updatedPrompts, addedAttachments)
    }
}

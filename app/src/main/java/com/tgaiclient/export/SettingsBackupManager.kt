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
    val settings: PortableSettingsSnapshot,
    val replyPrompts: List<BackupReplyPrompt> = emptyList()
)

data class BackupRestoreSummary(
    val settings: AppSettings,
    val importedPromptsCount: Int,
    val importedAttachmentsCount: Int
)

object SettingsBackupManager {
    private const val PROMPTS_VAULT_FILE = "tg_ai_prompts_vault.bin"

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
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
        val encoded = json.encodeToString(payload)
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(encoded.toByteArray(Charsets.UTF_8))
        } ?: throw IllegalStateException("Не удалось открыть файл для записи")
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

        val backup = json.decodeFromString<FullBackupFile>(raw)
        val restoredSettings = securePrefs.importSnapshot(backup.settings)
        val (addedPrompts, addedAttachments) = importPromptsWithAttachments(
            context = context,
            replyPromptDao = replyPromptDao,
            prompts = backup.replyPrompts
        )
        mirrorPromptsToAutoBackupVault(context, securePrefs, replyPromptDao)

        BackupRestoreSummary(
            settings = restoredSettings,
            importedPromptsCount = addedPrompts,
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
    ): Pair<Int, Int> {
        if (prompts.isEmpty()) return 0 to 0
        val existingByName = replyPromptDao.getAllPromptsList()
            .associateBy { it.name.trim().lowercase() }
            .toMutableMap()

        var addedPrompts = 0
        var addedAttachments = 0

        for (bp in prompts) {
            val cleanName = bp.name.trim()
            val cleanInst = bp.instructions.trim()
            if (cleanName.isEmpty() || cleanInst.isEmpty()) continue

            val key = cleanName.lowercase()
            val existing = existingByName[key]
            val promptId = if (existing != null) {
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
        return addedPrompts to addedAttachments
    }
}

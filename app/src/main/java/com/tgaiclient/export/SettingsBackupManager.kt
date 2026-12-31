package com.tgaiclient.export

import android.content.Context
import android.net.Uri
import com.tgaiclient.data.db.ReplyPromptDao
import com.tgaiclient.data.db.ReplyPromptEntity
import com.tgaiclient.data.prefs.AppSettings
import com.tgaiclient.data.prefs.PortableSettingsSnapshot
import com.tgaiclient.data.prefs.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class BackupReplyPrompt(
    val name: String,
    val instructions: String,
    val defaultContextMessages: Int = 50,
    val matchMyStyle: Boolean = true
)

@Serializable
data class FullBackupFile(
    val version: Int = 1,
    val settings: PortableSettingsSnapshot,
    val replyPrompts: List<BackupReplyPrompt> = emptyList()
)

data class BackupRestoreSummary(
    val settings: AppSettings,
    val importedPromptsCount: Int
)

object SettingsBackupManager {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        securePrefs: SecurePrefs,
        replyPromptDao: ReplyPromptDao
    ) = withContext(Dispatchers.IO) {
        val prompts = replyPromptDao.observeAllPrompts().first().map {
            BackupReplyPrompt(
                name = it.name,
                instructions = it.instructions,
                defaultContextMessages = it.defaultContextMessages,
                matchMyStyle = it.matchMyStyle
            )
        }
        val payload = FullBackupFile(
            version = 1,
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

        var addedPrompts = 0
        if (backup.replyPrompts.isNotEmpty()) {
            val existingNames = replyPromptDao.observeAllPrompts().first()
                .map { it.name.trim().lowercase() }
                .toSet()
            val toInsert = backup.replyPrompts
                .filter { it.name.isNotBlank() && it.instructions.isNotBlank() }
                .filter { it.name.trim().lowercase() !in existingNames }
                .map {
                    ReplyPromptEntity(
                        name = it.name.trim(),
                        instructions = it.instructions.trim(),
                        defaultContextMessages = it.defaultContextMessages.coerceIn(5, 2000),
                        matchMyStyle = it.matchMyStyle
                    )
                }
            if (toInsert.isNotEmpty()) {
                replyPromptDao.insertPrompts(toInsert)
                addedPrompts = toInsert.size
            }
        }

        BackupRestoreSummary(
            settings = restoredSettings,
            importedPromptsCount = addedPrompts
        )
    }
}

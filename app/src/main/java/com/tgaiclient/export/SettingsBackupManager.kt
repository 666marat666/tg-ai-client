package com.tgaiclient.export

import android.content.Context
import android.net.Uri
import com.tgaiclient.ai.TranscriptFormatter
import com.tgaiclient.data.db.ChatDao
import com.tgaiclient.data.db.ChatEntity
import com.tgaiclient.data.db.ChatReplyPrefsEntity
import com.tgaiclient.data.db.ContactDossierDao
import com.tgaiclient.data.db.ContactDossierEntity
import com.tgaiclient.data.db.MessageDao
import com.tgaiclient.data.db.MessageEntity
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
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class BackupPromptAttachment(
    val fileName: String,
    val mimeType: String = "text/plain",
    val extractedText: String,
    val sizeBytes: Long = 0L,
    val zipEntryPath: String? = null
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
data class BackupChatReplyPref(
    val chatId: Long,
    val activePromptName: String?,
    val contextMessageCount: Int = 50,
    val guardScheduledReplies: Boolean = true
)

@Serializable
data class BackupContactDossier(
    val chatId: Long,
    val markdownContent: String,
    val lastAnalyzedMsgId: Long? = null,
    val autoIncludeInContext: Boolean = true,
    val updatedAt: Long = 0L
)

@Serializable
data class BackupChatRecord(
    val id: Long,
    val title: String,
    val username: String? = null,
    val chatType: String = "private",
    val lastSyncedAt: Long? = null
)

@Serializable
data class BackupMessageRecord(
    val chatId: Long,
    val id: Long,
    val senderId: Long? = null,
    val senderName: String,
    val isOutgoing: Boolean,
    val dateEpochSec: Long,
    val text: String,
    val replyToMsgId: Long? = null,
    val mediaType: String? = null,
    val zipMediaEntryPath: String? = null
)

@Serializable
data class PromptsVaultPayload(
    val version: Int = 2,
    val replyPrompts: List<BackupReplyPrompt> = emptyList()
)

@Serializable
data class FullBackupFile(
    val version: Int = 4,
    val exportedAtIso: String = "",
    val settings: PortableSettingsSnapshot = PortableSettingsSnapshot(),
    val replyPrompts: List<BackupReplyPrompt> = emptyList(),
    val chatReplyPrefs: List<BackupChatReplyPref> = emptyList(),
    val chats: List<BackupChatRecord> = emptyList(),
    val messages: List<BackupMessageRecord> = emptyList(),
    val dossiers: List<BackupContactDossier> = emptyList()
)

data class BackupRestoreSummary(
    val settings: AppSettings,
    val importedPromptsCount: Int,
    val updatedPromptsCount: Int = 0,
    val importedAttachmentsCount: Int,
    val importedChatsCount: Int = 0,
    val importedMessagesCount: Int = 0,
    val importedMediaFilesCount: Int = 0,
    val importedDossiersCount: Int = 0
)

/**
 * In-memory representation of a binary file bundled inside a ZIP backup (used for pure JVM testing and restore).
 */
data class ZipBinaryPayload(
    val manifestData: FullBackupFile,
    val binaryEntries: Map<String, ByteArray>
)

object SettingsBackupManager {
    private const val PROMPTS_VAULT_FILE = "tg_ai_prompts_vault.bin"
    const val MANIFEST_ENTRY_NAME = "backup_manifest.json"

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
     * Parses backup JSON from v1.3.0, v1.4.0, v1.5.x, v1.6.0+ and gracefully recovers from:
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

        val candidate = extractFirstJsonObject(cleaned) ?: cleaned

        val rootObj = try {
            json.parseToJsonElement(candidate).jsonObject
        } catch (e: Exception) {
            throw IllegalArgumentException(
                "Файл не является корректным бэкапом настроек (${e.message?.take(120)})"
            )
        }

        if ("chatId" in rootObj && "messages" in rootObj && "settings" !in rootObj) {
            throw IllegalArgumentException(
                "Это файл экспорта одного чата, а не полный бэкап. Выберите архив tg-ai-client-backup.zip или .json."
            )
        }

        if ("settings" !in rootObj && ("apiId" in rootObj || "apiHash" in rootObj || "geminiApiKey" in rootObj || "openAiApiKey" in rootObj)) {
            val flatSettings = json.decodeFromString<PortableSettingsSnapshot>(candidate)
            return FullBackupFile(version = 1, settings = flatSettings, replyPrompts = emptyList())
        }

        return json.decodeFromString<FullBackupFile>(candidate)
    }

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

    fun isZipMagicBytes(header: ByteArray, readLen: Int): Boolean {
        return readLen >= 4 &&
            header[0] == 0x50.toByte() && // 'P'
            header[1] == 0x4B.toByte() && // 'K'
            (header[2] == 0x03.toByte() || header[2] == 0x05.toByte() || header[2] == 0x07.toByte())
    }

    /**
     * Writes a human-browsable AND machine-restorable ZIP archive containing:
     * - README.txt
     * - settings.json
     * - prompts/<NN_PromptName>/prompt.md
     * - prompts/<NN_PromptName>/files/<originalFile> + <originalFile>.extracted.txt
     * - chats/<ChatTitle_id>/history.txt + history.json + media/<files>
     * - backup_manifest.json
     */
    fun writeFullZipArchive(
        outputStream: OutputStream,
        settings: PortableSettingsSnapshot,
        promptsWithFiles: List<Pair<BackupReplyPrompt, List<File?>>>,
        chatReplyPrefs: List<BackupChatReplyPref>,
        chats: List<ChatEntity>,
        messages: List<MessageEntity>,
        includeChatMedia: Boolean,
        dossiers: List<ContactDossierEntity> = emptyList()
    ) {
        val usedEntryNames = HashSet<String>()
        fun uniqueEntry(desired: String): String {
            val clean = desired.trimStart('/')
            if (usedEntryNames.add(clean)) return clean
            val dot = clean.lastIndexOf('.')
            val slash = clean.lastIndexOf('/')
            var counter = 2
            while (true) {
                val candidate = if (dot > slash) {
                    "${clean.substring(0, dot)}_$counter${clean.substring(dot)}"
                } else {
                    "${clean}_$counter"
                }
                if (usedEntryNames.add(candidate)) return candidate
                counter++
            }
        }

        val timestampIso = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

        ZipOutputStream(outputStream.buffered()).use { zip ->
            fun putTextEntry(path: String, content: String): String {
                val entryName = uniqueEntry(path)
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                return entryName
            }

            fun putFileEntry(path: String, file: File): String {
                val entryName = uniqueEntry(path)
                zip.putNextEntry(ZipEntry(entryName))
                file.inputStream().buffered().use { input -> input.copyTo(zip) }
                zip.closeEntry()
                return entryName
            }

            // 1. Human-readable settings.json
            putTextEntry("settings.json", json.encodeToString(settings))

            // 2. Prompts + original attached documents + human-readable prompt.md
            val manifestPrompts = mutableListOf<BackupReplyPrompt>()
            var totalPromptFiles = 0

            promptsWithFiles.forEachIndexed { index, (prompt, localFiles) ->
                val folderSlug = String.format(
                    Locale.US,
                    "%02d_%s",
                    index + 1,
                    sanitizeSegment(prompt.name, "prompt_${index + 1}")
                )

                val promptMd = buildString {
                    appendLine("# ${prompt.name}")
                    appendLine()
                    appendLine("- Контекст по умолчанию: ${prompt.defaultContextMessages} последних сообщений")
                    appendLine("- Копировать мой стиль письма: ${if (prompt.matchMyStyle) "Да" else "Нет"}")
                    appendLine("- Прикреплённых файлов: ${prompt.attachments.size}")
                    appendLine()
                    appendLine("## Инструкция / Цель")
                    appendLine(prompt.instructions)
                    if (prompt.attachments.isNotEmpty()) {
                        appendLine()
                        appendLine("## Прикреплённые документы")
                        prompt.attachments.forEach { att ->
                            appendLine("- `${att.fileName}` (${att.mimeType}, ${att.extractedText.length} симв.)")
                        }
                    }
                }
                putTextEntry("prompts/$folderSlug/prompt.md", promptMd)

                val manifestAttachments = prompt.attachments.mapIndexed { attIdx, att ->
                    val safeFileName = sanitizeFileName(att.fileName, "document_${attIdx + 1}.txt")
                    val srcFile = localFiles.getOrNull(attIdx)
                    val savedBinaryEntry = if (srcFile != null && srcFile.exists() && srcFile.isFile) {
                        putFileEntry("prompts/$folderSlug/files/$safeFileName", srcFile)
                    } else {
                        // Fallback if raw file was missing: write extracted text as readable file
                        val txtName = if (safeFileName.endsWith(".txt", ignoreCase = true)) {
                            safeFileName
                        } else {
                            "$safeFileName.txt"
                        }
                        putTextEntry("prompts/$folderSlug/files/$txtName", att.extractedText)
                    }

                    // If the original file wasn't plain .txt/.md, also write a sidecar .extracted.txt for easy reading
                    val lower = safeFileName.lowercase()
                    if (!lower.endsWith(".txt") && !lower.endsWith(".md") && att.extractedText.isNotBlank()) {
                        putTextEntry(
                            "prompts/$folderSlug/files/$safeFileName.extracted.txt",
                            att.extractedText
                        )
                    }
                    totalPromptFiles++
                    att.copy(zipEntryPath = savedBinaryEntry)
                }

                manifestPrompts += prompt.copy(attachments = manifestAttachments)
            }

            // 3. Indexed Chats + human-readable history.txt + history.json + optional media
            val messagesByChat = messages.groupBy { it.chatId }
            val manifestChats = chats.map { c ->
                BackupChatRecord(
                    id = c.id,
                    title = c.title,
                    username = c.username,
                    chatType = c.chatType,
                    lastSyncedAt = c.lastSyncedAt
                )
            }
            val manifestMessages = mutableListOf<BackupMessageRecord>()
            var totalChatMediaFiles = 0

            val chatsById = chats.associateBy { it.id }
            val dossiersByChat = dossiers.associateBy { it.chatId }
            val allChatIds = (chats.map { it.id } + messagesByChat.keys + dossiersByChat.keys).distinct()

            for (chatId in allChatIds) {
                val chat = chatsById[chatId]
                val chatTitle = chat?.title ?: "chat_$chatId"
                val chatMsgs = messagesByChat[chatId].orEmpty().sortedWith(
                    compareBy<MessageEntity> { it.dateEpochSec }.thenBy { it.id }
                )
                val chatFolder = "chats/${sanitizeSegment(chatTitle, "chat")}_$chatId"

                dossiersByChat[chatId]?.let { dossier ->
                    if (dossier.markdownContent.isNotBlank()) {
                        putTextEntry("$chatFolder/dossier.md", dossier.markdownContent)
                    }
                }

                if (chatMsgs.isNotEmpty()) {
                    val txtTranscript = buildString {
                        appendLine("# Чат: $chatTitle (ID: $chatId)")
                        if (chat != null) {
                            appendLine("# Тип: ${chat.chatType}" + (chat.username?.let { " (@$it)" } ?: ""))
                        }
                        appendLine("# Сообщений в архиве: ${chatMsgs.size}")
                        appendLine()
                        append(TranscriptFormatter.formatTranscript(chatMsgs))
                    }
                    putTextEntry("$chatFolder/history.txt", txtTranscript)
                }

                val chatMsgRecords = mutableListOf<BackupMessageRecord>()
                for (m in chatMsgs) {
                    var mediaZipPath: String? = null
                    if (includeChatMedia && !m.mediaLocalPath.isNullOrBlank()) {
                        val mediaFile = File(m.mediaLocalPath)
                        if (mediaFile.exists() && mediaFile.isFile && mediaFile.length() > 0L) {
                            val safeMediaName = sanitizeFileName(mediaFile.name, "msg_${m.id}.bin")
                            mediaZipPath = putFileEntry("$chatFolder/media/$safeMediaName", mediaFile)
                            totalChatMediaFiles++
                        }
                    }
                    val rec = BackupMessageRecord(
                        chatId = m.chatId,
                        id = m.id,
                        senderId = m.senderId,
                        senderName = m.senderName,
                        isOutgoing = m.isOutgoing,
                        dateEpochSec = m.dateEpochSec,
                        text = m.text,
                        replyToMsgId = m.replyToMsgId,
                        mediaType = m.mediaType,
                        zipMediaEntryPath = mediaZipPath
                    )
                    chatMsgRecords += rec
                    manifestMessages += rec
                }

                if (chatMsgRecords.isNotEmpty()) {
                    putTextEntry("$chatFolder/history.json", json.encodeToString(chatMsgRecords))
                }
            }

            // 4. Human-readable README.txt at the root of the ZIP
            val readme = buildString {
                appendLine("TG AI Client — Полный архив данных (ZIP)")
                appendLine("Дата создания: $timestampIso")
                appendLine("========================================")
                appendLine()
                appendLine("Содержимое архива (можно открывать на любом телефоне или ПК без приложения):")
                appendLine("- settings.json        : API-ключи и настройки AI-провайдеров")
                appendLine("- prompts/             : Все кастомные промпты (prompt.md) и оригиналы прикреплённых документов (files/)")
                appendLine("- chats/               : Проиндексированные переписки в читаемом формате (history.txt, history.json) и медиа")
                appendLine("- backup_manifest.json : Системный манифест для 1-тап восстановления обратно в TG AI Client")
                appendLine()
                appendLine("Статистика бэкапа:")
                appendLine("- Кастомных промптов : ${manifestPrompts.size}")
                appendLine("- Документов промптов: $totalPromptFiles")
                appendLine("- Чатов в базе       : ${manifestChats.size}")
                appendLine("- Сообщений в базе   : ${manifestMessages.size}")
                appendLine("- Медиафайлов чатов  : $totalChatMediaFiles")
            }
            putTextEntry("README.txt", readme)

            val manifestDossiers = dossiers.map { d ->
                BackupContactDossier(
                    chatId = d.chatId,
                    markdownContent = d.markdownContent,
                    lastAnalyzedMsgId = d.lastAnalyzedMsgId,
                    autoIncludeInContext = d.autoIncludeInContext,
                    updatedAt = d.updatedAt
                )
            }

            // 5. Machine-restorable manifest
            val manifest = FullBackupFile(
                version = 4,
                exportedAtIso = timestampIso,
                settings = settings,
                replyPrompts = manifestPrompts,
                chatReplyPrefs = chatReplyPrefs,
                chats = manifestChats,
                messages = manifestMessages,
                dossiers = manifestDossiers
            )
            putTextEntry(MANIFEST_ENTRY_NAME, serializeBackup(manifest))
            zip.finish()
        }
    }

    /**
     * Reads a ZIP backup into memory (manifest + binary entries map) — pure JVM testable.
     */
    fun readZipBackupToMemory(inputStream: InputStream): ZipBinaryPayload {
        var manifestRaw: String? = null
        var fallbackSettingsRaw: String? = null
        val binaries = LinkedHashMap<String, ByteArray>()

        ZipInputStream(BufferedInputStream(inputStream)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val cleanName = sanitizeZipEntryPath(entry.name)
                if (!entry.isDirectory && cleanName != null) {
                    val bytes = zip.readBytes()
                    when (cleanName) {
                        MANIFEST_ENTRY_NAME -> manifestRaw = bytes.toString(Charsets.UTF_8)
                        "settings.json" -> fallbackSettingsRaw = bytes.toString(Charsets.UTF_8)
                        else -> binaries[cleanName] = bytes
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val manifest = when {
            !manifestRaw.isNullOrBlank() -> parseBackupJson(manifestRaw!!)
            !fallbackSettingsRaw.isNullOrBlank() -> parseBackupJson(fallbackSettingsRaw!!)
            else -> throw IllegalArgumentException(
                "В ZIP-архиве не найден backup_manifest.json или settings.json. Выберите корректный архив бэкапа TG AI Client."
            )
        }

        return ZipBinaryPayload(manifestData = manifest, binaryEntries = binaries)
    }

    internal fun sanitizeZipEntryPath(entryName: String): String? {
        val normalized = entryName.replace('\\', '/').trim().trim('/')
        if (normalized.isEmpty()) return null
        val segments = normalized.split('/')
        if (segments.any { it == ".." || it == "." || it.isBlank() }) return null
        return normalized
    }

    suspend fun mirrorPromptsToAutoBackupVault(
        context: Context,
        securePrefs: SecurePrefs,
        replyPromptDao: ReplyPromptDao
    ) = withContext(Dispatchers.IO) {
        try {
            val backupPrompts = buildBackupPromptsWithFiles(replyPromptDao).map { it.first }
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
            importPromptsWithAttachments(
                context = context,
                replyPromptDao = replyPromptDao,
                prompts = payload.replyPrompts,
                extractedBinaries = emptyMap()
            )
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Exports EVERYTHING (keys, settings, prompts, original attached documents, per-chat prompt prefs,
     * indexed chats, messages, and optionally downloaded chat media) into a human-browsable ZIP archive.
     */
    suspend fun exportFullZipToUri(
        context: Context,
        uri: Uri,
        securePrefs: SecurePrefs,
        replyPromptDao: ReplyPromptDao,
        chatDao: ChatDao,
        messageDao: MessageDao,
        dossierDao: ContactDossierDao? = null,
        includeChatMedia: Boolean = true
    ) = withContext(Dispatchers.IO) {
        val promptsWithFiles = buildBackupPromptsWithFiles(replyPromptDao)
        val promptNameById = replyPromptDao.getAllPromptsList().associate { it.id to it.name }
        val chatPrefs = replyPromptDao.getAllChatReplyPrefs().map { pref ->
            BackupChatReplyPref(
                chatId = pref.chatId,
                activePromptName = pref.activePromptId?.let { promptNameById[it] },
                contextMessageCount = pref.contextMessageCount,
                guardScheduledReplies = pref.guardScheduledReplies
            )
        }
        val allChats = chatDao.getAllChats()
        val allMessages = messageDao.getAllMessages()
        val allDossiers = dossierDao?.getAllDossiers().orEmpty()

        val stream = try {
            context.contentResolver.openOutputStream(uri, "wt")
        } catch (_: Throwable) {
            context.contentResolver.openOutputStream(uri)
        } ?: throw IllegalStateException("Не удалось открыть файл для записи")

        stream.use { out ->
            writeFullZipArchive(
                outputStream = out,
                settings = securePrefs.exportSnapshot(),
                promptsWithFiles = promptsWithFiles,
                chatReplyPrefs = chatPrefs,
                chats = allChats,
                messages = allMessages,
                includeChatMedia = includeChatMedia,
                dossiers = allDossiers
            )
            out.flush()
        }
    }

    /**
     * Imports either a full `.zip` backup archive OR a legacy `.json` backup seamlessly.
     */
    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        securePrefs: SecurePrefs,
        replyPromptDao: ReplyPromptDao,
        chatDao: ChatDao? = null,
        messageDao: MessageDao? = null,
        dossierDao: ContactDossierDao? = null
    ): BackupRestoreSummary = withContext(Dispatchers.IO) {
        val rawStream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Не удалось прочитать файл бэкапа")

        val (backup, extractedFilesDir) = rawStream.use { input ->
            val pushback = PushbackInputStream(BufferedInputStream(input), 4)
            val header = ByteArray(4)
            var totalRead = 0
            while (totalRead < 4) {
                val n = pushback.read(header, totalRead, 4 - totalRead)
                if (n <= 0) break
                totalRead += n
            }
            if (totalRead == 0) {
                throw IllegalArgumentException(
                    "Файл бэкапа пустой (0 байт). Сохраните бэкап заново и дождитесь уведомления о сохранении."
                )
            }
            pushback.unread(header, 0, totalRead)

            if (isZipMagicBytes(header, totalRead)) {
                extractZipBackupToTempDir(context, pushback)
            } else {
                val jsonText = pushback.readBytes().toString(Charsets.UTF_8)
                parseBackupJson(jsonText) to null
            }
        }

        try {
            val restoredSettings = securePrefs.importSnapshot(backup.settings)

            val binaryFileLookup: Map<String, File> = if (extractedFilesDir != null) {
                extractedFilesDir.walkTopDown()
                    .filter { it.isFile }
                    .associateBy { it.relativeTo(extractedFilesDir).invariantSeparatorsPath }
            } else {
                emptyMap()
            }

            val (addedPrompts, updatedPrompts, addedAttachments) = importPromptsWithAttachments(
                context = context,
                replyPromptDao = replyPromptDao,
                prompts = backup.replyPrompts,
                extractedBinaries = binaryFileLookup
            )

            // Restore per-chat prompt preferences mapped by prompt name
            if (backup.chatReplyPrefs.isNotEmpty()) {
                val promptIdByName = replyPromptDao.getAllPromptsList()
                    .associate { it.name.trim().lowercase() to it.id }
                val entities = backup.chatReplyPrefs.map { pref ->
                    ChatReplyPrefsEntity(
                        chatId = pref.chatId,
                        activePromptId = pref.activePromptName?.trim()?.lowercase()?.let { promptIdByName[it] },
                        contextMessageCount = pref.contextMessageCount.coerceIn(5, 2000),
                        guardScheduledReplies = pref.guardScheduledReplies
                    )
                }
                replyPromptDao.insertChatReplyPrefs(entities)
            }

            // Restore indexed chats, messages, and bundled chat media if present
            var restoredChats = 0
            var restoredMessages = 0
            var restoredMediaFiles = 0

            if (chatDao != null && backup.chats.isNotEmpty()) {
                val existingChats = chatDao.getAllChats().associateBy { it.id }
                val mergedChats = backup.chats.map { bc ->
                    val existing = existingChats[bc.id]
                    val mergedLastSync = listOfNotNull(existing?.lastSyncedAt, bc.lastSyncedAt).maxOrNull()
                    ChatEntity(
                        id = bc.id,
                        title = bc.title.ifBlank { existing?.title ?: "Чат #${bc.id}" },
                        username = bc.username ?: existing?.username,
                        chatType = bc.chatType.ifBlank { existing?.chatType ?: "private" },
                        lastSyncedAt = mergedLastSync
                    )
                }
                chatDao.upsertChats(mergedChats)
                restoredChats = mergedChats.size
            }

            if (messageDao != null && backup.messages.isNotEmpty()) {
                val msgEntities = backup.messages.map { bm ->
                    var restoredMediaPath: String? = null
                    val mediaEntry = bm.zipMediaEntryPath
                    if (!mediaEntry.isNullOrBlank()) {
                        val tempMedia = binaryFileLookup[mediaEntry]
                        if (tempMedia != null && tempMedia.exists()) {
                            val chatMediaDir = File(context.filesDir, "media/${bm.chatId}").apply { mkdirs() }
                            val destFile = File(chatMediaDir, sanitizeFileName(tempMedia.name, "msg_${bm.id}.bin"))
                            try {
                                tempMedia.copyTo(destFile, overwrite = true)
                                restoredMediaPath = destFile.absolutePath
                                restoredMediaFiles++
                            } catch (_: Throwable) {
                            }
                        }
                    }
                    MessageEntity(
                        chatId = bm.chatId,
                        id = bm.id,
                        senderId = bm.senderId,
                        senderName = bm.senderName,
                        isOutgoing = bm.isOutgoing,
                        dateEpochSec = bm.dateEpochSec,
                        text = bm.text,
                        replyToMsgId = bm.replyToMsgId,
                        mediaType = bm.mediaType,
                        mediaLocalPath = restoredMediaPath
                    )
                }
                msgEntities.chunked(500).forEach { chunk ->
                    messageDao.upsertMessages(chunk)
                }
                restoredMessages = msgEntities.size
            }

            var restoredDossiers = 0
            if (dossierDao != null && backup.dossiers.isNotEmpty()) {
                val entities = backup.dossiers.map { bd ->
                    ContactDossierEntity(
                        chatId = bd.chatId,
                        markdownContent = bd.markdownContent,
                        lastAnalyzedMsgId = bd.lastAnalyzedMsgId,
                        autoIncludeInContext = bd.autoIncludeInContext,
                        updatedAt = if (bd.updatedAt > 0L) bd.updatedAt else System.currentTimeMillis()
                    )
                }
                dossierDao.upsertDossiers(entities)
                restoredDossiers = entities.size
            }

            mirrorPromptsToAutoBackupVault(context, securePrefs, replyPromptDao)

            BackupRestoreSummary(
                settings = restoredSettings,
                importedPromptsCount = addedPrompts,
                updatedPromptsCount = updatedPrompts,
                importedAttachmentsCount = addedAttachments,
                importedChatsCount = restoredChats,
                importedMessagesCount = restoredMessages,
                importedMediaFilesCount = restoredMediaFiles,
                importedDossiersCount = restoredDossiers
            )
        } finally {
            extractedFilesDir?.deleteRecursively()
        }
    }

    private fun extractZipBackupToTempDir(
        context: Context,
        inputStream: InputStream
    ): Pair<FullBackupFile, File> {
        val tempDir = File(context.cacheDir, "zip_restore_${System.currentTimeMillis()}").apply {
            deleteRecursively()
            mkdirs()
        }
        var manifestRaw: String? = null
        var fallbackSettingsRaw: String? = null

        try {
            ZipInputStream(BufferedInputStream(inputStream)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val cleanName = sanitizeZipEntryPath(entry.name)
                    if (!entry.isDirectory && cleanName != null) {
                        when (cleanName) {
                            MANIFEST_ENTRY_NAME -> manifestRaw = zip.readBytes().toString(Charsets.UTF_8)
                            "settings.json" -> fallbackSettingsRaw = zip.readBytes().toString(Charsets.UTF_8)
                            else -> {
                                val outFile = File(tempDir, cleanName)
                                outFile.parentFile?.mkdirs()
                                outFile.outputStream().buffered().use { out -> zip.copyTo(out) }
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }

            val manifest = when {
                !manifestRaw.isNullOrBlank() -> parseBackupJson(manifestRaw!!)
                !fallbackSettingsRaw.isNullOrBlank() -> parseBackupJson(fallbackSettingsRaw!!)
                else -> throw IllegalArgumentException(
                    "В ZIP-архиве не найден backup_manifest.json или settings.json. Выберите архив бэкапа TG AI Client."
                )
            }
            return manifest to tempDir
        } catch (e: Throwable) {
            tempDir.deleteRecursively()
            throw e
        }
    }

    private suspend fun buildBackupPromptsWithFiles(
        replyPromptDao: ReplyPromptDao
    ): List<Pair<BackupReplyPrompt, List<File?>>> {
        val prompts = replyPromptDao.getAllPromptsList()
        val attachmentsByPrompt = replyPromptDao.getAllAttachments().groupBy { it.promptId }
        return prompts.map { prompt ->
            val rawAtts = attachmentsByPrompt[prompt.id].orEmpty()
            val files = rawAtts.map { att ->
                att.localFilePath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
            }
            val backupPrompt = BackupReplyPrompt(
                name = prompt.name,
                instructions = prompt.instructions,
                defaultContextMessages = prompt.defaultContextMessages,
                matchMyStyle = prompt.matchMyStyle,
                attachments = rawAtts.map { att ->
                    BackupPromptAttachment(
                        fileName = att.fileName,
                        mimeType = att.mimeType,
                        extractedText = att.extractedText,
                        sizeBytes = att.sizeBytes
                    )
                }
            )
            backupPrompt to files
        }
    }

    private suspend fun importPromptsWithAttachments(
        context: Context,
        replyPromptDao: ReplyPromptDao,
        prompts: List<BackupReplyPrompt>,
        extractedBinaries: Map<String, File>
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

                    // Prefer copying the original binary document (.pdf/.docx/.txt) from the ZIP if bundled
                    val bundledBinary = att.zipEntryPath?.let { extractedBinaries[it] }
                    val restoredPath = if (bundledBinary != null && bundledBinary.exists()) {
                        try {
                            val dir = File(context.filesDir, "prompt_attachments").apply { mkdirs() }
                            val safe = sanitizeFileName(att.fileName, "restored.bin")
                            val dest = File(dir, "p${promptId}_${System.currentTimeMillis()}_$safe")
                            bundledBinary.copyTo(dest, overwrite = true)
                            dest.absolutePath
                        } catch (_: Throwable) {
                            DocumentTextExtractor.writeExtractedCopyForRestore(
                                context = context,
                                promptId = promptId,
                                fileName = att.fileName,
                                extractedText = att.extractedText
                            )
                        }
                    } else {
                        DocumentTextExtractor.writeExtractedCopyForRestore(
                            context = context,
                            promptId = promptId,
                            fileName = att.fileName,
                            extractedText = att.extractedText
                        )
                    }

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

    internal fun sanitizeSegment(raw: String, fallback: String): String {
        return raw
            .replace(Regex("[^\\p{L}\\p{N}_-]+"), "_")
            .trim('_')
            .take(40)
            .ifBlank { fallback }
    }

    internal fun sanitizeFileName(raw: String, fallback: String): String {
        return raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^\\p{L}\\p{N}._-]+"), "_")
            .trim('_')
            .take(80)
            .ifBlank { fallback }
    }
}

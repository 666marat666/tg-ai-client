package com.tgaiclient.sync

import android.content.Context
import com.tgaiclient.data.db.ChatDao
import com.tgaiclient.data.db.MessageDao
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.tdlib.MessageMapper
import com.tgaiclient.tdlib.TdLibManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.coroutineContext

data class SyncRequest(
    val chatId: Long,
    val chatTitle: String,
    val messageLimit: Int = 500, // 0 = all available history
    val downloadMedia: Boolean = false,
    val incrementalOnly: Boolean = true
)

data class SyncProgress(
    val isRunning: Boolean = false,
    val chatId: Long? = null,
    val chatTitle: String = "",
    val processedMessages: Int = 0,
    val downloadedMedia: Int = 0,
    val targetLimit: Int = 0,
    val statusText: String = "",
    val error: String? = null,
    val finished: Boolean = false
)

class ChatSyncManager(
    private val context: Context,
    private val tdLibManager: TdLibManager,
    private val chatDao: ChatDao,
    private val messageDao: MessageDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeJob: Job? = null

    private val _progress = MutableStateFlow(SyncProgress())
    val progress: StateFlow<SyncProgress> = _progress.asStateFlow()

    fun startSync(
        request: SyncRequest,
        onProgressChanged: (SyncProgress) -> Unit = {},
        onCompleted: () -> Unit = {}
    ) {
        activeJob?.cancel()
        activeJob = scope.launch {
            runSync(request, onProgressChanged, onCompleted)
        }
    }

    fun stopSync() {
        activeJob?.cancel()
        activeJob = null
        val current = _progress.value
        if (current.isRunning) {
            _progress.value = current.copy(
                isRunning = false,
                statusText = "Остановлено пользователем",
                finished = true
            )
        }
    }

    fun clearFinishedStatus() {
        if (!_progress.value.isRunning) {
            _progress.value = SyncProgress()
        }
    }

    private suspend fun runSync(
        request: SyncRequest,
        onProgressChanged: (SyncProgress) -> Unit,
        onCompleted: () -> Unit
    ) {
        fun emit(state: SyncProgress) {
            _progress.value = state
            onProgressChanged(state)
        }

        val maxSavedId = if (request.incrementalOnly) {
            messageDao.getMaxMessageId(request.chatId)
        } else {
            null
        }

        var processed = 0
        var mediaDownloaded = 0
        var fromMessageId = 0L
        var reachedStopCondition = false

        emit(
            SyncProgress(
                isRunning = true,
                chatId = request.chatId,
                chatTitle = request.chatTitle,
                processedMessages = 0,
                downloadedMedia = 0,
                targetLimit = request.messageLimit,
                statusText = "Запрос истории чата..."
            )
        )

        val mediaChatDir = File(context.filesDir, "media/${request.chatId}").apply {
            if (request.downloadMedia) mkdirs()
        }

        try {
            var emptyRetries = 0
            while (coroutineContext.isActive && !reachedStopCondition) {
                val remaining = if (request.messageLimit > 0) {
                    request.messageLimit - processed
                } else {
                    100
                }
                if (remaining <= 0) break

                val batchLimit = remaining.coerceIn(1, 100)
                val messages = tdLibManager.getChatHistory(
                    chatId = request.chatId,
                    fromMessageId = fromMessageId,
                    limit = batchLimit
                )

                if (messages.isEmpty()) {
                    // TDLib occasionally needs one retry after warming cache for the first remote page
                    if (emptyRetries < 1 && processed <= 1) {
                        emptyRetries++
                        delay(400)
                        continue
                    }
                    break
                }
                emptyRetries = 0

                val entitiesBatch = mutableListOf<MessageEntity>()
                for (msg in messages) {
                    if (!coroutineContext.isActive) throw CancellationException()

                    if (maxSavedId != null && msg.id <= maxSavedId) {
                        reachedStopCondition = true
                        break
                    }

                    val outgoing = tdLibManager.isMessageOutgoing(msg)
                    val (senderId, senderName) = tdLibManager.resolveSenderName(
                        sender = msg.senderId,
                        isOutgoing = outgoing
                    )
                    val extracted = MessageMapper.extractContent(msg.content)

                    var localMediaPath: String? = null
                    if (request.downloadMedia && extracted.tdFile != null) {
                        emit(
                            _progress.value.copy(
                                processedMessages = processed,
                                downloadedMedia = mediaDownloaded,
                                statusText = "Скачивание медиа (${extracted.mediaType})..."
                            )
                        )
                        val downloadedSrc = tdLibManager.downloadFileToLocal(extracted.tdFile)
                        if (downloadedSrc != null) {
                            val srcFile = File(downloadedSrc)
                            if (srcFile.exists() && srcFile.length() > 0L) {
                                val ext = extracted.fileExtension.ifBlank { "bin" }
                                val destFile = File(mediaChatDir, "msg_${msg.id}.$ext")
                                try {
                                    srcFile.copyTo(destFile, overwrite = true)
                                    localMediaPath = destFile.absolutePath
                                    mediaDownloaded++
                                } catch (_: Throwable) {
                                    localMediaPath = srcFile.absolutePath
                                    mediaDownloaded++
                                }
                            }
                        }
                    }

                    entitiesBatch += MessageEntity(
                        chatId = request.chatId,
                        id = msg.id,
                        senderId = senderId,
                        senderName = senderName,
                        isOutgoing = outgoing,
                        dateEpochSec = msg.date.toLong(),
                        text = extracted.text,
                        replyToMsgId = MessageMapper.extractReplyToMessageId(msg),
                        mediaType = extracted.mediaType,
                        mediaLocalPath = localMediaPath
                    )
                    processed++

                    if (request.messageLimit > 0 && processed >= request.messageLimit) {
                        reachedStopCondition = true
                        break
                    }
                }

                if (entitiesBatch.isNotEmpty()) {
                    messageDao.upsertMessages(entitiesBatch)
                }

                emit(
                    SyncProgress(
                        isRunning = true,
                        chatId = request.chatId,
                        chatTitle = request.chatTitle,
                        processedMessages = processed,
                        downloadedMedia = mediaDownloaded,
                        targetLimit = request.messageLimit,
                        statusText = "Индексация: $processed сообщ., $mediaDownloaded медиа"
                    )
                )

                val oldestId = messages.minOfOrNull { it.id } ?: break
                if (oldestId == fromMessageId) break
                fromMessageId = oldestId

                // Polite pacing to avoid Telegram FloodWait on huge histories
                delay(120)
            }

            chatDao.updateLastSyncedAt(request.chatId, System.currentTimeMillis())

            emit(
                SyncProgress(
                    isRunning = false,
                    chatId = request.chatId,
                    chatTitle = request.chatTitle,
                    processedMessages = processed,
                    downloadedMedia = mediaDownloaded,
                    targetLimit = request.messageLimit,
                    statusText = "Готово: обработано $processed сообщ., медиа $mediaDownloaded",
                    finished = true
                )
            )
        } catch (_: CancellationException) {
            emit(
                SyncProgress(
                    isRunning = false,
                    chatId = request.chatId,
                    chatTitle = request.chatTitle,
                    processedMessages = processed,
                    downloadedMedia = mediaDownloaded,
                    targetLimit = request.messageLimit,
                    statusText = "Остановлено ($processed сообщ., $mediaDownloaded медиа)",
                    finished = true
                )
            )
        } catch (e: Exception) {
            emit(
                SyncProgress(
                    isRunning = false,
                    chatId = request.chatId,
                    chatTitle = request.chatTitle,
                    processedMessages = processed,
                    downloadedMedia = mediaDownloaded,
                    targetLimit = request.messageLimit,
                    statusText = "Ошибка синхронизации",
                    error = e.message ?: "Неизвестная ошибка",
                    finished = true
                )
            )
        } finally {
            onCompleted()
        }
    }
}

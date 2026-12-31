package com.tgaiclient.tdlib

import android.content.Context
import android.os.Build
import com.tgaiclient.BuildConfig
import com.tgaiclient.data.db.ChatDao
import com.tgaiclient.data.db.ChatEntity
import com.tgaiclient.data.db.ChatReplyPrefsEntity
import com.tgaiclient.data.db.MessageDao
import com.tgaiclient.data.db.MessageEntity
import com.tgaiclient.data.db.ReplyPromptDao
import com.tgaiclient.data.prefs.SecurePrefs
import com.tgaiclient.sync.AutoSyncMonitorService
import com.tgaiclient.sync.MessageNotificationHelper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TdLibException(val code: Int, override val message: String) : Exception("TDLib [$code]: $message")

data class ScheduledMessageItem(
    val id: Long,
    val chatId: Long,
    val text: String,
    val sendDateEpochSec: Long
)

sealed interface AuthUiState {
    data object NeedApiCredentials : AuthUiState
    data object Initializing : AuthUiState
    data object WaitPhoneNumber : AuthUiState
    data class WaitCode(val deliveryHint: String?) : AuthUiState
    data class WaitPassword(val passwordHint: String?) : AuthUiState
    data object Ready : AuthUiState
    data object LoggingOut : AuthUiState
    data class Error(val message: String) : AuthUiState
}

/**
 * Passive/stealth TDLib client wrapper.
 * NEVER invokes ViewMessages or OpenChat, and keeps online=false so read receipts
 * and active presence are never sent to peers.
 */
class TdLibManager(
    private val context: Context,
    private val securePrefs: SecurePrefs,
    private val chatDao: ChatDao,
    private val messageDao: MessageDao,
    private val replyPromptDao: ReplyPromptDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var client: Client? = null

    @Volatile
    private var waitingForParameters = false

    private val _authState = MutableStateFlow<AuthUiState>(
        if (securePrefs.settings.value.hasTelegramCredentials) AuthUiState.Initializing
        else AuthUiState.NeedApiCredentials
    )
    val authState: StateFlow<AuthUiState> = _authState.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _chatOrder = MutableStateFlow<List<Long>>(emptyList())
    val chatOrder: StateFlow<List<Long>> = _chatOrder.asStateFlow()

    private val _isLoadingChats = MutableStateFlow(false)
    val isLoadingChats: StateFlow<Boolean> = _isLoadingChats.asStateFlow()

    private val _fileUpdates = MutableSharedFlow<TdApi.File>(extraBufferCapacity = 64)
    val fileUpdates: SharedFlow<TdApi.File> = _fileUpdates.asSharedFlow()

    private val _sendFailures = MutableSharedFlow<Pair<Long, String>>(extraBufferCapacity = 16)
    val sendFailures: SharedFlow<Pair<Long, String>> = _sendFailures.asSharedFlow()

    private val _scheduledUpdates = MutableSharedFlow<Long>(extraBufferCapacity = 16)
    val scheduledUpdates: SharedFlow<Long> = _scheduledUpdates.asSharedFlow()

    private val _guardCancelledDrafts = MutableSharedFlow<Pair<Long, String>>(extraBufferCapacity = 16)
    val guardCancelledDrafts: SharedFlow<Pair<Long, String>> = _guardCancelledDrafts.asSharedFlow()

    private val userNameCache = ConcurrentHashMap<Long, String>()
    private val chatTitleCache = ConcurrentHashMap<Long, String>()
    private val ownUserId = MutableStateFlow<Long?>(null)

    @Synchronized
    fun ensureStarted() {
        val settings = securePrefs.settings.value
        if (!settings.hasTelegramCredentials) {
            _authState.value = AuthUiState.NeedApiCredentials
            return
        }
        if (client != null) {
            if (waitingForParameters) {
                submitTdlibParameters()
            }
            return
        }

        _authState.value = AuthUiState.Initializing
        _authError.value = null
        try {
            Client.setLogMessageHandler(0, null)
            try {
                Client.execute(TdApi.SetLogVerbosityLevel(1))
            } catch (_: Throwable) {
            }
            client = Client.create(
                { obj -> handleUpdate(obj) },
                { ex -> _authError.value = ex.message },
                { ex -> _authError.value = ex.message }
            )
        } catch (t: Throwable) {
            _authState.value = AuthUiState.Error("Не удалось инициализировать TDLib: ${t.message}")
        }
    }

    fun applyNewCredentials(apiId: Int, apiHash: String) {
        securePrefs.saveTelegramCredentials(apiId, apiHash)
        _authError.value = null
        ensureStarted()
    }

    fun clearAuthError() {
        _authError.value = null
    }

    private fun handleUpdate(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> handleAuthState(obj.authorizationState)
            is TdApi.UpdateFile -> _fileUpdates.tryEmit(obj.file)
            is TdApi.UpdateNewChat -> {
                val chat = obj.chat
                chatTitleCache[chat.id] = chat.title
            }
            is TdApi.UpdateNewMessage -> {
                val msg = obj.message
                if (msg.schedulingState == null) {
                    scope.launch {
                        if (!isMessageOutgoing(msg)) {
                            checkAndTriggerScheduledGuard(msg.chatId)
                        }
                        if (securePrefs.settings.value.autoSyncSyncedChats) {
                            handleIncomingAutoSyncMessage(msg)
                        }
                    }
                }
            }
            is TdApi.UpdateMessageSendSucceeded -> {
                val msg = obj.message
                val oldId = obj.oldMessageId
                scope.launch {
                    if (msg.schedulingState == null) {
                        val entity = toMessageEntity(msg)
                        messageDao.replaceMessage(oldId, entity)
                    } else {
                        _scheduledUpdates.tryEmit(msg.chatId)
                    }
                }
            }
            is TdApi.UpdateMessageSendFailed -> {
                val chatId = obj.message.chatId
                val oldId = obj.oldMessageId
                val reason = obj.error?.message ?: "Не удалось отправить сообщение"
                scope.launch {
                    if (obj.message.schedulingState == null) {
                        messageDao.deleteMessage(chatId, oldId)
                    } else {
                        _scheduledUpdates.tryEmit(chatId)
                    }
                    _sendFailures.tryEmit(chatId to reason)
                }
            }
        }
    }

    private fun handleAuthState(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                waitingForParameters = true
                if (securePrefs.settings.value.hasTelegramCredentials) {
                    submitTdlibParameters()
                } else {
                    _authState.value = AuthUiState.NeedApiCredentials
                }
            }

            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                waitingForParameters = false
                _authState.value = AuthUiState.WaitPhoneNumber
            }

            is TdApi.AuthorizationStateWaitCode -> {
                waitingForParameters = false
                val hint = state.codeInfo?.type?.javaClass?.simpleName
                    ?.removePrefix("AuthenticationCodeType")
                _authState.value = AuthUiState.WaitCode(hint)
            }

            is TdApi.AuthorizationStateWaitPassword -> {
                waitingForParameters = false
                _authState.value = AuthUiState.WaitPassword(
                    state.passwordHint?.takeIf { it.isNotBlank() }
                )
            }

            is TdApi.AuthorizationStateReady -> {
                waitingForParameters = false
                _authError.value = null
                _authState.value = AuthUiState.Ready
                scope.launch {
                    enableStealthOptions()
                    fetchMe()
                    refreshChats()
                    if (securePrefs.settings.value.autoSyncSyncedChats) {
                        AutoSyncMonitorService.start(context)
                        syncNewMessagesForPreviouslySyncedChats()
                    }
                }
            }

            is TdApi.AuthorizationStateLoggingOut,
            is TdApi.AuthorizationStateClosing -> {
                _authState.value = AuthUiState.LoggingOut
            }

            is TdApi.AuthorizationStateClosed -> {
                client = null
                waitingForParameters = false
                if (securePrefs.settings.value.hasTelegramCredentials) {
                    ensureStarted()
                } else {
                    _authState.value = AuthUiState.NeedApiCredentials
                }
            }
        }
    }

    private fun submitTdlibParameters() {
        val settings = securePrefs.settings.value
        if (!settings.hasTelegramCredentials) {
            _authState.value = AuthUiState.NeedApiCredentials
            return
        }
        waitingForParameters = false
        val tdDir = File(context.filesDir, "tdlib").apply { mkdirs() }
        val filesDir = File(tdDir, "files").apply { mkdirs() }
        val params = TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = tdDir.absolutePath
            filesDirectory = filesDir.absolutePath
            databaseEncryptionKey = ByteArray(0)
            useFileDatabase = true
            useChatInfoDatabase = true
            useMessageDatabase = true
            useSecretChats = false
            apiId = settings.apiId
            apiHash = settings.apiHash
            systemLanguageCode = Locale.getDefault().language.ifBlank { "ru" }
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }
            systemVersion = "Android ${Build.VERSION.RELEASE}"
            applicationVersion = BuildConfig.VERSION_NAME
        }
        scope.launch {
            try {
                send(params)
            } catch (e: Exception) {
                _authError.value = e.message ?: "Ошибка параметров TDLib"
                _authState.value = AuthUiState.NeedApiCredentials
            }
        }
    }

    private suspend fun enableStealthOptions() {
        try {
            // Keep presence offline so passive inspection does not announce online state
            send(TdApi.SetOption("online", TdApi.OptionValueBoolean(false)))
        } catch (_: Throwable) {
        }
    }

    private suspend fun fetchMe() {
        try {
            val me = send(TdApi.GetMe())
            ownUserId.value = me.id
            userNameCache[me.id] = "Я"
        } catch (_: Throwable) {
        }
    }

    suspend fun sendPhoneNumber(phone: String) {
        _authError.value = null
        try {
            send(TdApi.SetAuthenticationPhoneNumber(phone.trim(), null))
        } catch (e: Exception) {
            _authError.value = e.message ?: "Ошибка отправки номера"
        }
    }

    suspend fun sendAuthCode(code: String) {
        _authError.value = null
        try {
            send(TdApi.CheckAuthenticationCode(code.trim()))
        } catch (e: Exception) {
            _authError.value = e.message ?: "Неверный код подтверждения"
        }
    }

    suspend fun sendPassword(password: String) {
        _authError.value = null
        try {
            send(TdApi.CheckAuthenticationPassword(password))
        } catch (e: Exception) {
            _authError.value = e.message ?: "Неверный облачный пароль"
        }
    }

    suspend fun logOut(clearCredentials: Boolean = false) {
        if (clearCredentials) {
            securePrefs.clearTelegramCredentials()
        }
        try {
            if (client != null) {
                send(TdApi.LogOut())
            } else {
                _authState.value = if (clearCredentials) {
                    AuthUiState.NeedApiCredentials
                } else {
                    AuthUiState.WaitPhoneNumber
                }
            }
        } catch (_: Throwable) {
            client = null
            File(context.filesDir, "tdlib").deleteRecursively()
            _authState.value = if (clearCredentials) {
                AuthUiState.NeedApiCredentials
            } else {
                AuthUiState.WaitPhoneNumber
            }
        }
    }

    suspend fun refreshChats(limit: Int = 200) {
        if (_authState.value != AuthUiState.Ready) return
        if (_isLoadingChats.value) return
        _isLoadingChats.value = true
        try {
            // Pull chat lists from Telegram server (never marks chats open or read)
            loadChatListCompletely(TdApi.ChatListMain(), limit)
            loadChatListCompletely(TdApi.ChatListArchive(), 100)

            val mainIds = try {
                send(TdApi.GetChats(TdApi.ChatListMain(), limit)).chatIds.toList()
            } catch (_: Throwable) {
                emptyList()
            }
            val archiveIds = try {
                send(TdApi.GetChats(TdApi.ChatListArchive(), 100)).chatIds.toList()
            } catch (_: Throwable) {
                emptyList()
            }

            val allIds = (mainIds + archiveIds).distinct()
            _chatOrder.value = allIds

            val entities = mutableListOf<ChatEntity>()
            for (chatId in allIds) {
                try {
                    val chat = send(TdApi.GetChat(chatId))
                    chatTitleCache[chat.id] = chat.title
                    val existing = chatDao.getChat(chat.id)
                    val (chatType, username) = resolveChatTypeAndUsername(chat)
                    entities += ChatEntity(
                        id = chat.id,
                        title = chat.title.ifBlank { "Чат #${chat.id}" },
                        username = username,
                        chatType = chatType,
                        lastSyncedAt = existing?.lastSyncedAt
                    )
                } catch (_: Throwable) {
                }
            }
            if (entities.isNotEmpty()) {
                chatDao.upsertChats(entities)
            }
        } finally {
            _isLoadingChats.value = false
        }
    }

    private suspend fun loadChatListCompletely(chatList: TdApi.ChatList, maxTotal: Int) {
        var iterations = 0
        val maxIterations = (maxTotal / 50).coerceAtLeast(1)
        while (iterations < maxIterations) {
            iterations++
            try {
                send(TdApi.LoadChats(chatList, 50))
            } catch (e: TdLibException) {
                // 404 means all chats in this list have been loaded
                if (e.code == 404) break
                break
            } catch (_: Throwable) {
                break
            }
        }
    }

    private suspend fun resolveChatTypeAndUsername(chat: TdApi.Chat): Pair<String, String?> {
        return when (val type = chat.type) {
            is TdApi.ChatTypePrivate -> {
                val username = try {
                    val user = send(TdApi.GetUser(type.userId))
                    val fullName = listOf(user.firstName, user.lastName)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    if (fullName.isNotBlank()) userNameCache[user.id] = fullName
                    user.usernames?.activeUsernames?.firstOrNull()
                } catch (_: Throwable) {
                    null
                }
                "private" to username
            }

            is TdApi.ChatTypeBasicGroup -> "group" to null

            is TdApi.ChatTypeSupergroup -> {
                val kind = if (type.isChannel) "channel" else "group"
                val username = try {
                    val sg = send(TdApi.GetSupergroup(type.supergroupId))
                    sg.usernames?.activeUsernames?.firstOrNull()
                } catch (_: Throwable) {
                    null
                }
                kind to username
            }

            is TdApi.ChatTypeSecret -> "secret" to null
            else -> "other" to null
        }
    }

    /**
     * Passively fetches chat history via GetChatHistory without calling OpenChat or ViewMessages.
     */
    suspend fun getChatHistory(
        chatId: Long,
        fromMessageId: Long,
        limit: Int = 100
    ): List<TdApi.Message> {
        val result = send(
            TdApi.GetChatHistory(
                chatId,
                fromMessageId,
                0,
                limit.coerceIn(1, 100),
                false
            )
        )
        return result.messages?.toList().orEmpty()
    }

    /**
     * Sends a text message immediately or schedules it on Telegram servers for [scheduleDelayMinutes] later,
     * without calling OpenChat or ViewMessages.
     * Returns the scheduled epoch seconds if scheduled, or null if sent immediately.
     */
    suspend fun sendTextMessage(
        chatId: Long,
        text: String,
        replyToMessageId: Long? = null,
        scheduleDelayMinutes: Int? = null
    ): Long? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Сообщение не может быть пустым")
        }
        val replyTo = replyToMessageId?.takeIf { it != 0L }?.let { targetId ->
            TdApi.InputMessageReplyToMessage().apply {
                messageId = targetId
            }
        }
        val scheduledEpochSec = scheduleDelayMinutes
            ?.takeIf { it > 0 }
            ?.let { delayMin -> (System.currentTimeMillis() / 1000L) + delayMin * 60L }

        val options = TdApi.MessageSendOptions().apply {
            fromBackground = true
            if (scheduledEpochSec != null) {
                schedulingState = TdApi.MessageSchedulingStateSendAtDate(
                    scheduledEpochSec.toInt(),
                    0
                )
            }
        }
        val content = TdApi.InputMessageText(
            TdApi.FormattedText(trimmed, null),
            null,
            true
        )
        val sent = send(
            TdApi.SendMessage(
                chatId,
                null,
                replyTo,
                options,
                null,
                content
            )
        )
        if (scheduledEpochSec == null) {
            val entity = toMessageEntity(sent)
            messageDao.upsertMessage(entity)
        } else {
            _scheduledUpdates.tryEmit(chatId)
        }
        return scheduledEpochSec
    }

    suspend fun getScheduledMessages(chatId: Long): List<ScheduledMessageItem> {
        return try {
            val result = send(TdApi.GetChatScheduledMessages(chatId))
            result.messages
                ?.mapNotNull { msg ->
                    val sendAt = (msg.schedulingState as? TdApi.MessageSchedulingStateSendAtDate)
                        ?.sendDate
                        ?.toLong()
                        ?: msg.date.toLong()
                    val extracted = MessageMapper.extractContent(msg.content)
                    ScheduledMessageItem(
                        id = msg.id,
                        chatId = msg.chatId,
                        text = extracted.text.ifBlank { extracted.mediaType?.let { "[media: $it]" } ?: "Сообщение" },
                        sendDateEpochSec = sendAt
                    )
                }
                ?.sortedBy { it.sendDateEpochSec }
                .orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun cancelScheduledMessage(chatId: Long, messageId: Long) {
        send(TdApi.DeleteMessages(chatId, longArrayOf(messageId), true))
        _scheduledUpdates.tryEmit(chatId)
    }

    /**
     * Guard Mode Kill-Switch: if the peer sends a new message while we have pending scheduled replies,
     * cancel the scheduled replies on Telegram servers and return their text to the chat's draft box.
     */
    private suspend fun checkAndTriggerScheduledGuard(chatId: Long) {
        try {
            val prefs = replyPromptDao.getChatReplyPrefs(chatId)
            val guardEnabled = prefs?.guardScheduledReplies ?: true
            if (!guardEnabled) return

            val pending = getScheduledMessages(chatId)
            if (pending.isEmpty()) return

            val ids = pending.map { it.id }.toLongArray()
            send(TdApi.DeleteMessages(chatId, ids, true))
            val rescuedText = pending.joinToString("\n") { it.text }.trim()

            val updatedPrefs = (prefs ?: ChatReplyPrefsEntity(chatId = chatId, activePromptId = null))
                .copy(rescuedDraftText = rescuedText)
            replyPromptDao.upsertChatReplyPrefs(updatedPrefs)

            _scheduledUpdates.tryEmit(chatId)
            _guardCancelledDrafts.tryEmit(chatId to rescuedText)

            val chatTitle = chatDao.getChat(chatId)?.title
                ?: chatTitleCache[chatId]
                ?: "Чат #$chatId"
            MessageNotificationHelper.notifyGuardedScheduleCancelled(
                context = context,
                chatId = chatId,
                chatTitle = chatTitle,
                rescuedDraft = rescuedText
            )
        } catch (_: Throwable) {
        }
    }

    /**
     * Passively downloads media for a SINGLE message on demand (without syncing all chat media and
     * without calling OpenChat, ViewMessages, or OpenMessageContent).
     */
    suspend fun downloadSingleMessageMedia(chatId: Long, messageId: Long): String {
        val existingMsg = messageDao.getMessage(chatId, messageId)
        val existingPath = existingMsg?.mediaLocalPath
        if (!existingPath.isNullOrBlank()) {
            val f = File(existingPath)
            if (f.exists() && f.length() > 0L) return f.absolutePath
        }

        val tdMsg = try {
            send(TdApi.GetMessage(chatId, messageId))
        } catch (_: Throwable) {
            getChatHistory(chatId = chatId, fromMessageId = messageId, limit = 1)
                .firstOrNull { it.id == messageId }
                ?: throw IllegalStateException("Не удалось найти сообщение в Telegram для загрузки медиа")
        }

        val extracted = MessageMapper.extractContent(tdMsg.content)
        val tdFile = extracted.tdFile
            ?: throw IllegalArgumentException("В этом сообщении нет загружаемого медиафайла")

        val downloadedSrc = downloadFileToLocal(tdFile)
            ?: throw IllegalStateException("Не удалось скачать медиафайл (возможно, превышен лимит 50 МБ или нет сети)")

        val srcFile = File(downloadedSrc)
        if (!srcFile.exists() || srcFile.length() <= 0L) {
            throw IllegalStateException("Скачанный файл пуст")
        }

        val mediaChatDir = File(context.filesDir, "media/$chatId").apply { mkdirs() }
        val ext = extracted.fileExtension.ifBlank { "bin" }
        val destFile = File(mediaChatDir, "msg_${messageId}.$ext")
        val finalPath = try {
            srcFile.copyTo(destFile, overwrite = true)
            destFile.absolutePath
        } catch (_: Throwable) {
            srcFile.absolutePath
        }

        messageDao.updateMessageMediaPath(chatId, messageId, finalPath)
        return finalPath
    }

    private suspend fun handleIncomingAutoSyncMessage(msg: TdApi.Message) {
        try {
            val chat = chatDao.getChat(msg.chatId) ?: return
            // Only auto-pull into chats that were synced at least once before
            if (chat.lastSyncedAt == null) return

            val entity = toMessageEntity(msg)
            messageDao.upsertMessage(entity)
            chatDao.updateLastSyncedAt(msg.chatId, System.currentTimeMillis())

            if (!entity.isOutgoing && securePrefs.settings.value.notifyNewSyncedMessages) {
                val preview = entity.text.ifBlank {
                    entity.mediaType?.let { "[media: $it]" } ?: "Новое сообщение"
                }
                MessageNotificationHelper.notifyNewMessage(
                    context = context,
                    chatId = chat.id,
                    chatTitle = chat.title,
                    senderName = entity.senderName,
                    previewText = preview
                )
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * Incrementally pulls any missed new messages (id > max_saved_id) across all previously synced chats,
     * staying 100% stealth (never calls openChat or viewMessages).
     */
    suspend fun syncNewMessagesForPreviouslySyncedChats(): Int {
        if (_authState.value != AuthUiState.Ready) return 0
        val syncedChats = chatDao.getSyncedChats()
        if (syncedChats.isEmpty()) return 0

        var totalNew = 0
        for (chat in syncedChats) {
            try {
                val maxSavedId = messageDao.getMaxMessageId(chat.id) ?: continue
                val recent = getChatHistory(chatId = chat.id, fromMessageId = 0L, limit = 50)
                val newer = recent.filter { it.id > maxSavedId && it.schedulingState == null }
                if (newer.isEmpty()) continue

                val entities = newer.map { toMessageEntity(it) }
                messageDao.upsertMessages(entities)
                chatDao.updateLastSyncedAt(chat.id, System.currentTimeMillis())
                totalNew += entities.size

                if (entities.any { !it.isOutgoing }) {
                    checkAndTriggerScheduledGuard(chat.id)
                }

                if (securePrefs.settings.value.notifyNewSyncedMessages) {
                    val latestIncoming = entities
                        .filter { !it.isOutgoing }
                        .maxByOrNull { it.dateEpochSec }
                    if (latestIncoming != null) {
                        val preview = latestIncoming.text.ifBlank {
                            latestIncoming.mediaType?.let { "[media: $it]" } ?: "Новое сообщение"
                        }
                        MessageNotificationHelper.notifyNewMessage(
                            context = context,
                            chatId = chat.id,
                            chatTitle = chat.title,
                            senderName = latestIncoming.senderName,
                            previewText = preview
                        )
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return totalNew
    }

    private suspend fun toMessageEntity(msg: TdApi.Message): MessageEntity {
        val outgoing = isMessageOutgoing(msg)
        val (senderId, senderName) = resolveSenderName(
            sender = msg.senderId,
            isOutgoing = outgoing
        )
        val extracted = MessageMapper.extractContent(msg.content)
        return MessageEntity(
            chatId = msg.chatId,
            id = msg.id,
            senderId = senderId,
            senderName = senderName,
            isOutgoing = outgoing,
            dateEpochSec = msg.date.toLong(),
            text = extracted.text,
            replyToMsgId = MessageMapper.extractReplyToMessageId(msg),
            mediaType = extracted.mediaType,
            mediaLocalPath = null
        )
    }

    fun isMessageOutgoing(msg: TdApi.Message): Boolean {
        if (msg.isOutgoing) return true
        val myId = ownUserId.value ?: return false
        return (msg.senderId as? TdApi.MessageSenderUser)?.userId == myId
    }

    suspend fun resolveSenderName(sender: TdApi.MessageSender?, isOutgoing: Boolean): Pair<Long?, String> {
        val effectiveOutgoing = isOutgoing ||
            ((sender as? TdApi.MessageSenderUser)?.userId?.let { it == ownUserId.value } == true)
        if (effectiveOutgoing) {
            val uid = (sender as? TdApi.MessageSenderUser)?.userId ?: ownUserId.value
            return uid to "Я"
        }
        return when (sender) {
            is TdApi.MessageSenderUser -> {
                val cached = userNameCache[sender.userId]
                if (cached != null) return sender.userId to cached
                val name = try {
                    val user = send(TdApi.GetUser(sender.userId))
                    val full = listOf(user.firstName, user.lastName)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .ifBlank { user.usernames?.activeUsernames?.firstOrNull()?.let { "@$it" } ?: "" }
                    full.ifBlank { "Пользователь ${sender.userId}" }
                } catch (_: Throwable) {
                    "Пользователь ${sender.userId}"
                }
                userNameCache[sender.userId] = name
                sender.userId to name
            }

            is TdApi.MessageSenderChat -> {
                val cached = chatTitleCache[sender.chatId]
                if (cached != null) return sender.chatId to cached
                val title = try {
                    send(TdApi.GetChat(sender.chatId)).title.ifBlank { "Чат ${sender.chatId}" }
                } catch (_: Throwable) {
                    "Чат ${sender.chatId}"
                }
                chatTitleCache[sender.chatId] = title
                sender.chatId to title
            }

            else -> null to "Неизвестно"
        }
    }

    /**
     * Downloads a TDLib file synchronously (with timeout) and returns the local file path if completed.
     */
    suspend fun downloadFileToLocal(file: TdApi.File, maxSizeBytes: Long = 50L * 1024 * 1024): String? {
        if (file.local?.isDownloadingCompleted == true && !file.local.path.isNullOrBlank()) {
            val existing = File(file.local.path)
            if (existing.exists() && existing.length() > 0L) {
                return existing.absolutePath
            }
        }
        val expected = if (file.size > 0) file.size else file.expectedSize
        if (expected > maxSizeBytes) {
            return null
        }

        return try {
            withTimeout(60_000L) {
                val downloaded = send(TdApi.DownloadFile(file.id, 16, 0L, 0L, true))
                val path = downloaded.local?.path
                if (downloaded.local?.isDownloadingCompleted == true && !path.isNullOrBlank()) {
                    path
                } else {
                    awaitFileCompletion(file.id)
                }
            }
        } catch (_: Throwable) {
            try {
                send(TdApi.CancelDownloadFile(file.id, false))
            } catch (_: Throwable) {
            }
            null
        }
    }

    private suspend fun awaitFileCompletion(fileId: Int): String? {
        val deferred = CompletableDeferred<String?>()
        val job = scope.launch {
            fileUpdates.collect { updated ->
                if (updated.id == fileId) {
                    if (updated.local?.isDownloadingCompleted == true && !updated.local.path.isNullOrBlank()) {
                        deferred.complete(updated.local.path)
                    } else if (updated.local?.isDownloadingActive == false && updated.local.isDownloadingCompleted == false) {
                        deferred.complete(null)
                    }
                }
            }
        }
        return try {
            withTimeout(45_000L) { deferred.await() }
        } catch (_: Throwable) {
            null
        } finally {
            job.cancel()
        }
    }

    suspend fun <T : TdApi.Object> send(function: TdApi.Function<T>): T {
        val activeClient = client ?: throw IllegalStateException("TDLib клиент не инициализирован")
        return suspendCancellableCoroutine { cont ->
            activeClient.send(function) { result ->
                if (!cont.isActive) return@send
                when (result) {
                    is TdApi.Error -> cont.resumeWithException(TdLibException(result.code, result.message))
                    else -> {
                        @Suppress("UNCHECKED_CAST")
                        cont.resume(result as T)
                    }
                }
            }
        }
    }
}

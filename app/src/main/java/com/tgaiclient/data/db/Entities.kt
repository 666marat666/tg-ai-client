package com.tgaiclient.data.db

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val username: String?,
    val chatType: String,
    val lastSyncedAt: Long?
)

@Entity(
    tableName = "messages",
    primaryKeys = ["chatId", "id"],
    indices = [Index(value = ["chatId", "id"])]
)
data class MessageEntity(
    val chatId: Long,
    val id: Long,
    val senderId: Long?,
    val senderName: String,
    val isOutgoing: Boolean,
    val dateEpochSec: Long,
    val text: String,
    val replyToMsgId: Long?,
    val mediaType: String?,
    val mediaLocalPath: String?
)

@Fts4(
    contentEntity = MessageEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61
)
@Entity(tableName = "messages_fts")
data class MessageFtsEntity(
    val senderName: String,
    val text: String
)

data class ChatWithCount(
    val id: Long,
    val title: String,
    val username: String?,
    val chatType: String,
    val lastSyncedAt: Long?,
    val indexedCount: Int
)

data class ChatMessageCount(
    val chatId: Long,
    val count: Int
)

@Entity(tableName = "reply_prompts")
data class ReplyPromptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val instructions: String,
    val defaultContextMessages: Int = 50,
    val matchMyStyle: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "chat_reply_prefs")
data class ChatReplyPrefsEntity(
    @PrimaryKey val chatId: Long,
    val activePromptId: Long?,
    val contextMessageCount: Int = 50,
    val guardScheduledReplies: Boolean = true,
    val rescuedDraftText: String? = null
)

@Entity(tableName = "contact_dossiers")
data class ContactDossierEntity(
    @PrimaryKey val chatId: Long,
    val markdownContent: String,
    val lastAnalyzedMsgId: Long? = null,
    val autoIncludeInContext: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "prompt_attachments",
    indices = [Index(value = ["promptId"])]
)
data class PromptAttachmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val promptId: Long,
    val fileName: String,
    val mimeType: String,
    val extractedText: String,
    val localFilePath: String?,
    val sizeBytes: Long,
    val createdAt: Long = System.currentTimeMillis()
)

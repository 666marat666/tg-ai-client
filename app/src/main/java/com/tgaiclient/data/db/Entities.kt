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

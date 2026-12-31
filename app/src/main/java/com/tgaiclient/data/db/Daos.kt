package com.tgaiclient.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChat(chat: ChatEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChats(chats: List<ChatEntity>)

    @Query("SELECT * FROM chats WHERE id = :chatId LIMIT 1")
    suspend fun getChat(chatId: Long): ChatEntity?

    @Query("SELECT * FROM chats WHERE id = :chatId LIMIT 1")
    fun observeChat(chatId: Long): Flow<ChatEntity?>

    @Query(
        """
        SELECT c.id, c.title, c.username, c.chatType, c.lastSyncedAt,
               COALESCE(m.cnt, 0) AS indexedCount
        FROM chats c
        LEFT JOIN (
            SELECT chatId, COUNT(*) AS cnt FROM messages GROUP BY chatId
        ) m ON c.id = m.chatId
        ORDER BY COALESCE(c.lastSyncedAt, 0) DESC, c.title COLLATE NOCASE ASC
        """
    )
    fun observeChatsWithCounts(): Flow<List<ChatWithCount>>

    @Query("UPDATE chats SET lastSyncedAt = :timestampMs WHERE id = :chatId")
    suspend fun updateLastSyncedAt(chatId: Long, timestampMs: Long)

    @Query("SELECT * FROM chats WHERE lastSyncedAt IS NOT NULL")
    suspend fun getSyncedChats(): List<ChatEntity>

    @Query("SELECT * FROM chats ORDER BY id ASC")
    suspend fun getAllChats(): List<ChatEntity>

    @Query("DELETE FROM chats")
    suspend fun deleteAllChats()
}

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<MessageEntity>)

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY dateEpochSec DESC, id DESC")
    fun observeMessages(chatId: Long): Flow<List<MessageEntity>>

    @Query(
        """
        SELECT messages.* FROM messages
        JOIN messages_fts ON messages.rowid = messages_fts.rowid
        WHERE messages.chatId = :chatId AND messages_fts MATCH :ftsQuery
        ORDER BY messages.dateEpochSec DESC, messages.id DESC
        """
    )
    fun searchMessagesFts(chatId: Long, ftsQuery: String): Flow<List<MessageEntity>>

    @Query(
        """
        SELECT * FROM messages
        WHERE chatId = :chatId
        ORDER BY dateEpochSec DESC, id DESC
        LIMIT :limit
        """
    )
    suspend fun getLatestMessages(chatId: Long, limit: Int): List<MessageEntity>

    @Query(
        """
        SELECT * FROM messages
        WHERE chatId = :chatId AND id > :afterMessageId
        ORDER BY dateEpochSec ASC, id ASC
        """
    )
    suspend fun getMessagesNewerThan(chatId: Long, afterMessageId: Long): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND id = :messageId LIMIT 1")
    suspend fun getMessage(chatId: Long, messageId: Long): MessageEntity?

    @Query("UPDATE messages SET mediaLocalPath = :localPath WHERE chatId = :chatId AND id = :messageId")
    suspend fun updateMessageMediaPath(chatId: Long, messageId: Long, localPath: String)

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY dateEpochSec ASC, id ASC")
    suspend fun getAllMessagesAsc(chatId: Long): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY chatId ASC, dateEpochSec ASC, id ASC")
    suspend fun getAllMessages(): List<MessageEntity>

    @Query("SELECT MAX(id) FROM messages WHERE chatId = :chatId")
    suspend fun getMaxMessageId(chatId: Long): Long?

    @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId")
    fun observeMessageCount(chatId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId")
    suspend fun getMessageCount(chatId: Long): Int

    @Query("SELECT chatId, COUNT(*) AS count FROM messages GROUP BY chatId")
    fun observeAllMessageCounts(): Flow<List<ChatMessageCount>>

    @Query("SELECT COUNT(*) FROM messages")
    suspend fun getTotalMessageCount(): Int

    @Query("DELETE FROM messages WHERE chatId = :chatId AND id = :messageId")
    suspend fun deleteMessage(chatId: Long, messageId: Long)

    @Transaction
    suspend fun replaceMessage(oldMessageId: Long, newMessage: MessageEntity) {
        if (oldMessageId != newMessage.id) {
            deleteMessage(newMessage.chatId, oldMessageId)
        }
        upsertMessage(newMessage)
    }

    @Query("DELETE FROM messages WHERE chatId = :chatId")
    suspend fun deleteMessagesForChat(chatId: Long)

    @Query("DELETE FROM messages")
    suspend fun deleteAllMessages()
}

@Dao
interface ReplyPromptDao {
    @Query("SELECT * FROM reply_prompts ORDER BY id ASC")
    fun observeAllPrompts(): Flow<List<ReplyPromptEntity>>

    @Query("SELECT COUNT(*) FROM reply_prompts")
    suspend fun getPromptCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrompt(prompt: ReplyPromptEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrompts(prompts: List<ReplyPromptEntity>)

    @Query("DELETE FROM reply_prompts WHERE id = :promptId")
    suspend fun deletePrompt(promptId: Long)

    @Query("SELECT * FROM chat_reply_prefs WHERE chatId = :chatId LIMIT 1")
    fun observeChatReplyPrefs(chatId: Long): Flow<ChatReplyPrefsEntity?>

    @Query("SELECT * FROM chat_reply_prefs WHERE chatId = :chatId LIMIT 1")
    suspend fun getChatReplyPrefs(chatId: Long): ChatReplyPrefsEntity?

    @Query("SELECT * FROM chat_reply_prefs")
    suspend fun getAllChatReplyPrefs(): List<ChatReplyPrefsEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChatReplyPrefs(prefs: ChatReplyPrefsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChatReplyPrefs(prefs: List<ChatReplyPrefsEntity>)

    @Query("SELECT * FROM prompt_attachments ORDER BY id ASC")
    fun observeAllAttachments(): Flow<List<PromptAttachmentEntity>>

    @Query("SELECT * FROM prompt_attachments WHERE promptId = :promptId ORDER BY id ASC")
    fun observeAttachmentsForPrompt(promptId: Long): Flow<List<PromptAttachmentEntity>>

    @Query("SELECT * FROM prompt_attachments WHERE promptId = :promptId ORDER BY id ASC")
    suspend fun getAttachmentsForPrompt(promptId: Long): List<PromptAttachmentEntity>

    @Query("SELECT * FROM prompt_attachments ORDER BY id ASC")
    suspend fun getAllAttachments(): List<PromptAttachmentEntity>

    @Query("SELECT * FROM reply_prompts ORDER BY id ASC")
    suspend fun getAllPromptsList(): List<ReplyPromptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttachment(attachment: PromptAttachmentEntity): Long

    @Query("DELETE FROM prompt_attachments WHERE id = :attachmentId")
    suspend fun deleteAttachment(attachmentId: Long)

    @Query("DELETE FROM prompt_attachments WHERE promptId = :promptId")
    suspend fun deleteAttachmentsForPrompt(promptId: Long)
}

@Dao
interface ContactDossierDao {
    @Query("SELECT * FROM contact_dossiers WHERE chatId = :chatId LIMIT 1")
    fun observeDossier(chatId: Long): Flow<ContactDossierEntity?>

    @Query("SELECT * FROM contact_dossiers WHERE chatId = :chatId LIMIT 1")
    suspend fun getDossier(chatId: Long): ContactDossierEntity?

    @Query("SELECT * FROM contact_dossiers")
    suspend fun getAllDossiers(): List<ContactDossierEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDossier(dossier: ContactDossierEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDossiers(dossiers: List<ContactDossierEntity>)

    @Query("DELETE FROM contact_dossiers WHERE chatId = :chatId")
    suspend fun deleteDossier(chatId: Long)
}

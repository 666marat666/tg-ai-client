package com.tgaiclient.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChatEntity::class,
        MessageEntity::class,
        MessageFtsEntity::class,
        ReplyPromptEntity::class,
        ChatReplyPrefsEntity::class,
        PromptAttachmentEntity::class,
        ContactDossierEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun messageDao(): MessageDao
    abstract fun replyPromptDao(): ReplyPromptDao
    abstract fun contactDossierDao(): ContactDossierDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reply_prompts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `instructions` TEXT NOT NULL,
                        `defaultContextMessages` INTEGER NOT NULL,
                        `matchMyStyle` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chat_reply_prefs` (
                        `chatId` INTEGER PRIMARY KEY NOT NULL,
                        `activePromptId` INTEGER,
                        `contextMessageCount` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `prompt_attachments` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `promptId` INTEGER NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `extractedText` TEXT NOT NULL,
                        `localFilePath` TEXT,
                        `sizeBytes` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_prompt_attachments_promptId` ON `prompt_attachments` (`promptId`)"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `chat_reply_prefs` ADD COLUMN `guardScheduledReplies` INTEGER NOT NULL DEFAULT 1"
                )
                db.execSQL(
                    "ALTER TABLE `chat_reply_prefs` ADD COLUMN `rescuedDraftText` TEXT"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `contact_dossiers` (
                        `chatId` INTEGER PRIMARY KEY NOT NULL,
                        `markdownContent` TEXT NOT NULL,
                        `lastAnalyzedMsgId` INTEGER,
                        `autoIncludeInContext` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val DEFAULT_STARTER_PROMPTS = listOf(
            ReplyPromptEntity(
                name = "Границы и позиция",
                instructions = "Отвечай спокойно, уверенно и с уважением к себе, чётко удерживая личные границы и рычаг в диалоге. Без оправданий, суеты и лишних эмоций.",
                defaultContextMessages = 50,
                matchMyStyle = true
            ),
            ReplyPromptEntity(
                name = "Коротко и чётко",
                instructions = "Ответь максимально лаконично и по делу, как в живой переписке, без воды и формальностей.",
                defaultContextMessages = 30,
                matchMyStyle = true
            ),
            ReplyPromptEntity(
                name = "Переговоры / рычаг",
                instructions = "Отвечай стратегически: сохраняй сильную переговорную позицию, не соглашайся на невыгодные условия и мягко направляй разговор к нужному мне результату.",
                defaultContextMessages = 80,
                matchMyStyle = true
            ),
            ReplyPromptEntity(
                name = "Тёплый и спокойный",
                instructions = "Ответь доброжелательно, естественно и эмпатично, поддерживая комфортный контакт без навязчивости.",
                defaultContextMessages = 40,
                matchMyStyle = true
            )
        )

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "tg_ai_client.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
        }
    }
}

object FtsQuerySanitizer {
    /**
     * Converts free-form user input into a safe SQLite FTS4 MATCH expression
     * supporting prefix search for Cyrillic and Latin tokens.
     */
    fun toFtsQuery(rawInput: String): String? {
        val tokens = rawInput
            .trim()
            .split(Regex("\\s+"))
            .map { token ->
                token.replace(Regex("[^\\p{L}\\p{N}_]"), "")
            }
            .filter { it.isNotEmpty() }

        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { "$it*" }
    }
}

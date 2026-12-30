package com.tgaiclient.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChatEntity::class,
        MessageEntity::class,
        MessageFtsEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun messageDao(): MessageDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "tg_ai_client.db"
                )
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

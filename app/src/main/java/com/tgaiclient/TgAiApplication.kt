package com.tgaiclient

import android.app.Application
import com.tgaiclient.ai.AiClient
import com.tgaiclient.data.db.AppDatabase
import com.tgaiclient.data.prefs.SecurePrefs
import com.tgaiclient.sync.ChatSyncManager
import com.tgaiclient.tdlib.TdLibManager
import java.io.File

class TgAiApplication : Application() {
    lateinit var securePrefs: SecurePrefs
        private set
    lateinit var database: AppDatabase
        private set
    lateinit var tdLibManager: TdLibManager
        private set
    lateinit var syncManager: ChatSyncManager
        private set
    lateinit var aiClient: AiClient
        private set

    override fun onCreate() {
        super.onCreate()
        securePrefs = SecurePrefs(this)
        database = AppDatabase.getInstance(this)
        tdLibManager = TdLibManager(
            context = this,
            securePrefs = securePrefs,
            chatDao = database.chatDao(),
            messageDao = database.messageDao()
        )
        syncManager = ChatSyncManager(
            context = this,
            tdLibManager = tdLibManager,
            chatDao = database.chatDao(),
            messageDao = database.messageDao()
        )
        aiClient = AiClient()
    }

    fun calculateMediaCacheSizeBytes(): Long {
        return directorySize(File(filesDir, "media")) + directorySize(File(cacheDir, "exports"))
    }

    fun clearMediaAndExportCache() {
        File(filesDir, "media").deleteRecursively()
        File(cacheDir, "exports").deleteRecursively()
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}

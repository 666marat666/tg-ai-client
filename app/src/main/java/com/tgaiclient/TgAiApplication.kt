package com.tgaiclient

import android.app.Application
import com.tgaiclient.ai.AiClient
import com.tgaiclient.data.db.AppDatabase
import com.tgaiclient.data.prefs.SecurePrefs
import com.tgaiclient.export.SettingsBackupManager
import com.tgaiclient.sync.ChatSyncManager
import com.tgaiclient.sync.MessageNotificationHelper
import com.tgaiclient.tdlib.TdLibManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class TgAiApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
        MessageNotificationHelper.ensureChannel(this)
        appScope.launch {
            val promptDao = database.replyPromptDao()
            val restoredFromVault = SettingsBackupManager.restorePromptsFromAutoBackupVaultIfEmpty(
                context = this@TgAiApplication,
                securePrefs = securePrefs,
                replyPromptDao = promptDao
            )
            if (!restoredFromVault && promptDao.getPromptCount() == 0) {
                promptDao.insertPrompts(AppDatabase.DEFAULT_STARTER_PROMPTS)
                SettingsBackupManager.mirrorPromptsToAutoBackupVault(
                    context = this@TgAiApplication,
                    securePrefs = securePrefs,
                    replyPromptDao = promptDao
                )
            }
        }
        tdLibManager = TdLibManager(
            context = this,
            securePrefs = securePrefs,
            chatDao = database.chatDao(),
            messageDao = database.messageDao(),
            replyPromptDao = database.replyPromptDao()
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

package com.tgaiclient.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.tgaiclient.MainActivity
import com.tgaiclient.TgAiApplication

class ChatSyncForegroundService : Service() {

    private lateinit var notificationManager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val syncManager = (application as TgAiApplication).syncManager
        when (intent?.action) {
            ACTION_STOP -> {
                syncManager.stopSync()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val chatId = intent.getLongExtra(EXTRA_CHAT_ID, 0L)
                val chatTitle = intent.getStringExtra(EXTRA_CHAT_TITLE).orEmpty().ifBlank { "Чат" }
                val limit = intent.getIntExtra(EXTRA_LIMIT, 500)
                val downloadMedia = intent.getBooleanExtra(EXTRA_DOWNLOAD_MEDIA, false)
                val incrementalOnly = intent.getBooleanExtra(EXTRA_INCREMENTAL, true)

                if (chatId == 0L) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                val initialNotification = buildNotification(
                    title = "Индексация: $chatTitle",
                    text = "Подготовка...",
                    processed = 0,
                    target = limit
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        initialNotification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(NOTIFICATION_ID, initialNotification)
                }

                syncManager.startSync(
                    request = SyncRequest(
                        chatId = chatId,
                        chatTitle = chatTitle,
                        messageLimit = limit,
                        downloadMedia = downloadMedia,
                        incrementalOnly = incrementalOnly
                    ),
                    onProgressChanged = { progress ->
                        val notif = buildNotification(
                            title = "Индексация: ${progress.chatTitle}",
                            text = progress.statusText,
                            processed = progress.processedMessages,
                            target = progress.targetLimit
                        )
                        notificationManager.notify(NOTIFICATION_ID, notif)
                    },
                    onCompleted = {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                )
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Индексация чатов Telegram",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Прогресс фоновой выгрузки сообщений и медиа"
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(
        title: String,
        text: String,
        processed: Int,
        target: Int
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, ChatSyncForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "Остановить", stopPending)

        if (target > 0) {
            builder.setProgress(target, processed.coerceAtMost(target), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "tg_ai_sync_channel"
        private const val NOTIFICATION_ID = 1042

        const val ACTION_START = "com.tgaiclient.sync.START"
        const val ACTION_STOP = "com.tgaiclient.sync.STOP"

        private const val EXTRA_CHAT_ID = "extra_chat_id"
        private const val EXTRA_CHAT_TITLE = "extra_chat_title"
        private const val EXTRA_LIMIT = "extra_limit"
        private const val EXTRA_DOWNLOAD_MEDIA = "extra_download_media"
        private const val EXTRA_INCREMENTAL = "extra_incremental"

        fun start(context: Context, request: SyncRequest) {
            val intent = Intent(context, ChatSyncForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CHAT_ID, request.chatId)
                putExtra(EXTRA_CHAT_TITLE, request.chatTitle)
                putExtra(EXTRA_LIMIT, request.messageLimit)
                putExtra(EXTRA_DOWNLOAD_MEDIA, request.downloadMedia)
                putExtra(EXTRA_INCREMENTAL, request.incrementalOnly)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ChatSyncForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}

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
import com.tgaiclient.tdlib.AuthUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AutoSyncMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            monitorJob?.cancel()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val app = application as TgAiApplication
        if (!app.securePrefs.settings.value.autoSyncSyncedChats) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureMonitorChannel()
        val notification = buildMonitorNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        app.tdLibManager.ensureStarted()

        if (monitorJob == null || monitorJob?.isActive != true) {
            monitorJob = serviceScope.launch {
                // Give TDLib a moment to reach Ready on startup, then periodically catch up synced chats
                while (isActive) {
                    if (!app.securePrefs.settings.value.autoSyncSyncedChats) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        break
                    }
                    if (app.tdLibManager.authState.value == AuthUiState.Ready) {
                        try {
                            app.tdLibManager.syncNewMessagesForPreviouslySyncedChats()
                        } catch (_: Throwable) {
                        }
                    }
                    delay(5 * 60_000L)
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureMonitorChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Фоновый мониторинг синхронизированных чатов",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Поддерживает авто-подгрузку новых сообщений в режиме невидимки"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildMonitorNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, AutoSyncMonitorService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            11,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("TG AI Client · Авто-подгрузка")
            .setContentText("Режим невидимки активен для синхронизированных чатов")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Выкл", stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "tg_ai_auto_sync_monitor"
        private const val NOTIFICATION_ID = 1099
        private const val ACTION_START = "com.tgaiclient.autosync.START"
        private const val ACTION_STOP = "com.tgaiclient.autosync.STOP"

        fun start(context: Context) {
            try {
                val intent = Intent(context, AutoSyncMonitorService::class.java).apply {
                    action = ACTION_START
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Throwable) {
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, AutoSyncMonitorService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            } catch (_: Throwable) {
            }
        }
    }
}

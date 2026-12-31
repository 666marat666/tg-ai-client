package com.tgaiclient.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.tgaiclient.MainActivity

object MessageNotificationHelper {
    const val CHANNEL_NEW_MESSAGES = "tg_ai_new_messages"
    const val EXTRA_OPEN_CHAT_ID = "extra_open_chat_id"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_NEW_MESSAGES,
            "Новые сообщения (синхронизированные чаты)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Уведомления о новых сообщениях в ранее синхронизированных чатах (режим невидимки)"
        }
        manager.createNotificationChannel(channel)
    }

    fun notifyNewMessage(
        context: Context,
        chatId: Long,
        chatTitle: String,
        senderName: String,
        previewText: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_CHAT_ID, chatId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            (chatId and 0x7FFFFFFFL).toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = if (senderName.isNotBlank() && senderName != chatTitle) {
            "$senderName: $previewText"
        } else {
            previewText
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_NEW_MESSAGES)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(chatTitle)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .build()

        val notifId = 20_000 + ((chatId and 0x7FFF).toInt())
        context.getSystemService(NotificationManager::class.java).notify(notifId, notification)
    }

    fun notifyGuardedScheduleCancelled(
        context: Context,
        chatId: Long,
        chatTitle: String,
        rescuedDraft: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_CHAT_ID, chatId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            ((chatId and 0x3FFFFFFFL).toInt()) + 50_000,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = "Собеседник написал раньше таймера — отложенная отправка отменена, черновик возвращён в поле ввода: «${rescuedDraft.take(90)}»"
        val notification = NotificationCompat.Builder(context, CHANNEL_NEW_MESSAGES)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("⏹ Отложка остановлена: $chatTitle")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .build()

        val notifId = 40_000 + ((chatId and 0x7FFF).toInt())
        context.getSystemService(NotificationManager::class.java).notify(notifId, notification)
    }
}

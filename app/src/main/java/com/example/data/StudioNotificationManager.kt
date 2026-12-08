package com.example.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.example.MainActivity

class StudioNotificationManager(private val context: Context) {

    companion object {
        const val CHANNEL_PROGRESS = "tkstudio_progress"
        const val CHANNEL_TASKS = "tkstudio_tasks"
        const val CHANNEL_SECURITY = "tkstudio_security"
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS,
                "TK Studio Active Tasks",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Live start and progress updates for builds, repairs, downloads, and Git sync."
                setShowBadge(false)
            }
            val taskChannel = NotificationChannel(
                CHANNEL_TASKS,
                "TK Studio Task Results",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Completion and failure alerts for APK builds, downloads, backups, and CI workflows."
            }
            val secChannel = NotificationChannel(
                CHANNEL_SECURITY,
                "TK Studio Security Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Secret scanner and archive safety warnings."
            }
            mgr.createNotificationChannel(progressChannel)
            mgr.createNotificationChannel(taskChannel)
            mgr.createNotificationChannel(secChannel)
        }
    }

    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun postProgressNotification(
        id: Int,
        title: String,
        message: String,
        deepLinkRoute: String = "home",
        ongoing: Boolean = true
    ) {
        if (!hasNotificationPermission()) return
        ensureChannels()
        val pi = createPendingIntent(id, deepLinkRoute)
        val notification = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!ongoing)
            .setProgress(0, 0, ongoing)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        notifySafely(id, notification)
    }

    fun postTaskNotification(
        id: Int,
        title: String,
        message: String,
        deepLinkRoute: String = "home",
        isSecurityAlert: Boolean = false
    ) {
        if (!hasNotificationPermission()) return
        ensureChannels()
        val pi = createPendingIntent(id, deepLinkRoute)
        val channelId = if (isSecurityAlert) CHANNEL_SECURITY else CHANNEL_TASKS
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(pi)
            .setPriority(if (isSecurityAlert) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        notifySafely(id, notification)
    }

    private fun createPendingIntent(id: Int, deepLinkRoute: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = "tkstudio://$deepLinkRoute".toUri()
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notifySafely(id: Int, notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        }
    }
}

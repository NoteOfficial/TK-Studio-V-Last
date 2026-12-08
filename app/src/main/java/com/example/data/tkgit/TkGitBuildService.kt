package com.example.data.tkgit

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import com.example.MainActivity
import com.example.data.StudioNotificationManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Play-Policy-compliant dataSync Foreground Service for long-running TK Git local builds.
 * Reports ongoing status, honors Stop Build cancellation requests, and releases resources on termination.
 */
class TkGitBuildService : Service() {

    companion object {
        const val ACTION_START = "com.tkofficial.tkstudio.TKGIT_START"
        const val ACTION_UPDATE = "com.tkofficial.tkstudio.TKGIT_UPDATE"
        const val ACTION_CANCEL = "com.tkofficial.tkstudio.TKGIT_CANCEL"
        const val ACTION_STOP = "com.tkofficial.tkstudio.TKGIT_STOP"
        const val EXTRA_TITLE = "title"
        const val EXTRA_DETAIL = "detail"
        const val EXTRA_PROGRESS = "progress"
        const val NOTIF_ID = 4901

        private val _cancelRequested = MutableStateFlow(false)
        val cancelRequested = _cancelRequested.asStateFlow()

        fun resetCancelSignal() {
            _cancelRequested.value = false
        }

        fun startOrUpdate(context: Context, title: String, detail: String, progressPct: Int) {
            val intent = Intent(context, TkGitBuildService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_DETAIL, detail)
                putExtra(EXTRA_PROGRESS, progressPct)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, TkGitBuildService::class.java))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                _cancelRequested.value = true
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "TK Git Local Build"
                val detail = intent?.getStringExtra(EXTRA_DETAIL) ?: "Preparing build..."
                val pct = (intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0).coerceIn(0, 100)
                val notifMgr = StudioNotificationManager(this).apply { ensureChannels() }

                val openIntent = PendingIntent.getActivity(
                    this,
                    NOTIF_ID,
                    Intent(this, MainActivity::class.java).apply {
                        action = Intent.ACTION_VIEW
                        data = "tkstudio://tk_git".toUri()
                        addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val cancelPi = PendingIntent.getService(
                    this,
                    NOTIF_ID + 1,
                    Intent(this, TkGitBuildService::class.java).apply { action = ACTION_CANCEL },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val notification = NotificationCompat.Builder(this, StudioNotificationManager.CHANNEL_PROGRESS)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(title)
                    .setContentText(detail)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setProgress(100, pct, pct <= 0)
                    .setContentIntent(openIntent)
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Build", cancelPi)
                    .build()

                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                    } else {
                        startForeground(NOTIF_ID, notification)
                    }
                }.onFailure {
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        super.onDestroy()
    }
}

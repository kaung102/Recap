package com.example.service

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import java.util.concurrent.ConcurrentHashMap

class RecapBackgroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (activeTasks.isEmpty() || intent?.action == ACTION_STOP) {
            releaseWakeLock()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification(this, buildSummaryText())
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        }.onFailure {
            // Fallback gracefully if OS blocks FGS start from restricted state
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RecapStudio:BgTaskWakeLock").apply {
                setReferenceCounted(false)
                // 6-hour safety timeout matching Android 15 dataSync cap
                acquire(6L * 60L * 60L * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    companion object {
        private const val CHANNEL_ID = "recap_background_tasks"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_UPDATE = "com.example.action.BG_TASK_UPDATE"
        private const val ACTION_STOP = "com.example.action.BG_TASK_STOP"

        private val activeTasks = ConcurrentHashMap<String, String>()
        @Volatile
        private var lastNotifyMs: Long = 0L

        fun updateTask(context: Context, taskKey: String, label: String) {
            val wasEmpty = activeTasks.isEmpty()
            activeTasks[taskKey] = label
            val appCtx = context.applicationContext
            ensureChannel(appCtx)

            val now = System.currentTimeMillis()
            if (wasEmpty) {
                lastNotifyMs = now
                val intent = Intent(appCtx, RecapBackgroundService::class.java).apply {
                    action = ACTION_UPDATE
                }
                runCatching {
                    ContextCompat.startForegroundService(appCtx, intent)
                }
            } else if (now - lastNotifyMs >= 900L) {
                lastNotifyMs = now
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                runCatching {
                    nm.notify(NOTIFICATION_ID, buildNotification(appCtx, buildSummaryText()))
                }
            }
        }

        fun finishTask(context: Context, taskKey: String) {
            activeTasks.remove(taskKey)
            val appCtx = context.applicationContext
            if (activeTasks.isEmpty()) {
                val intent = Intent(appCtx, RecapBackgroundService::class.java).apply {
                    action = ACTION_STOP
                }
                runCatching {
                    appCtx.stopService(intent)
                }
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                runCatching { nm.cancel(NOTIFICATION_ID) }
            } else {
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                runCatching {
                    nm.notify(NOTIFICATION_ID, buildNotification(appCtx, buildSummaryText()))
                }
            }
        }

        fun activeTaskCount(): Int = activeTasks.size

        private fun buildSummaryText(): String {
            val values = activeTasks.values.toList()
            return when {
                values.isEmpty() -> "Processing in background..."
                values.size == 1 -> values.first()
                else -> "${values.size} tasks running • ${values.first()}"
            }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Background Processing",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "Keeps transcription, translation, voiceover, and rendering active when screen is off."
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        private fun buildNotification(context: Context, contentText: String): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Movie Recap running")
                .setContentText(contentText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        }
    }
}

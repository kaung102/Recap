package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-Kotlin registry assigning a stable, unique notification ID to every running task so:
 * - 1 running task -> EXACTLY 1 notification
 * - 2 running tasks -> EXACTLY 2 separate notifications (no summary collapsing!)
 * - Finishing the task that owns the foreground service ID transfers foreground ownership
 *   to another still-running task before cancelling the finished notification.
 */
class TaskNotificationRegistry(private val baseId: Int = 5001) {
    private val nextId = AtomicInteger(baseId)
    private val keyToId = LinkedHashMap<String, Int>()
    private var foregroundKey: String? = null

    data class RemovalResult(
        val removedId: Int?,
        val newForegroundKey: String?,
        val newForegroundId: Int?,
        val isEmpty: Boolean,
    )

    @Synchronized
    fun registerOrGet(taskKey: String): Pair<Int, Boolean> {
        val existing = keyToId[taskKey]
        if (existing != null) {
            return existing to (foregroundKey == taskKey)
        }
        val id = nextId.getAndIncrement()
        keyToId[taskKey] = id
        val becameForeground = if (foregroundKey == null) {
            foregroundKey = taskKey
            true
        } else {
            false
        }
        return id to becameForeground
    }

    @Synchronized
    fun getId(taskKey: String): Int? = keyToId[taskKey]

    @Synchronized
    fun getForegroundEntry(): Pair<String, Int>? {
        val key = foregroundKey ?: return null
        val id = keyToId[key] ?: return null
        return key to id
    }

    @Synchronized
    fun remove(taskKey: String): RemovalResult {
        val removedId = keyToId.remove(taskKey)
        if (keyToId.isEmpty()) {
            foregroundKey = null
            return RemovalResult(removedId, null, null, isEmpty = true)
        }
        return if (foregroundKey == taskKey) {
            val nextEntry = keyToId.entries.first()
            foregroundKey = nextEntry.key
            RemovalResult(removedId, nextEntry.key, nextEntry.value, isEmpty = false)
        } else {
            RemovalResult(removedId, null, null, isEmpty = false)
        }
    }

    @Synchronized
    fun activeCount(): Int = keyToId.size

    @Synchronized
    fun clear() {
        keyToId.clear()
        foregroundKey = null
    }
}

class RecapBackgroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        acquireLocks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || activeTasks.isEmpty()) {
            releaseLocks()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        // Renew wake lock on every active update so long screen-off renders never sleep
        acquireLocks()

        val fgEntry = registry.getForegroundEntry()
        if (fgEntry != null) {
            val (fgKey, fgId) = fgEntry
            val label = activeTasks[fgKey].orEmpty().ifBlank { "Processing in background..." }
            val notification = buildTaskNotification(this, fgKey, fgId, label)
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            runCatching {
                ServiceCompat.startForeground(this, fgId, notification, fgsType)
            }.onFailure {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(fgId, notification)
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep running if tasks are still active (e.g., screen off or swiped task)
        if (activeTasks.isEmpty()) {
            releaseLocks()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RecapStudio:BgTaskWakeLock").apply {
                    setReferenceCounted(false)
                }
            }
            // Refresh 6-hour safety timeout matching Android 15 dataSync cap
            wakeLock?.acquire(6L * 60L * 60L * 1000L)
        }
        if (wifiLock?.isHeld != true) {
            runCatching {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "RecapStudio:BgWifiLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wifiLock = null
    }

    companion object {
        private const val CHANNEL_ID = "recap_background_tasks_per_item"
        private const val ACTION_START_OR_PROMOTE = "com.example.action.BG_TASK_PROMOTE"
        private const val ACTION_STOP = "com.example.action.BG_TASK_STOP"

        private val registry = TaskNotificationRegistry(baseId = 5001)
        private val activeTasks = ConcurrentHashMap<String, String>()
        private val lastNotifyByTaskMs = ConcurrentHashMap<String, Long>()
        private val percentRegex = Regex("(\\d{1,3})%")

        fun extractPercent(label: String): Int? {
            val match = percentRegex.find(label) ?: return null
            return match.groupValues.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100)
        }

        private const val RESULTS_CHANNEL_ID = "recap_download_results"

        fun resolveNotificationTitle(taskKey: String): String = when {
            taskKey.startsWith("video_dl_") -> "Downloading Video"
            taskKey.startsWith("download_voice_") -> "Downloading Voice Pack"
            taskKey.startsWith("episode_split") -> "Splitting Episodes"
            taskKey.startsWith("combine_clips") -> "Combining Videos"
            taskKey.startsWith("render_") -> "Rendering MP4"
            taskKey.startsWith("voice_") -> "Generating Voice Over"
            taskKey.startsWith("translate_") -> "Translating Subtitles"
            taskKey.startsWith("transcribe_") -> "Transcribing Video"
            taskKey.startsWith("subtitle_") -> "Burning Subtitles"
            else -> "Movie Recap Task"
        }

        fun notifyResult(
            context: Context,
            tag: String,
            success: Boolean,
            title: String,
            body: String,
        ) {
            val appCtx = context.applicationContext
            ensureResultsChannel(appCtx)
            val openIntent = Intent(appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val notifId = 8000 + (tag.hashCode() and 0x7FFF) % 1000
            val pendingIntent = PendingIntent.getActivity(
                appCtx,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(appCtx, RESULTS_CHANNEL_ID)
                .setSmallIcon(
                    if (success) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error
                )
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            runCatching { nm.notify(notifId, notification) }
        }

        fun updateTask(context: Context, taskKey: String, label: String) {
            val appCtx = context.applicationContext
            ensureChannel(appCtx)

            val wasEmpty = activeTasks.isEmpty()
            val (notifId, isForeground) = registry.registerOrGet(taskKey)
            activeTasks[taskKey] = label

            val now = System.currentTimeMillis()
            val prevMs = lastNotifyByTaskMs[taskKey] ?: 0L

            if (wasEmpty) {
                lastNotifyByTaskMs[taskKey] = now
                val intent = Intent(appCtx, RecapBackgroundService::class.java).apply {
                    action = ACTION_START_OR_PROMOTE
                }
                runCatching {
                    ContextCompat.startForegroundService(appCtx, intent)
                }
                return
            }

            if (now - prevMs >= 650L || prevMs == 0L || label.contains("100%") || label.contains("Paused")) {
                lastNotifyByTaskMs[taskKey] = now
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                runCatching {
                    nm.notify(notifId, buildTaskNotification(appCtx, taskKey, notifId, label))
                }
                if (isForeground) {
                    // Keep WakeLock refreshed when foreground task reports progress
                    val intent = Intent(appCtx, RecapBackgroundService::class.java).apply {
                        action = ACTION_START_OR_PROMOTE
                    }
                    runCatching { ContextCompat.startForegroundService(appCtx, intent) }
                }
            }
        }

        fun finishTask(context: Context, taskKey: String) {
            val appCtx = context.applicationContext
            activeTasks.remove(taskKey)
            lastNotifyByTaskMs.remove(taskKey)
            val result = registry.remove(taskKey)
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            if (result.isEmpty) {
                val intent = Intent(appCtx, RecapBackgroundService::class.java).apply {
                    action = ACTION_STOP
                }
                runCatching { appCtx.stopService(intent) }
                result.removedId?.let { runCatching { nm.cancel(it) } }
                return
            }

            if (result.newForegroundId != null && result.newForegroundKey != null) {
                // Promote another still-running task to own startForeground BEFORE cancelling old ID
                val intent = Intent(appCtx, RecapBackgroundService::class.java).apply {
                    action = ACTION_START_OR_PROMOTE
                }
                runCatching { ContextCompat.startForegroundService(appCtx, intent) }
            }
            result.removedId?.let { runCatching { nm.cancel(it) } }
        }

        fun activeTaskCount(): Int = activeTasks.size

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Active Recap Tasks",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "Shows one live notification per running render, voiceover, translation, or transcription task."
                        setShowBadge(false)
                        enableVibration(false)
                        setSound(null, null)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        private fun ensureResultsChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(RESULTS_CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        RESULTS_CHANNEL_ID,
                        "Download Results",
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = "Alerts when a video download finishes or fails."
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        private fun buildTaskNotification(
            context: Context,
            taskKey: String,
            notifId: Int,
            contentText: String,
        ): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val percent = extractPercent(contentText)
            val title = resolveNotificationTitle(taskKey)
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(contentText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                // Distinct group key per task prevents Android from bundling 2 notifications into 1
                .setGroup("task_group_$notifId")
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)

            if (percent != null) {
                builder.setProgress(100, percent, false)
            } else {
                builder.setProgress(100, 0, true)
            }
            return builder.build()
        }
    }
}

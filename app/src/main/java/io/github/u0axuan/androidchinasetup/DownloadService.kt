package io.github.u0axuan.androidchinasetup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

internal class DownloadService : Service() {
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:download")
            .apply { setReferenceCounted(false) }
    }
    private var active: DownloadRequest? = null
    private var lastUpdate = 0L
    private var foreground = false
    private val english get() = getSharedPreferences("preferences", MODE_PRIVATE).getBoolean("english", false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val journal = DownloadJournal(this)
        val request = journal.request()
        if (request == null) {
            if (active == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        val action = intent?.action
        if (action != null && intent?.getStringExtra("request") != request.id) {
            if (active != null) return START_STICKY
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (active == null) {
            active = request
            createChannels()
            notifications.cancel(RESULT_ID)
            ServiceCompat.startForeground(this, DOWNLOAD_ID, progressNotification(-1, journal.paused, false),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            foreground = true
            setAwake(!journal.paused)
            DownloadTask.run(this, request, journal)
        }
        when (action) {
            ACTION_CANCEL -> DownloadTask.cancel()
            ACTION_PAUSE -> DownloadTask.togglePause()
        }
        return START_STICKY
    }

    fun updateProgress(percent: Int, paused: Boolean, cancelling: Boolean = false) {
        if (!foreground) return
        setAwake(!paused && !cancelling)
        val now = android.os.SystemClock.elapsedRealtime()
        val stage = Triple(percent.coerceAtMost(99), paused, cancelling)
        val previous = lastStage
        // Keep notifications within Android's rate limit while making actions feel immediate.
        if (previous != null && previous.second == paused && previous.third == cancelling &&
            percent in 0..99 && now - lastUpdate < 800) return
        lastStage = stage
        lastUpdate = now
        notifications.notify(DOWNLOAD_ID, progressNotification(percent, paused, cancelling))
    }

    fun finishDownload(success: Boolean, failed: Boolean, next: DownloadRequest? = null,
                       journal: DownloadJournal? = null) {
        if (foreground) {
            val request = active
            if (request != null && (success || failed) && notifications.areNotificationsEnabled()) {
                val message = if (success) label("下载完成，打开 ACS 安装", "Download complete. Open ACS to install.")
                    else label("下载失败，打开 ACS 查看", "Download failed. Open ACS for details.")
                if (android.os.Build.VERSION.SDK_INT < 33 ||
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    notifications.notify(RESULT_ID, NotificationCompat.Builder(this, RESULT_CHANNEL)
                        .setSmallIcon(R.drawable.ic_download_notification)
                        .setContentTitle(request.title)
                        .setContentText(message)
                        .setContentIntent(openApp(request))
                        .setAutoCancel(true)
                        .build())
                }
            }
            if (next != null && journal != null) {
                active = next
                lastUpdate = 0L
                lastStage = null
                updateProgress(-1, false)
                DownloadTask.run(this, next, journal)
                return
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            foreground = false
        }
        setAwake(false)
        active = null
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        DownloadTask.serviceStopped(this)
        finishDownload(false, false)
    }

    override fun onDestroy() {
        DownloadTask.serviceStopped(this)
        setAwake(false)
        super.onDestroy()
    }

    private var lastStage: Triple<Int, Boolean, Boolean>? = null

    private fun createChannels() {
        notifications.createNotificationChannel(NotificationChannel(DOWNLOAD_CHANNEL,
            label("后台下载进度", "Background download progress"), NotificationManager.IMPORTANCE_LOW))
        notifications.createNotificationChannel(NotificationChannel(RESULT_CHANNEL,
            label("下载结果", "Download results"), NotificationManager.IMPORTANCE_LOW))
    }

    private fun setAwake(active: Boolean) {
        if (active && !wakeLock.isHeld) wakeLock.acquire(6 * 60 * 60 * 1000L)
        if (!active && wakeLock.isHeld) wakeLock.release()
    }

    private fun progressNotification(percent: Int, paused: Boolean, cancelling: Boolean): Notification {
        val request = requireNotNull(active)
        val status = when {
            cancelling -> label("正在取消", "Cancelling")
            paused -> label("下载已暂停", "Download paused")
            percent == 100 -> label("正在校验安装包", "Verifying APK")
            percent < 0 -> label("正在准备下载", "Preparing download")
            else -> label("正在下载", "Downloading")
        }
        val progress = percent.coerceIn(0, 99)
        val builder = NotificationCompat.Builder(this, DOWNLOAD_CHANNEL)
            .setSmallIcon(R.drawable.ic_download_notification)
            .setContentTitle(request.title)
            .setContentText(if (percent in 0..99) "$status · $progress%" else status)
            .setContentIntent(openApp(request))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(100, progress, percent < 0 || percent == 100)
        if (!cancelling) {
            builder.addAction(0, if (paused) label("继续", "Resume") else label("暂停", "Pause"),
                controlIntent(request, ACTION_PAUSE, 1))
            builder.addAction(0, label("取消", "Cancel"), controlIntent(request, ACTION_CANCEL, 2))
        }
        return builder.build().apply {
            if (!cancelling) {
                DownloadIsland.attach(this@DownloadService, this, request.title, status,
                    percent.takeIf { it in 0..99 })
            }
        }
    }

    private fun controlIntent(request: DownloadRequest, action: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, Intent(this, DownloadService::class.java).setAction(action)
            .setData(android.net.Uri.fromParts("acs-download", request.id, null))
            .putExtra("request", request.id), PendingIntent.FLAG_IMMUTABLE)

    private fun openApp(request: DownloadRequest) = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_PROJECT, request.catalogId), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun label(zh: String, en: String) = if (english) en else zh

    companion object {
        const val EXTRA_PROJECT = "download-project"
        private const val DOWNLOAD_CHANNEL = "download-progress"
        private const val RESULT_CHANNEL = "download-result"
        private const val DOWNLOAD_ID = 41
        private const val RESULT_ID = 42
        private const val ACTION_CANCEL = "io.github.u0axuan.androidchinasetup.CANCEL_DOWNLOAD"
        private const val ACTION_PAUSE = "io.github.u0axuan.androidchinasetup.PAUSE_DOWNLOAD"
    }
}

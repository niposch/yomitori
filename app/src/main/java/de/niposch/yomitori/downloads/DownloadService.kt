package de.niposch.yomitori.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import de.niposch.yomitori.Embedded
import de.niposch.yomitori.FirstRunActivity
import de.niposch.yomitori.R
import de.niposch.yomitori.dictionary.DictionaryDb
import de.niposch.yomitori.dictionary.get

/**
 * Keeps Yomitori running while [Downloads] works, with a notification saying how far it is: else
 * Android would stop it while the accessibility settings, or another app, are in front. Once it's
 * done, another notification says so and leads to trying Yomitori out.
 */
class DownloadService : Service() {
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val changed: () -> Unit = ::follow
    private var shownAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.downloads_title), NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel(CHANNEL_DONE, getString(R.string.downloads_done_channel), NotificationManager.IMPORTANCE_DEFAULT))
        manager.cancel(DONE)
        startForeground(PROGRESS, progress(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        Downloads.listeners += changed
        follow()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Downloads.listeners -= changed
        super.onDestroy()
    }

    /** Android's limit on how long it may take (Android 15) */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    private fun follow() {
        if (Downloads.working) {
            // Android drops updates that come faster
            val now = SystemClock.elapsedRealtime()
            if (now - shownAt < UPDATE_MS) return
            shownAt = now
            manager.notify(PROGRESS, progress())
            return
        }
        Downloads.listeners -= changed
        stopForeground(STOP_FOREGROUND_REMOVE)
        manager.notify(DONE, done())
        stopSelf()
    }

    private fun progress(): Notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_download)
        .setContentTitle(getString(R.string.downloads_working))
        .setProgress(100, (Downloads.overall(this) * 100).toInt(), false)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(opens(Intent(this, DownloadsActivity::class.java)))
        .build()

    private fun done(): Notification {
        val failed = Downloads.failed
        // Not once only the offline extras came, after the setup ended
        val ready = !Embedded.on && failed.isEmpty() && Downloads.dictionariesAsked && DictionaryDb.get(this).hasWords()
        return Notification.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(getString(if (failed.isEmpty()) R.string.downloads_done else R.string.downloads_some_failed))
            .setContentText(getString(if (ready) R.string.downloads_done_try else R.string.downloads_done_look))
            .setAutoCancel(true)
            .setContentIntent(opens(if (ready) FirstRunActivity.intent(this, FirstRunActivity.STEP_TRY) else Intent(this, DownloadsActivity::class.java)))
            .build()
    }

    private fun opens(intent: Intent): PendingIntent = PendingIntent.getActivity(
        this, intent.component.hashCode(), intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHANNEL = "downloads"
        private const val CHANNEL_DONE = "downloads_done"
        private const val PROGRESS = 1
        private const val DONE = 2
        private const val UPDATE_MS = 500L

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, DownloadService::class.java))
            } catch (e: IllegalStateException) {
                // Not allowed now: it goes on while Yomitori is open
                Log.w("YomitoriDownloads", "Couldn't start the download service", e)
            }
        }
    }
}

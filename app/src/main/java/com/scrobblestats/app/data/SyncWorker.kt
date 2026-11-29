package com.scrobblestats.app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.scrobblestats.app.R
import com.scrobblestats.app.ScrobbleStatsApp
import com.scrobblestats.app.domain.SyncStatus
import com.scrobblestats.app.ui.components.fmt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Sync via WorkManager (JobScheduler under the hood – no GMS).
 * A user-started sync that still has to load the history runs as a foreground worker with a
 * progress notification, so a large first sync continues when the app is closed.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = coroutineScope {
        val container = (applicationContext as ScrobbleStatsApp).container
        if (container.settings.currentCredentials() == null) return@coroutineScope Result.success()
        val wantsForeground = inputData.getBoolean(KEY_FOREGROUND, false) &&
            !container.settings.currentMarkers().fullHistory
        val progressJob = if (wantsForeground && runCatching { setForeground(foregroundInfo(SyncStatus(running = true))) }.isSuccess) {
            launch {
                container.syncEngine.status.collectLatest { s ->
                    if (s.running) runCatching { setForeground(foregroundInfo(s)) }
                    delay(1_000) // throttle notification updates
                }
            }
        } else null
        val ok = container.syncEngine.sync()
        progressJob?.cancel()
        // safety net: scrobbles that arrived while a submit was running are sent with the next sync
        if (container.database.queueDao().pending(1).isNotEmpty()) com.scrobblestats.app.scrobble.ScrobbleWorker.enqueue(applicationContext, delaySec = 5)
        if (ok && wantsForeground && container.settings.currentMarkers().fullHistory) notifyDone(container.syncEngine.status.value)
        if (ok) Result.success() else Result.retry()
    }

    private fun foregroundInfo(s: SyncStatus): ForegroundInfo {
        val ctx = applicationContext
        ensureChannel(ctx)
        val text = if (s.remoteTotal > 0) ctx.getString(R.string.sync_notification_progress, s.localCount.fmt(), s.remoteTotal.fmt())
        else ctx.getString(R.string.sync_running)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ctx.getString(R.string.sync_notification_title))
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(100, (s.progress * 100).toInt(), s.remoteTotal <= 0)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun notifyDone(s: SyncStatus) {
        val ctx = applicationContext
        ensureChannel(ctx)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ctx.getString(R.string.sync_notification_done_title))
            .setContentText(ctx.getString(R.string.sync_notification_done_text, s.localCount.fmt()))
            .setAutoCancel(true)
            .build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 1, n) }
    }

    companion object {
        private const val PERIODIC = "scrobble-periodic-sync"
        private const val NOW = "scrobble-sync-now"
        private const val KEY_FOREGROUND = "foreground"
        private const val CHANNEL = "sync"
        private const val NOTIFICATION_ID = 4711

        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.sync_channel_name), NotificationManager.IMPORTANCE_LOW)
            )
        }

        /** Background sync every [hours] hours; [replace] applies a changed interval right away. */
        fun schedule(context: Context, hours: Int = 1, replace: Boolean = false) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(hours.coerceIn(1, 24).toLong(), TimeUnit.HOURS).setConstraints(network).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC, if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, request,
            )
        }

        val INTERVALS = listOf(1, 3, 6, 12, 24)

        /** User-initiated sync (login, pull-to-refresh, "sync now"). */
        fun runNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(network)
                .setInputData(workDataOf(KEY_FOREGROUND to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
            WorkManager.getInstance(context).cancelUniqueWork(NOW)
        }
    }
}

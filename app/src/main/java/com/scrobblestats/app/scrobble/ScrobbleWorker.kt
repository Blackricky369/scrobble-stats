package com.scrobblestats.app.scrobble

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.scrobblestats.app.ScrobbleStatsApp
import com.scrobblestats.app.widget.WidgetUpdater
import java.util.concurrent.TimeUnit

/**
 * Sends the offline queue to Last.fm. Runs only with network; WorkManager keeps the job across
 * reboots and retries with exponential backoff, so no scrobble is lost in a dead zone.
 */
class ScrobbleWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as ScrobbleStatsApp).container
        return when (container.scrobbles.submitPending()) {
            SubmitOutcome.DONE -> { runCatching { WidgetUpdater.update(applicationContext, fetch = false) }; Result.success() }
            SubmitOutcome.RETRY -> Result.retry()
            SubmitOutcome.NO_SESSION -> Result.success() // nothing to do until the user connects a session
        }
    }

    companion object {
        private const val NAME = "scrobble-submit"

        /** [delaySec]: wait a little so several tracks end up in one request. */
        fun enqueue(context: Context, delaySec: Long = 20) {
            val request = OneTimeWorkRequestBuilder<ScrobbleWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(delaySec, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            // REPLACE: an older job waiting in a long backoff must never hold back new scrobbles
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun runNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<ScrobbleWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

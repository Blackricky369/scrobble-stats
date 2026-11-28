package com.scrobblestats.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.scrobblestats.app.MainActivity
import com.scrobblestats.app.R
import com.scrobblestats.app.ScrobbleStatsApp
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.ui.components.fmt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId

/** Home screen widget: now playing (or last scrobble) and today's scrobble count. Plain RemoteViews, no extra library. */
class ScrobbleWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.enqueue(context)
        WidgetUpdater.schedule(context)
    }

    override fun onEnabled(context: Context) { WidgetUpdater.schedule(context) }

    override fun onDisabled(context: Context) { WidgetUpdater.unschedule(context) }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) WidgetUpdater.enqueue(context)
    }

    companion object {
        const val ACTION_REFRESH = "com.scrobblestats.app.widget.REFRESH"
    }
}

class WidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        WidgetUpdater.update(applicationContext)
        return Result.success()
    }
}

object WidgetUpdater {
    private const val PERIODIC = "widget-refresh"

    /** Refresh every 15 minutes (Android's minimum for periodic work) while a widget exists. */
    fun schedule(context: Context) {
        val request = androidx.work.PeriodicWorkRequestBuilder<WidgetWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, androidx.work.ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun unschedule(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)

    fun hasWidgets(context: Context) = ids(context).isNotEmpty()

    /** Pure view construction – also used by the screenshot test. */
    fun buildViews(context: Context, label: String, title: String, subtitle: String, todayCount: Long, accent: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_scrobbles)
        views.setTextViewText(R.id.widget_label, label)
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_subtitle, subtitle)
        views.setTextColor(R.id.widget_label, accent)
        views.setTextColor(R.id.widget_count, accent)
        views.setTextViewText(R.id.widget_count, todayCount.fmt())
        views.setTextViewText(
            R.id.widget_count_label,
            context.resources.getQuantityString(R.plurals.widget_today, todayCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.widget_root, open)
        val refresh = PendingIntent.getBroadcast(
            context, 1, Intent(context, ScrobbleWidget::class.java).setAction(ScrobbleWidget.ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.widget_refresh, refresh)
        return views
    }

    fun enqueue(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "widget-update", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<WidgetWorker>().build()
        )
    }

    private fun ids(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, ScrobbleWidget::class.java))

    /**
     * Renders all widgets. [nowPlaying] can be passed by the app (already known); otherwise it
     * is fetched from Last.fm with a short timeout.
     */
    suspend fun update(context: Context, nowPlaying: NowPlaying? = null, fetch: Boolean = true) {
        val ids = ids(context)
        if (ids.isEmpty()) return
        val container = (context.applicationContext as ScrobbleStatsApp).container
        val dao = container.database.scrobbleDao()
        val creds = container.settings.currentCredentials()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone).atStartOfDay(zone).toEpochSecond()
        val localToday = dao.countBetween(today, System.currentTimeMillis() / 1000 + 1)
        val live = LiveMedia.current.value
        // One request gives both: today's scrobble count (total) and a "now playing" track.
        val page = if (fetch && creds != null) withTimeoutOrNull(8_000) {
            runCatching { container.lastFm.recentTracks(creds.apiKey, creds.username, limit = 1, from = today) }.getOrNull()
        } else null
        val todayCount = maxOf(localToday, page?.total ?: 0L)
        val np = live ?: nowPlaying ?: page?.tracks?.firstOrNull { it.nowPlaying }?.let {
            NowPlaying(it.track, it.artist, it.album.ifBlank { null }, it.imageUrl)
        }
        val latest = dao.latest()
        val accent = container.settings.accent.first().argb.toInt()

        val (label, title, subtitle) = when {
            creds == null -> Triple(context.getString(R.string.app_name), context.getString(R.string.widget_not_logged_in), "")
            np != null -> Triple(context.getString(R.string.now_playing_label), np.track, np.artist)
            latest != null -> Triple(context.getString(R.string.widget_last_played), latest.track, latest.artist)
            else -> Triple(context.getString(R.string.app_name), context.getString(R.string.widget_no_data), "")
        }
        val views = buildViews(context, label, title, subtitle, todayCount, accent)
        AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
    }
}

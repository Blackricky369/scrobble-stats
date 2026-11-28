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
    }
}

class WidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        WidgetUpdater.update(applicationContext)
        return Result.success()
    }
}

object WidgetUpdater {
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
        val todayCount = dao.countBetween(today, System.currentTimeMillis() / 1000 + 1)
        val np = nowPlaying ?: if (fetch && creds != null) {
            withTimeoutOrNull(8_000) { runCatching { container.lastFm.nowPlaying(creds.apiKey, creds.username) }.getOrNull() }
        } else null
        val latest = dao.latest()
        val accent = if (container.settings.accent.first() == AccentScheme.LASTFM_RED) 0xFFFF2A4B.toInt() else 0xFF00A8FF.toInt()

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

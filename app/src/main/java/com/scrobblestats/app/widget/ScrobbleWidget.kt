package com.scrobblestats.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.scrobblestats.app.MainActivity
import com.scrobblestats.app.R
import com.scrobblestats.app.ScrobbleStatsApp
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.ui.components.fmt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId

/**
 * Home screen widget: now playing (or last scrobble), media controls and today's scrobble count.
 * Plain RemoteViews (no extra library) with a compact (1 row) and a tall layout.
 */
class ScrobbleWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.enqueue(context)
        WidgetUpdater.schedule(context)
    }

    override fun onEnabled(context: Context) { WidgetUpdater.schedule(context) }

    override fun onDisabled(context: Context) { WidgetUpdater.unschedule(context) }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = when (intent.action) {
            ACTION_REFRESH -> { WidgetUpdater.enqueue(context); return }
            ACTION_PLAY_PAUSE -> MediaAction.PLAY_PAUSE
            ACTION_NEXT -> MediaAction.NEXT
            ACTION_PREVIOUS -> MediaAction.PREVIOUS
            else -> return
        }
        val pending = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            try { LiveMedia.control(context.applicationContext, action) } finally { pending.finish() }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.scrobblestats.app.widget.REFRESH"
        const val ACTION_PLAY_PAUSE = "com.scrobblestats.app.widget.PLAY_PAUSE"
        const val ACTION_NEXT = "com.scrobblestats.app.widget.NEXT"
        const val ACTION_PREVIOUS = "com.scrobblestats.app.widget.PREVIOUS"
    }
}

/** After an update of this app: bind the live mode again, send waiting scrobbles, check the battery setting. */
class UpdateReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        LiveMedia.ensureBound(context)
        com.scrobblestats.app.scrobble.ScrobbleWorker.enqueue(context, delaySec = 10)
        // some phones reset "battery: unrestricted" on updates – check and ask to fix it
        val pending = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            try {
                runCatching { BatteryCheck.afterUpdate(context.applicationContext) }
                runCatching { com.scrobblestats.app.data.Reports.reschedule(context.applicationContext) }
            } finally { pending.finish() }
        }
    }
}

class WidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        WidgetUpdater.update(applicationContext)
        return Result.success()
    }
}

/** Colours of the widget in the dark and the light theme. */
data class WidgetColors(val background: Int, val title: Int, val secondary: Int, val icon: Int) {
    companion object {
        val DARK = WidgetColors(R.drawable.widget_background, 0xFFF2F2F5.toInt(), 0xFF9A9AA8.toInt(), 0xFFD5D5DD.toInt())
        val LIGHT = WidgetColors(R.drawable.widget_background_light, 0xFF15151A.toInt(), 0xFF4E4E58.toInt(), 0xFF3A3A44.toInt())
    }
}

object WidgetUpdater {
    private const val PERIODIC = "widget-refresh"

    /** (min width dp, min height dp, layout) – also checked by the screenshot test in every size. */
    val WIDGET_SIZES = listOf(
        Triple(130f, 40f, R.layout.widget_scrobbles_narrow),
        Triple(270f, 40f, R.layout.widget_scrobbles),
        Triple(130f, 96f, R.layout.widget_scrobbles_tall),
    )

    /** Refresh every 15 minutes (Android's minimum for periodic work) while a widget exists. */
    fun schedule(context: Context) {
        val request = androidx.work.PeriodicWorkRequestBuilder<WidgetWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, androidx.work.ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun unschedule(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)

    fun hasWidgets(context: Context) = ids(context).isNotEmpty()

    private fun broadcast(context: Context, code: Int, action: String) = PendingIntent.getBroadcast(
        context, code, Intent(context, ScrobbleWidget::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Pure view construction – also used by the screenshot test.
     * [playing]: null = no controllable playback (controls hidden), true/false = playing/paused.
     */
    fun buildViews(
        context: Context, label: String, title: String, subtitle: String, todayCount: Long, accent: Int,
        colors: WidgetColors = WidgetColors.DARK, playing: Boolean? = null, layout: Int = R.layout.widget_scrobbles,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, layout)
        views.setInt(R.id.widget_root, "setBackgroundResource", colors.background)
        views.setTextViewText(R.id.widget_label, label)
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_subtitle, subtitle)
        views.setTextColor(R.id.widget_label, accent)
        views.setTextColor(R.id.widget_title, colors.title)
        views.setTextColor(R.id.widget_subtitle, colors.secondary)
        views.setTextColor(R.id.widget_count, accent)
        views.setTextColor(R.id.widget_count_label, colors.secondary)
        views.setTextViewText(R.id.widget_count, todayCount.fmt())
        views.setTextViewText(
            R.id.widget_count_label,
            context.resources.getQuantityString(R.plurals.widget_today, todayCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
        )
        views.setInt(R.id.widget_refresh, "setColorFilter", colors.secondary)
        views.setViewVisibility(R.id.widget_controls, if (playing == null) View.GONE else View.VISIBLE)
        views.setImageViewResource(R.id.widget_play, if (playing == true) R.drawable.ic_pause else R.drawable.ic_play)
        views.setInt(R.id.widget_play, "setColorFilter", accent)
        views.setInt(R.id.widget_prev, "setColorFilter", colors.icon)
        views.setInt(R.id.widget_next, "setColorFilter", colors.icon)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.widget_root, open)
        views.setOnClickPendingIntent(R.id.widget_refresh, broadcast(context, 1, ScrobbleWidget.ACTION_REFRESH))
        views.setOnClickPendingIntent(R.id.widget_play, broadcast(context, 2, ScrobbleWidget.ACTION_PLAY_PAUSE))
        views.setOnClickPendingIntent(R.id.widget_next, broadcast(context, 3, ScrobbleWidget.ACTION_NEXT))
        views.setOnClickPendingIntent(R.id.widget_prev, broadcast(context, 4, ScrobbleWidget.ACTION_PREVIOUS))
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
        val live = LiveMedia.playback.value
        // One request gives both: today's scrobble count (total) and a "now playing" track.
        val page = if (fetch && creds != null) withTimeoutOrNull(8_000) {
            runCatching { container.lastFm.recentTracks(creds.apiKey, creds.username, limit = 1, from = today) }.getOrNull()
        } else null
        val todayCount = maxOf(localToday, page?.total ?: 0L)
        val np = live?.nowPlaying ?: nowPlaying ?: page?.tracks?.firstOrNull { it.nowPlaying }?.let {
            NowPlaying(it.track, it.artist, it.album.ifBlank { null }, it.imageUrl)
        }
        val latest = dao.latest()
        val light = container.settings.lightMode.first()
        val accentScheme = container.settings.accent.first()
        val accent = (if (light) accentScheme.lightArgb else accentScheme.argb).toInt()

        val (label, title, subtitle) = when {
            creds == null -> Triple(context.getString(R.string.app_name), context.getString(R.string.widget_not_logged_in), "")
            live != null && !live.playing -> Triple(context.getString(R.string.np_paused), live.nowPlaying.track, live.nowPlaying.artist)
            np != null -> Triple(context.getString(R.string.now_playing_label), np.track, np.artist)
            latest != null -> Triple(context.getString(R.string.widget_last_played), latest.track, latest.artist)
            else -> Triple(context.getString(R.string.app_name), context.getString(R.string.widget_no_data), "")
        }
        val colors = if (light) WidgetColors.LIGHT else WidgetColors.DARK
        // Controls work through live mode or, without it, as media keys for the last active player.
        val playing: Boolean? = when {
            live != null -> live.playing
            np != null -> true
            else -> false
        }
        fun build(layout: Int, controls: Boolean = true) =
            buildViews(context, label, title, subtitle, todayCount, accent, colors, if (controls) playing else null, layout)
        // Android picks the biggest layout that fits. Every size keeps the controls: narrow row (track +
        // controls), wide row (+ today's count, refresh), two rows or more (control bar at the bottom).
        val views = RemoteViews(WIDGET_SIZES.associate { (w, h, layout) -> SizeF(w, h) to build(layout) })
        AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
    }
}

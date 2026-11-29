package com.scrobblestats.app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.scrobblestats.app.ErrorLog
import com.scrobblestats.app.MainActivity
import com.scrobblestats.app.R
import com.scrobblestats.app.ScrobbleStatsApp
import com.scrobblestats.app.ui.components.fmt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/** Optional notifications: evening streak reminder and the Sunday weekly report. */
object Reports {
    private const val CHANNEL = "reports"
    private const val REMINDER = "streak-reminder"
    private const val WEEKLY = "weekly-report"
    const val REMINDER_ID = 4801
    const val WEEKLY_ID = 4802

    val REMINDER_TIME: LocalTime = LocalTime.of(20, 0)
    val REPORT_TIME: LocalTime = LocalTime.of(18, 0)

    fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.reports_channel_name), NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    /** Pure – unit tested. Delay until the next [time] (today if still ahead, else tomorrow). */
    fun delayUntil(now: LocalDateTime, time: LocalTime): Duration {
        var next = now.toLocalDate().atTime(time)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next)
    }

    /** Pure – unit tested. Delay until the next Sunday at [time]. */
    fun delayUntilSunday(now: LocalDateTime, time: LocalTime): Duration {
        var next = now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).atTime(time)
        if (!next.isAfter(now)) next = next.plusWeeks(1)
        return Duration.between(now, next)
    }

    fun setReminder(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) { wm.cancelUniqueWork(REMINDER); return }
        val delay = delayUntil(LocalDateTime.now(), REMINDER_TIME)
        val request = PeriodicWorkRequestBuilder<StreakReminderWorker>(1, TimeUnit.DAYS, 1, TimeUnit.HOURS)
            .setInitialDelay(delay.toMinutes(), TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(REMINDER, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun setWeekly(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) { wm.cancelUniqueWork(WEEKLY); return }
        val delay = delayUntilSunday(LocalDateTime.now(), REPORT_TIME)
        val request = PeriodicWorkRequestBuilder<WeeklyReportWorker>(7, TimeUnit.DAYS, 3, TimeUnit.HOURS)
            .setInitialDelay(delay.toMinutes(), TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(WEEKLY, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    internal fun notify(context: Context, id: Int, title: String, text: String) {
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(id, n) }
    }

    /** Short forward sync so today's scrobbles from other devices count too (never longer than 30 s). */
    internal suspend fun quickSync(context: Context) {
        val container = (context.applicationContext as ScrobbleStatsApp).container
        withTimeoutOrNull(30_000) { runCatching { container.syncEngine.sync() } }
    }
}

/** 20:00: "your streak ends at midnight" if nothing was played today. */
class StreakReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as ScrobbleStatsApp).container
        if (!container.settings.streakReminder.first() || container.settings.currentCredentials() == null) return Result.success()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        if (container.settings.lastReminderDay() == today.toString()) return Result.success()
        Reports.quickSync(applicationContext)
        val dao = container.database.scrobbleDao()
        val start = today.atStartOfDay(zone).toEpochSecond()
        if (dao.countBetween(start, System.currentTimeMillis() / 1000 + 1) > 0) return Result.success()
        val streak = runCatching { container.stats.streaks() }.getOrNull() ?: return Result.success()
        if (streak.current <= 0) return Result.success()
        container.settings.setLastReminderDay(today.toString())
        val res = applicationContext.resources
        Reports.notify(
            applicationContext, Reports.REMINDER_ID,
            res.getString(R.string.reminder_title),
            res.getQuantityString(R.plurals.reminder_text, streak.current, streak.current.fmt()),
        )
        return Result.success()
    }
}

/** Sunday evening: the week in numbers. */
class WeeklyReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as ScrobbleStatsApp).container
        if (!container.settings.weeklyReport.first() || container.settings.currentCredentials() == null) return Result.success()
        val today = LocalDate.now()
        val week = "${today.get(IsoFields.WEEK_BASED_YEAR)}-${today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}"
        if (container.settings.lastReportWeek() == week) return Result.success()
        Reports.quickSync(applicationContext)
        val r = try { container.stats.weekReport(today) } catch (e: Exception) {
            ErrorLog.log("report", "weekly report failed", e); return Result.retry()
        }
        container.settings.setLastReportWeek(week)
        val ctx = applicationContext
        val lines = buildList {
            add(ctx.resources.getQuantityString(R.plurals.report_scrobbles, r.scrobbles.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), r.scrobbles.fmt()) +
                (com.scrobblestats.app.ui.components.deltaText(r.scrobbles, r.previous)?.let { " (${it.first} " + ctx.getString(R.string.report_vs_last_week) + ")" } ?: ""))
            r.topArtist?.let { add(ctx.getString(R.string.report_top_artist, it)) }
            if (r.topTrack != null && r.topTrackArtist != null) add(ctx.getString(R.string.report_top_track, r.topTrack, r.topTrackArtist))
            if (r.newArtists > 0) add(ctx.getString(R.string.report_new_artists, r.newArtists.fmt()))
            add(ctx.getString(R.string.report_active_days, r.activeDays))
        }
        Reports.notify(ctx, Reports.WEEKLY_ID, ctx.getString(R.string.report_title), lines.joinToString("\n"))
        return Result.success()
    }
}


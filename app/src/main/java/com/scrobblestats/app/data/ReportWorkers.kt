package com.scrobblestats.app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.scrobblestats.app.ErrorLog
import com.scrobblestats.app.MainActivity
import com.scrobblestats.app.R
import com.scrobblestats.app.ScrobbleStatsApp
import com.scrobblestats.app.ui.components.fmt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters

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

    /*
     * 1.5: a daily/weekly *periodic* WorkManager job drifted and was deferred by Doze for hours –
     * the reminder came too late (after midnight it no longer applies) or not at all, the weekly
     * report on Monday showed the new, empty week. Now an alarm (allowed while idle) fires at the
     * time, starts a one-time job, and the next alarm is set; after a reboot or an update the
     * alarms are set again.
     */
    const val ACTION_REMINDER = "com.scrobblestats.app.REMINDER"
    const val ACTION_WEEKLY = "com.scrobblestats.app.WEEKLY"

    private fun alarmIntent(context: Context, action: String) = PendingIntent.getBroadcast(
        context, if (action == ACTION_REMINDER) 41 else 42,
        Intent(context, ReportAlarmReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun alarm(context: Context, action: String, delay: Duration?) {
        val am = context.getSystemService(android.app.AlarmManager::class.java) ?: return
        val pi = alarmIntent(context, action)
        am.cancel(pi)
        if (delay == null) return
        am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + delay.toMillis(), pi)
    }

    fun setReminder(context: Context, enabled: Boolean) {
        WorkManager.getInstance(context).cancelUniqueWork(REMINDER) // the old periodic job of 1.4
        alarm(context, ACTION_REMINDER, if (enabled) delayUntil(LocalDateTime.now(), REMINDER_TIME) else null)
    }

    fun setWeekly(context: Context, enabled: Boolean) {
        WorkManager.getInstance(context).cancelUniqueWork(WEEKLY)
        alarm(context, ACTION_WEEKLY, if (enabled) delayUntilSunday(LocalDateTime.now(), REPORT_TIME) else null)
    }

    /** App start, reboot, update: set the alarms of the enabled notifications again. */
    suspend fun reschedule(context: Context) {
        val settings = (context.applicationContext as ScrobbleStatsApp).container.settings
        setReminder(context, settings.streakReminder.first())
        setWeekly(context, settings.weeklyReport.first())
    }

    /** Runs the check now as a one-time job (alarm fired, or "test" in the settings). */
    fun runNow(context: Context, action: String, test: Boolean = false) {
        val data = androidx.work.workDataOf(KEY_TEST to test)
        val req = if (action == ACTION_REMINDER) androidx.work.OneTimeWorkRequestBuilder<StreakReminderWorker>()
        else androidx.work.OneTimeWorkRequestBuilder<WeeklyReportWorker>()
        WorkManager.getInstance(context).enqueueUniqueWork(
            (if (action == ACTION_REMINDER) REMINDER else WEEKLY) + "-now", androidx.work.ExistingWorkPolicy.REPLACE,
            req.setInputData(data).setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build(),
        )
    }

    const val KEY_TEST = "test"

    /** Pure – unit tested. The Monday of the week a report on [today] is about: the week that ends on Sunday (today or before). */
    fun reportWeekStart(today: LocalDate): LocalDate =
        if (today.dayOfWeek == DayOfWeek.SUNDAY) today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        else today.with(TemporalAdjusters.previous(DayOfWeek.SUNDAY)).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Pure – unit tested. Current listening streak from the listening days (today counts once played). */
    fun currentStreak(days: Set<LocalDate>, today: LocalDate): Int {
        var d = if (today in days) today else today.minusDays(1)
        var n = 0
        while (d in days) { n++; d = d.minusDays(1) }
        return n
    }

    internal fun notify(context: Context, id: Int, title: String, text: String) {
        ensureChannel(context)
        if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            ErrorLog.info("report", "notifications are switched off for the app – nothing shown")
        }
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
        val test = inputData.getBoolean(Reports.KEY_TEST, false)
        if (!test) runCatching { Reports.setReminder(applicationContext, container.settings.streakReminder.first()) } // next evening
        if (!test && !container.settings.streakReminder.first() || container.settings.currentCredentials() == null) return Result.success()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        if (!test && container.settings.lastReminderDay() == today.toString()) return Result.success()
        Reports.quickSync(applicationContext)
        val dao = container.database.scrobbleDao()
        val start = today.atStartOfDay(zone).toEpochSecond()
        val playedToday = dao.countBetween(start, System.currentTimeMillis() / 1000 + 1) > 0
        // streak from the local days of the last 400 days – does not need the whole history
        val days = dao.perDay(today.minusDays(400).atStartOfDay(zone).toEpochSecond(), System.currentTimeMillis() / 1000 + 1)
            .mapNotNull { runCatching { LocalDate.parse(it.k) }.getOrNull() }.toSet()
        val streak = Reports.currentStreak(days, today)
        val res = applicationContext.resources
        if (test) {
            Reports.notify(
                applicationContext, Reports.REMINDER_ID, res.getString(R.string.reminder_title),
                if (playedToday) res.getString(R.string.reminder_test_played, streak.fmt())
                else res.getQuantityString(R.plurals.reminder_text, streak.coerceAtLeast(1), streak.coerceAtLeast(1).fmt()),
            )
            return Result.success()
        }
        if (playedToday) { ErrorLog.info("report", "evening reminder: already listened today – no notification"); return Result.success() }
        if (streak <= 0) { ErrorLog.info("report", "evening reminder: no running streak – no notification"); return Result.success() }
        container.settings.setLastReminderDay(today.toString())
        ErrorLog.info("report", "evening reminder shown (streak $streak)")
        Reports.notify(
            applicationContext, Reports.REMINDER_ID,
            res.getString(R.string.reminder_title),
            res.getQuantityString(R.plurals.reminder_text, streak, streak.fmt()),
        )
        return Result.success()
    }
}

/** Sunday evening: the week in numbers. */
class WeeklyReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as ScrobbleStatsApp).container
        val test = inputData.getBoolean(Reports.KEY_TEST, false)
        if (!test) runCatching { Reports.setWeekly(applicationContext, container.settings.weeklyReport.first()) } // next Sunday
        if (!test && !container.settings.weeklyReport.first() || container.settings.currentCredentials() == null) return Result.success()
        // the week that ended on Sunday – also when the job runs late (Monday) or as a test
        val monday = Reports.reportWeekStart(LocalDate.now())
        val week = "${monday.get(IsoFields.WEEK_BASED_YEAR)}-${monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}"
        if (!test && container.settings.lastReportWeek() == week) return Result.success()
        Reports.quickSync(applicationContext)
        val r = try { container.stats.weekReport(monday) } catch (e: Exception) {
            ErrorLog.log("report", "weekly report failed", e); return Result.retry()
        }
        if (!test) container.settings.setLastReportWeek(week)
        ErrorLog.info("report", "weekly report shown for week $week")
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



/** Alarm of the evening reminder / weekly report, and re-arming after reboot. */
class ReportAlarmReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Reports.ACTION_REMINDER, Reports.ACTION_WEEKLY -> Reports.runNow(context, intent.action!!)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> {
                val pending = goAsync()
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                    try { runCatching { Reports.reschedule(context.applicationContext) } } finally { pending.finish() }
                }
            }
        }
    }
}

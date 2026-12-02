package com.scrobblestats.app.widget

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.core.graphics.scale
import androidx.core.net.toUri
import com.scrobblestats.app.ErrorLog
import com.scrobblestats.app.MainActivity
import com.scrobblestats.app.R
import com.scrobblestats.app.ScrobbleStatsApp
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * The cover a player app puts into its media session – local, no internet needed. Written to a
 * small file so the image loader can show it like any other cover; only the current one is kept.
 */
object SessionArt {
    private const val DIR = "session_art"
    private const val MAX_PX = 512

    /** Bitmap from the session metadata (album art, art or display icon), or null. */
    fun bitmapOf(meta: MediaMetadata?): Bitmap? {
        meta ?: return null
        return listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            .firstNotNullOfOrNull { k -> runCatching { meta.getBitmap(k) }.getOrNull() }
            ?.takeIf { !it.isRecycled && it.width > 1 && it.height > 1 }
    }

    /** Stores [bitmap] for [key] (artist + track) and returns a file URI the image loader understands. */
    fun save(context: Context, key: String, bitmap: Bitmap): String? = runCatching {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        val name = "art_" + Integer.toHexString(key.lowercase().hashCode()) + ".jpg"
        val file = File(dir, name)
        if (!file.exists()) {
            val scaled = scaleDown(bitmap)
            file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            if (scaled !== bitmap) scaled.recycle()
        }
        dir.listFiles()?.filter { it.name != name }?.forEach { it.delete() }
        file.toUri().toString()
    }.onFailure { ErrorLog.log("live", "session art not saved", it) }.getOrNull()

    /** Bitmap of a stored cover (for the lock screen notification). */
    fun load(uri: String?): Bitmap? = uri?.takeIf { it.startsWith("file:") }?.let {
        runCatching { BitmapFactory.decodeFile(it.toUri().path) }.getOrNull()
    }

    private fun scaleDown(b: Bitmap): Bitmap {
        val max = maxOf(b.width, b.height)
        if (max <= MAX_PX) return b
        val f = MAX_PX.toFloat() / max
        return b.scale((b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true)
    }
}

/**
 * Optional notification with "now playing" and previous / play-pause / next – visible on the lock
 * screen. Off by default, needs live mode (only that knows what plays on this device).
 */
object NowPlayingNotifier {
    private const val CHANNEL = "now_playing"
    const val ID = 4901

    fun ensureChannel(context: Context) {
        val ch = NotificationChannel(CHANNEL, context.getString(R.string.lock_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun action(context: Context, code: Int, action: String) = PendingIntent.getBroadcast(
        context, 100 + code, Intent(context, ScrobbleWidget::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    suspend fun update(context: Context) {
        val settings = (context.applicationContext as ScrobbleStatsApp).container.settings
        val p = LiveMedia.playback.value
        if (!settings.lockScreen.first() || p == null) { cancel(context); return }
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val np = p.nowPlaying
        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(np.track)
            .setContentText(listOfNotNull(np.artist, np.album).joinToString(" · "))
            .setSubText(context.getString(if (p.playing) R.string.now_playing_label else R.string.np_paused))
            .setLargeIcon(SessionArt.load(np.imageUrl))
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setOngoing(p.playing)
            .addAction(R.drawable.ic_skip_previous, context.getString(R.string.ctl_previous), action(context, 1, ScrobbleWidget.ACTION_PREVIOUS))
            .addAction(
                if (p.playing) R.drawable.ic_pause else R.drawable.ic_play, context.getString(R.string.ctl_play_pause),
                action(context, 2, ScrobbleWidget.ACTION_PLAY_PAUSE),
            )
            .addAction(R.drawable.ic_skip_next, context.getString(R.string.ctl_next), action(context, 3, ScrobbleWidget.ACTION_NEXT))
        runCatching { context.getSystemService(NotificationManager::class.java).notify(ID, b.build()) }
            .onFailure { ErrorLog.log("live", "lock screen notification failed", it) }
    }

    fun cancel(context: Context) {
        runCatching { context.getSystemService(NotificationManager::class.java).cancel(ID) }
    }
}

/**
 * Some phones reset "battery: unrestricted" when an app is updated – then scrobbling and live
 * mode stop in the background. After every update the app checks it and asks to fix it.
 */
object BatteryCheck {
    private const val CHANNEL = "battery"
    const val ID = 4902
    private const val PREFS = "ui"
    private const val WAS_OK = "battery_was_unrestricted"
    private const val LOST = "battery_lost_after_update"

    fun isUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /** Remembers the current state (app start, back from the system settings). */
    fun record(context: Context) {
        val ok = isUnrestricted(context)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            if (ok) { putBoolean(WAS_OK, true); putBoolean(LOST, false) }
        }
        if (ok) runCatching { context.getSystemService(NotificationManager::class.java).cancel(ID) }
    }

    /** True while the setting got lost by an update and is still not fixed (dialog in the app). */
    fun lostAfterUpdate(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(LOST, false) && !isUnrestricted(context)

    fun dismiss(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(LOST, false) }

    /** Opens the system dialog "allow background use" – or, if a phone does not offer it, the list. */
    @android.annotation.SuppressLint("BatteryLife")
    fun open(context: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, ("package:" + context.packageName).toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(direct) }.onFailure {
            runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Called after an update ([Intent.ACTION_MY_PACKAGE_REPLACED]). */
    @android.annotation.SuppressLint("BatteryLife")
    suspend fun afterUpdate(context: Context) {
        if (isUnrestricted(context)) { record(context); return }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val settings = (context.applicationContext as ScrobbleStatsApp).container.settings
        // only worth a notice when it was unrestricted before or something needs the background
        val relevant = prefs.getBoolean(WAS_OK, false) || settings.scrobbleEnabled.first() || settings.lockScreen.first()
        if (!relevant) return
        prefs.edit { putBoolean(LOST, true) }
        ErrorLog.info("battery", "battery optimisation is on again after the update")
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.battery_channel_name), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val fix = PendingIntent.getActivity(
            context, 7, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, ("package:" + context.packageName).toUri()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            context, 8, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.battery_lost_title))
            .setContentText(context.getString(R.string.battery_lost_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.battery_lost_text)))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.battery_fix), fix)
            .setAutoCancel(true)
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(ID, n) }
    }
}

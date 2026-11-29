package com.scrobblestats.app.widget

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import com.scrobblestats.app.ErrorLog
import com.scrobblestats.app.ScrobbleStatsApp
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.scrobble.PlaybackTracker
import com.scrobblestats.app.scrobble.ScrobbleRules
import com.scrobblestats.app.scrobble.ScrobbleWorker
import com.scrobblestats.app.scrobble.TrackMeta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

enum class MediaAction { PLAY_PAUSE, NEXT, PREVIOUS }

/** What a media app on this device is doing right now (only while the optional live mode is enabled). */
data class LivePlayback(
    val nowPlaying: NowPlaying,
    val packageName: String,
    val playing: Boolean,
    val canPrevious: Boolean,
    val canNext: Boolean,
)

/** What is playing on this device right now, plus remote controls for it. */
object LiveMedia {
    private val _playback = MutableStateFlow<LivePlayback?>(null)
    val playback: StateFlow<LivePlayback?> = _playback.asStateFlow()

    private val _current = MutableStateFlow<NowPlaying?>(null)
    /** Track that is playing or paused on this device. */
    val current: StateFlow<NowPlaying?> = _current.asStateFlow()

    @Volatile internal var controller: MediaController? = null

    internal fun set(p: LivePlayback?) {
        _playback.value = p
        _current.value = p?.nowPlaying
    }

    fun isEnabled(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun component(context: Context) = ComponentName(context, MediaWatcherService::class.java)

    /**
     * Play/pause, next, previous. Uses the media session of the active player when live mode is
     * on, otherwise a media key event that Android routes to the last active player.
     */
    fun control(context: Context, action: MediaAction) {
        val c = controller
        if (c != null) {
            runCatching {
                val t = c.transportControls
                when (action) {
                    MediaAction.NEXT -> t.skipToNext()
                    MediaAction.PREVIOUS -> t.skipToPrevious()
                    MediaAction.PLAY_PAUSE -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING) t.pause() else t.play()
                }
            }.onSuccess { return }
        }
        val code = when (action) {
            MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MediaAction.PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val now = SystemClock.uptimeMillis()
        runCatching {
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
        }
    }
}

/**
 * Optional "live mode". Android only grants access to media sessions to notification
 * listeners, so this service is declared as one – but it never reads notifications
 * (onNotificationPosted is not overridden). It watches which track a media app plays to
 * refresh the widget, to offer remote controls and – if the user enabled it – to scrobble.
 */
class MediaWatcherService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var sessions: MediaSessionManager? = null
    private val controllers = mutableListOf<Pair<MediaController, MediaController.Callback>>()
    private var pending: Job? = null
    private var timer: Job? = null
    private var settingsJob: Job? = null

    private val trackers = HashMap<String, PlaybackTracker>()
    @Volatile private var scrobbleOn = false
    @Volatile private var allowed: Set<String> = emptySet()
    @Volatile private var autoCorrect = true
    private val seen = HashSet<String>()

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list.orEmpty()) }

    override fun onListenerConnected() {
        val msm = getSystemService(MediaSessionManager::class.java) ?: return
        sessions = msm
        val component = LiveMedia.component(this)
        val settings = (application as ScrobbleStatsApp).container.settings
        settingsJob?.cancel()
        settingsJob = scope.launch {
            combine(settings.scrobbleEnabled, settings.allowedPlayers, settings.autoCorrect) { a, b, c -> Triple(a, b, c) }
                .collect { (on, players, correct) ->
                    scrobbleOn = on; allowed = players; autoCorrect = correct
                    evaluate()
                }
        }
        runCatching { msm.addOnActiveSessionsChangedListener(sessionsListener, component) }
        attach(runCatching { msm.getActiveSessions(component) }.getOrDefault(emptyList()))
    }

    override fun onListenerDisconnected() {
        runCatching { sessions?.removeOnActiveSessionsChangedListener(sessionsListener) }
        settingsJob?.cancel()
        // Finish running plays: a track that already reached its threshold is still scrobbled.
        val now = System.currentTimeMillis()
        trackers.values.forEach { handle(it.update(null, false, -1, now)) }
        trackers.clear()
        detachAll()
        LiveMedia.set(null)
        publish()
    }

    override fun onDestroy() {
        detachAll()
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    private fun attach(list: List<MediaController>) {
        detachAll()
        list.forEach { c ->
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = evaluate()
                override fun onMetadataChanged(metadata: MediaMetadata?) = evaluate()
                override fun onSessionDestroyed() = evaluate()
            }
            c.registerCallback(cb)
            controllers += c to cb
        }
        evaluate()
    }

    private fun detachAll() {
        controllers.forEach { (c, cb) -> runCatching { c.unregisterCallback(cb) } }
        controllers.clear()
        LiveMedia.controller = null
    }

    private fun metaOf(c: MediaController): TrackMeta? {
        val meta = c.metadata ?: return null
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim()
        val artist = (meta.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST))?.trim()
        if (title.isNullOrBlank() || artist.isNullOrBlank()) return null
        return TrackMeta(
            artist = artist, track = title,
            album = meta.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim().orEmpty(),
            albumArtist = meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.trim().orEmpty(),
            durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
        )
    }

    private fun evaluate() {
        val now = System.currentTimeMillis()
        val active = controllers.map { it.first }
        // ---- display & controls: the playing app, else the most recent paused one
        val playing = active.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val shown = playing ?: active.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PAUSED && metaOf(it) != null }
        LiveMedia.controller = shown ?: active.firstOrNull()
        val meta = shown?.let { metaOf(it) }
        val live = if (shown != null && meta != null) {
            val actions = shown.playbackState?.actions ?: 0L
            LivePlayback(
                NowPlaying(meta.track, meta.artist, meta.album.ifBlank { null }, null),
                shown.packageName,
                playing = shown === playing,
                canPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L || actions == 0L,
                canNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L || actions == 0L,
            )
        } else null
        if (live != LiveMedia.playback.value) {
            LiveMedia.set(live)
            publish()
        }

        // ---- scrobbling: one tracker per media app
        active.forEach { c ->
            val pkg = c.packageName
            val isPlaying = c.playbackState?.state == PlaybackState.STATE_PLAYING
            val raw = metaOf(c)
            if (isPlaying && raw != null && seen.add(pkg)) {
                val settings = (application as ScrobbleStatsApp).container.settings
                scope.launch { runCatching { settings.markPlayerSeen(pkg) } }
            }
            if (!scrobbleOn || pkg !in allowed) { trackers.remove(pkg); return@forEach }
            val m = raw?.let { if (autoCorrect) ScrobbleRules.correct(it) else it }
            val tracker = trackers.getOrPut(pkg) { PlaybackTracker(pkg) }
            handle(tracker.update(m, isPlaying, c.playbackState?.position ?: -1, now))
        }
        // apps whose session disappeared: finish their play
        (trackers.keys - active.map { it.packageName }.toSet()).forEach { pkg ->
            trackers.remove(pkg)?.let { handle(it.update(null, false, -1, now)) }
        }
        scheduleTimer()
    }

    private fun handle(events: List<PlaybackTracker.Event>) {
        if (events.isEmpty()) return
        val container = (application as ScrobbleStatsApp).container
        events.forEach { e ->
            scope.launch(Dispatchers.IO) {
                try {
                    when (e) {
                        is PlaybackTracker.Event.NowPlaying -> container.scrobbles.nowPlaying(e.meta)
                        is PlaybackTracker.Event.Scrobble -> {
                            if (container.scrobbles.enqueue(e.meta, e.startedAtSec, e.player)) ScrobbleWorker.enqueue(applicationContext)
                        }
                    }
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    ErrorLog.log("scrobble", "event failed", t)
                }
            }
        }
    }

    /** Wakes up exactly when the next track reaches its scrobble threshold. */
    private fun scheduleTimer() {
        timer?.cancel()
        val now = System.currentTimeMillis()
        val wait = trackers.values.mapNotNull { it.msUntilThreshold(now) }.minOrNull() ?: return
        timer = scope.launch {
            delay(wait + 500)
            val t = System.currentTimeMillis()
            trackers.values.toList().forEach { handle(it.tick(t)) }
            scheduleTimer()
        }
    }

    /** Debounced widget refresh (players often send several updates per track change). */
    private fun publish() {
        pending?.cancel()
        pending = scope.launch {
            delay(600)
            runCatching { WidgetUpdater.update(applicationContext, fetch = false) }
        }
    }
}

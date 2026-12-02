package com.scrobblestats.app.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
import kotlinx.coroutines.flow.first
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
    /** All media sessions the live mode currently sees (playing ones first). */
    @Volatile internal var controllers: List<MediaController> = emptyList()

    internal fun set(p: LivePlayback?) {
        _playback.value = p
        _current.value = p?.nowPlaying
    }

    fun isEnabled(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun component(context: Context) = ComponentName(context, MediaWatcherService::class.java)

    /**
     * After an app update Android often leaves the listener unbound until the permission is toggled
     * or the phone restarts – ask the system to bind it again (no-op when it is already connected).
     */
    fun ensureBound(context: Context) {
        if (!isEnabled(context)) return
        runCatching { NotificationListenerService.requestRebind(component(context)) }
            .onFailure { ErrorLog.log("live", "rebind failed", it) }
    }

    /**
     * Play/pause, next, previous – only for apps the user allows (settings → player apps).
     *  1. live mode on: the playing (else the paused) session of an allowed app
     *  2. otherwise a media button sent directly to the last allowed app that played
     *  3. only if no app is excluded at all: a plain media key (Android picks the last active player)
     */
    suspend fun control(context: Context, action: MediaAction) {
        val settings = (context.applicationContext as ScrobbleStatsApp).container.settings
        val blocked = settings.controlBlocked.first()
        val sessions = controllers.sortedByDescending { rank(it) }
        val c = sessions.firstOrNull { it.packageName !in blocked && rank(it) > 0 }
        if (c != null) {
            val ok = runCatching {
                val t = c.transportControls
                when (action) {
                    MediaAction.NEXT -> t.skipToNext()
                    MediaAction.PREVIOUS -> t.skipToPrevious()
                    MediaAction.PLAY_PAUSE -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING) t.pause() else t.play()
                }
            }.isSuccess
            if (ok) { runCatching { settings.setLastPlayer(c.packageName) }; return }
        }
        val code = when (action) {
            MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MediaAction.PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0)
        val up = KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0)
        val target = settings.lastPlayer.first()?.takeIf { it !in blocked }
        if (target != null) {
            runCatching {
                listOf(down, up).forEach { ev ->
                    context.sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(target).putExtra(Intent.EXTRA_KEY_EVENT, ev))
                }
            }
            return
        }
        if (blocked.isNotEmpty()) {
            ErrorLog.info("control", "no allowed player known – button ignored (excluded: ${blocked.size})")
            return
        }
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        runCatching { audio.dispatchMediaKeyEvent(down); audio.dispatchMediaKeyEvent(up) }
    }

    /** 2 = playing, 1 = paused with a track, 0 = idle. */
    private fun rank(c: MediaController): Int = when {
        c.playbackState?.state == PlaybackState.STATE_PLAYING -> 2
        c.metadata != null && c.playbackState?.state in setOf(PlaybackState.STATE_PAUSED, PlaybackState.STATE_STOPPED, PlaybackState.STATE_BUFFERING) -> 1
        else -> 0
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

    /** One tracker per media *session* – an app can have several (an old, paused one next to the playing one). */
    private val trackers = HashMap<android.media.session.MediaSession.Token, PlaybackTracker>()
    private var lastPlayingPkg: String? = null
    @Volatile private var scrobbleOn = false
    @Volatile private var allowed: Set<String> = emptySet()
    @Volatile private var autoCorrect = true
    @Volatile private var controlBlocked: Set<String> = emptySet()
    /** Mirror of the stored player list – re-filled after a logout/restore clears it. */
    @Volatile private var seen: Set<String> = emptySet()
    private var seenJob: Job? = null
    private var sessionJob: Job? = null
    private var lockJob: Job? = null
    /** Cover from the shown session (file URI) and the track it belongs to. */
    private var artFor: String? = null
    private var artUri: String? = null
    private var artJob: Job? = null
    private var lastSkipped: String? = null
    private val noMetaLogged = HashMap<String, Long>()

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list.orEmpty()) }

    override fun onListenerConnected() {
        val msm = getSystemService(MediaSessionManager::class.java) ?: return
        sessions = msm
        val component = LiveMedia.component(this)
        val settings = (application as ScrobbleStatsApp).container.settings
        settingsJob?.cancel()
        settingsJob = scope.launch {
            combine(settings.scrobbleEnabled, settings.allowedPlayers, settings.autoCorrect, settings.controlBlocked) { a, b, c, d ->
                listOf(a, b, c, d)
            }.collect { (on, players, correct, blocked) ->
                @Suppress("UNCHECKED_CAST")
                run { scrobbleOn = on as Boolean; allowed = players as Set<String>; autoCorrect = correct as Boolean; controlBlocked = blocked as Set<String> }
                evaluate()
            }
        }
        seenJob?.cancel()
        seenJob = scope.launch { settings.seenPlayers.collect { stored -> seen = stored } }
        lockJob?.cancel()
        lockJob = scope.launch { settings.lockScreen.collect { runCatching { NowPlayingNotifier.update(applicationContext) } } }
        // Last.fm session connected again (e.g. after "disconnect" + new login): start over like
        // switching the live mode off and on – fresh media callbacks, "now playing", send the queue.
        sessionJob?.cancel()
        sessionJob = scope.launch {
            var had: Boolean? = null
            settings.sessionUser.collect { user ->
                val has = user != null
                if (had == false && has) reconnect(msm, component)
                had = has
            }
        }
        runCatching { msm.removeOnActiveSessionsChangedListener(sessionsListener) } // a rebind must not register it twice
        runCatching { msm.addOnActiveSessionsChangedListener(sessionsListener, component) }
        attach(runCatching { msm.getActiveSessions(component) }.getOrDefault(emptyList()))
        ErrorLog.info("live", "live mode connected, ${controllers.size} media session(s)")
    }

    override fun onListenerDisconnected() {
        runCatching { sessions?.removeOnActiveSessionsChangedListener(sessionsListener) }
        settingsJob?.cancel()
        seenJob?.cancel()
        sessionJob?.cancel()
        lockJob?.cancel()
        // Finish running plays: a track that already reached its threshold is still scrobbled.
        val now = System.currentTimeMillis()
        trackers.values.forEach { handle(it.update(null, false, -1, now)) }
        trackers.clear()
        detachAll()
        LiveMedia.set(null)
        publish()
        NowPlayingNotifier.cancel(this)
        ErrorLog.info("live", "live mode disconnected")
    }

    override fun onDestroy() {
        detachAll()
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    private fun reconnect(msm: MediaSessionManager, component: android.content.ComponentName) {
        ErrorLog.info("live", "Last.fm session connected – live mode restarts")
        trackers.values.forEach { it.resendNowPlaying() }
        attach(runCatching { msm.getActiveSessions(component) }.getOrDefault(emptyList()))
        val container = (application as ScrobbleStatsApp).container
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (container.scrobbles.submitPending() == com.scrobblestats.app.scrobble.SubmitOutcome.RETRY) ScrobbleWorker.enqueue(applicationContext)
            }
        }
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
        LiveMedia.controllers = emptyList()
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
        LiveMedia.controllers = active
        // ---- display & controls: the playing app, else the most recent paused one
        val playing = active.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        // a paused app the user excluded from the controls is not offered in banner and widget
        val shown = playing ?: active.firstOrNull {
            it.packageName !in controlBlocked && it.playbackState?.state == PlaybackState.STATE_PAUSED && metaOf(it) != null
        }
        LiveMedia.controller = shown
        val meta = shown?.let { metaOf(it) }
        val artKey = if (shown != null && meta != null) "${shown.packageName}|${meta.artist}|${meta.track}" else null
        if (artKey != artFor) { artFor = artKey; artUri = null; artJob?.cancel() }
        if (artKey != null && artUri == null && artJob?.isActive != true) {
            // the player's own cover: local, no internet – saved once per track
            SessionArt.bitmapOf(shown?.metadata)?.let { bmp ->
                artJob = scope.launch {
                    val uri = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        // kept for "Recent" & co. under the names as played and as auto-corrected
                        val m = meta!!
                        val c = ScrobbleRules.correct(m)
                        val keys = (com.scrobblestats.app.data.PlayerArtStore.keysFor(m.artist, m.album, m.track) +
                            com.scrobblestats.app.data.PlayerArtStore.keysFor(c.artist, c.album, c.track)).distinctBy { it.id }
                        (application as ScrobbleStatsApp).container.playerArt.save(bmp, keys)
                        SessionArt.save(applicationContext, artKey, bmp)
                    }
                    if (artFor == artKey && uri != null) { artUri = uri; evaluate() }
                }
            }
        }
        val live = if (shown != null && meta != null) {
            val actions = shown.playbackState?.actions ?: 0L
            LivePlayback(
                NowPlaying(meta.track, meta.artist, meta.album.ifBlank { null }, artUri),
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

        val settings = (application as ScrobbleStatsApp).container.settings
        playing?.packageName?.let { pkg ->
            if (pkg != lastPlayingPkg) { lastPlayingPkg = pkg; scope.launch { runCatching { if (pkg !in settings.controlBlocked.first()) settings.setLastPlayer(pkg) } } }
        }

        // ---- scrobbling: one tracker per media session
        active.forEach { c ->
            val pkg = c.packageName
            val token = c.sessionToken
            val isPlaying = c.playbackState?.state == PlaybackState.STATE_PLAYING
            val raw = metaOf(c)
            // every app with a media session (playing or paused) shows up in the player list
            if (raw != null && pkg != packageName && pkg !in seen) {
                seen = seen + pkg
                scope.launch { runCatching { settings.markPlayerSeen(pkg) } }
            }
            if (!scrobbleOn || pkg !in allowed) {
                trackers.remove(token)
                // diagnosis: scrobbling is on, but this player is not allowed – once per track
                if (scrobbleOn && isPlaying && raw != null && pkg != packageName) {
                    val k = "$pkg|${raw.artist}|${raw.track}"
                    if (k != lastSkipped) {
                        lastSkipped = k
                        scope.launch(Dispatchers.IO) {
                            (application as ScrobbleStatsApp).container.scrobbles.log(raw.artist, raw.track, pkg,
                                com.scrobblestats.app.scrobble.LogStatus.SKIPPED, com.scrobblestats.app.scrobble.LogReason.PLAYER_NOT_ALLOWED)
                        }
                    }
                }
                return@forEach
            }
            // diagnosis: an allowed player plays, but tells nothing about the track
            if (isPlaying && raw == null && pkg != packageName && (noMetaLogged[pkg] ?: 0L) < now - 30 * 60_000L) {
                noMetaLogged[pkg] = now
                val title = c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
                scope.launch(Dispatchers.IO) {
                    (application as ScrobbleStatsApp).container.scrobbles.log(
                        "?", title.ifBlank { "?" }, pkg,
                        com.scrobblestats.app.scrobble.LogStatus.SKIPPED, com.scrobblestats.app.scrobble.LogReason.NO_METADATA,
                    )
                }
            }
            val m = raw?.let { if (autoCorrect) ScrobbleRules.correct(it) else it }
            val tracker = trackers.getOrPut(token) { PlaybackTracker(pkg) }
            handle(tracker.update(m, isPlaying, c.playbackState?.position ?: -1, now))
        }
        // sessions that disappeared: finish their play
        (trackers.keys - active.map { it.sessionToken }.toSet()).forEach { token ->
            trackers.remove(token)?.let { handle(it.update(null, false, -1, now)) }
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
                            if (container.scrobbles.enqueue(e.meta, e.startedAtSec, e.player)) {
                                ErrorLog.info("scrobble", "queued: ${e.meta.artist} – ${e.meta.track}")
                                // send right away; WorkManager retries later if there is no network
                                if (container.scrobbles.submitPending() == com.scrobblestats.app.scrobble.SubmitOutcome.RETRY) {
                                    ScrobbleWorker.enqueue(applicationContext)
                                }
                            } else ErrorLog.info("scrobble", "duplicate, not queued: ${e.meta.artist} – ${e.meta.track}")
                        }
                        is PlaybackTracker.Event.NotCounted -> container.scrobbles.log(
                            e.meta.artist, e.meta.track, e.player,
                            com.scrobblestats.app.scrobble.LogStatus.SKIPPED,
                            if (e.thresholdMs == null) com.scrobblestats.app.scrobble.LogReason.TRACK_TOO_SHORT else com.scrobblestats.app.scrobble.LogReason.NOT_LONG_ENOUGH,
                            "${e.playedMs / 1000}" + (e.thresholdMs?.let { "/${it / 1000}" } ?: ""),
                        ).also { ErrorLog.info(
                            "scrobble",
                            "not counted: ${e.meta.artist} – ${e.meta.track} (played ${e.playedMs / 1000} s" +
                                (e.thresholdMs?.let { ", needed ${it / 1000} s)" } ?: ", track ≤ 30 s)"),
                        ) }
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
            runCatching { NowPlayingNotifier.update(applicationContext) }
        }
    }
}

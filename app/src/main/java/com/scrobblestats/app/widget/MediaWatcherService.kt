package com.scrobblestats.app.widget

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import com.scrobblestats.app.domain.NowPlaying
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What is playing on this device right now (only filled while the optional live mode is enabled). */
object LiveMedia {
    private val _current = MutableStateFlow<NowPlaying?>(null)
    val current: StateFlow<NowPlaying?> = _current.asStateFlow()
    internal fun set(np: NowPlaying?) { _current.value = np }

    fun isEnabled(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun component(context: Context) = ComponentName(context, MediaWatcherService::class.java)
}

/**
 * Optional "live mode". Android only grants access to media sessions to notification
 * listeners, so this service is declared as one – but it never reads notifications
 * (onNotificationPosted is not overridden). It only watches which track a media app is
 * playing and refreshes the home screen widget immediately.
 */
class MediaWatcherService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var sessions: MediaSessionManager? = null
    private val controllers = mutableListOf<Pair<MediaController, MediaController.Callback>>()
    private var pending: Job? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list.orEmpty()) }

    override fun onListenerConnected() {
        val msm = getSystemService(MediaSessionManager::class.java) ?: return
        sessions = msm
        val component = LiveMedia.component(this)
        runCatching { msm.addOnActiveSessionsChangedListener(sessionsListener, component) }
        attach(runCatching { msm.getActiveSessions(component) }.getOrDefault(emptyList()))
    }

    override fun onListenerDisconnected() {
        runCatching { sessions?.removeOnActiveSessionsChangedListener(sessionsListener) }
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
    }

    private fun evaluate() {
        val playing = controllers.map { it.first }.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val meta = playing?.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val np = if (!title.isNullOrBlank() && !artist.isNullOrBlank())
            NowPlaying(title, artist, meta.getString(MediaMetadata.METADATA_KEY_ALBUM), null) else null
        if (np != LiveMedia.current.value) {
            LiveMedia.set(np)
            publish()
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

package com.scrobblestats.app.scrobble

/** A track as reported by a media app. */
data class TrackMeta(
    val artist: String,
    val track: String,
    val album: String,
    val albumArtist: String,
    /** 0 when the player does not report a duration. */
    val durationMs: Long,
)

/** Last.fm's scrobble rules and the automatic clean-up of typical player spellings. Pure – unit tested. */
object ScrobbleRules {
    /** Tracks of 30 seconds or less are never scrobbled. */
    const val MIN_TRACK_MS = 30_000L
    /** … otherwise after half the track or four minutes, whichever comes first. */
    const val MAX_THRESHOLD_MS = 240_000L
    /** Last.fm refuses scrobbles older than about 14 days. */
    const val MAX_AGE_SEC = 14L * 86_400

    /** Played time after which a track counts, or null if it can never be scrobbled. */
    fun thresholdMs(durationMs: Long): Long? = when {
        durationMs <= 0 -> MAX_THRESHOLD_MS              // unknown length: only the 4-minute rule applies
        durationMs <= MIN_TRACK_MS -> null
        else -> minOf(durationMs / 2, MAX_THRESHOLD_MS)
    }

    fun isTooOld(uts: Long, nowSec: Long): Boolean = nowSec - uts > MAX_AGE_SEC

    private val remaster = Regex(
        """\s*[(\[]\s*(\d{4}\s+)?(digital(ly)?\s+)?remaster(ed)?(\s+(version|\d{4}))?\s*(\d{4})?\s*[)\]]""" +
            """|\s+-\s+(\d{4}\s+)?(digital(ly)?\s+)?remaster(ed)?(\s+(version|\d{4}))?(\s+\d{4})?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val featInTitle = Regex("""\s*[(\[]\s*(feat\.?|ft\.?|featuring|with)\s+[^)\]]+[)\]]""", RegexOption.IGNORE_CASE)
    private val featDash = Regex("""\s+-\s+(feat\.?|ft\.?|featuring)\s+.+$""", RegexOption.IGNORE_CASE)
    private val featInArtist = Regex("""\s*(,\s*|\s+)(feat\.?|ft\.?|featuring)\s+.+$""", RegexOption.IGNORE_CASE)
    private val topicSuffix = Regex("""\s+-\s+Topic$""")
    private val vevoSuffix = Regex("""(?<=\S)VEVO$""")
    private val explicitTag = Regex("""\s*[(\[]\s*(explicit|clean)(\s+version)?\s*[)\]]""", RegexOption.IGNORE_CASE)

    fun cleanTitle(title: String): String {
        val t = title.replace(remaster, "").replace(featInTitle, "").replace(featDash, "").replace(explicitTag, "")
        return t.collapse().ifBlank { title.trim() }
    }

    fun cleanArtist(artist: String): String {
        val a = artist.replace(topicSuffix, "").replace(vevoSuffix, "").replace(featInArtist, "")
        return a.collapse().ifBlank { artist.trim() }
    }

    fun cleanAlbum(album: String): String = album.replace(remaster, "").replace(explicitTag, "").collapse().ifBlank { album.trim() }

    fun correct(meta: TrackMeta): TrackMeta = meta.copy(
        artist = cleanArtist(meta.artist),
        track = cleanTitle(meta.track),
        album = cleanAlbum(meta.album),
        albumArtist = if (meta.albumArtist.isBlank()) "" else cleanArtist(meta.albumArtist),
    )

    private fun String.collapse() = replace(Regex("\\s+"), " ").trim()
}

/**
 * Follows the playback of one media app and decides when a track is played long enough to be
 * scrobbled. Feed it every state change; it returns what to do. Pure – unit tested with a fake clock.
 */
class PlaybackTracker(private val player: String) {
    sealed interface Event {
        /** A new track started: report "now playing". */
        data class NowPlaying(val meta: TrackMeta) : Event
        /** The track has been played long enough. [startedAtSec] is the scrobble timestamp. */
        data class Scrobble(val meta: TrackMeta, val startedAtSec: Long, val player: String) : Event
        /** A track was left before its threshold (for the log only). */
        data class NotCounted(val meta: TrackMeta, val playedMs: Long, val thresholdMs: Long?, val player: String = "") : Event
    }

    private var meta: TrackMeta? = null
    private var startedAtSec = 0L
    private var playedMs = 0L
    private var resumedAtMs: Long? = null
    private var scrobbled = false
    private var lastPositionMs = -1L
    private var nowPlayingSent = false
    private var everPlayed = false

    val current: TrackMeta? get() = meta
    val isPlaying: Boolean get() = resumedAtMs != null

    /** Played time of the current track at [nowMs]. */
    fun playedMs(nowMs: Long): Long = playedMs + (resumedAtMs?.let { nowMs - it } ?: 0L)

    /** Milliseconds until the current track reaches its threshold (null: nothing pending). */
    fun msUntilThreshold(nowMs: Long): Long? {
        val m = meta ?: return null
        if (scrobbled || resumedAtMs == null) return null
        val t = ScrobbleRules.thresholdMs(m.durationMs) ?: return null
        return (t - playedMs(nowMs)).coerceAtLeast(0)
    }

    /**
     * @param newMeta the track the player reports (null: nothing / stopped)
     * @param playing whether it is playing right now
     * @param positionMs playback position if the player reports one (-1 otherwise); a jump back to
     *   the start after a scrobble means the same track is played again (repeat)
     */
    fun update(newMeta: TrackMeta?, playing: Boolean, positionMs: Long, nowMs: Long): List<Event> {
        val events = ArrayList<Event>()
        val same = newMeta != null && meta != null && newMeta.artist == meta!!.artist && newMeta.track == meta!!.track
        val restarted = same && scrobbled && positionMs in 0..5_000 && lastPositionMs > 15_000
        if (!same || restarted) {
            check(nowMs)?.let { events += it }
            pause(nowMs)
            meta?.let { old -> if (!scrobbled && playedMs >= 5_000) events += Event.NotCounted(old, playedMs, ScrobbleRules.thresholdMs(old.durationMs), player) }
            meta = newMeta
            startedAtSec = nowMs / 1000
            playedMs = 0
            scrobbled = false
            nowPlayingSent = false
            everPlayed = false
        } else if (newMeta.durationMs > 0 && meta!!.durationMs <= 0) {
            meta = meta!!.copy(durationMs = newMeta.durationMs) // some players report the length late
        }
        if (positionMs >= 0) lastPositionMs = positionMs
        val m = meta
        if (m != null) {
            if (playing && resumedAtMs == null) resumedAtMs = nowMs
            if (!playing) pause(nowMs)
            // Players often switch the title while buffering / skipping and only then start playing:
            // "now playing" and the scrobble timestamp belong to the moment playback really starts.
            if (playing && !everPlayed) { everPlayed = true; startedAtSec = nowMs / 1000 }
            if (playing && !nowPlayingSent) { nowPlayingSent = true; events += Event.NowPlaying(m) }
        }
        check(nowMs)?.let { events += it }
        return events
    }

    /** A Last.fm session was (re)connected: report the running track as "now playing" again. */
    fun resendNowPlaying() { nowPlayingSent = false }

    /** Call when a scheduled timer fires. */
    fun tick(nowMs: Long): List<Event> = listOfNotNull(check(nowMs))

    private fun pause(nowMs: Long) {
        resumedAtMs?.let { playedMs += nowMs - it }
        resumedAtMs = null
    }

    private fun check(nowMs: Long): Event? {
        val m = meta ?: return null
        if (scrobbled) return null
        val t = ScrobbleRules.thresholdMs(m.durationMs) ?: return null
        if (playedMs(nowMs) < t) return null
        scrobbled = true
        return Event.Scrobble(m, startedAtSec, player)
    }
}

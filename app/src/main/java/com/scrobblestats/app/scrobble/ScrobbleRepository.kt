package com.scrobblestats.app.scrobble

import com.scrobblestats.app.ErrorLog
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.local.QueuedScrobble
import com.scrobblestats.app.data.local.ScrobbleEntity
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.data.remote.LastFmException
import com.scrobblestats.app.data.remote.RecentTrack
import com.scrobblestats.app.data.remote.ScrobbleRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class SubmitOutcome { DONE, RETRY, NO_SESSION }

/** Scrobble diagnosis: what happened to a play. */
enum class LogStatus { SENT, QUEUED, DUPLICATE, REJECTED, SKIPPED }

/** …and why – each has an understandable text in the app. */
enum class LogReason {
    OK, IN_QUEUE, WAITING_NETWORK, NO_SESSION, DAILY_LIMIT,
    NOT_LONG_ENOUGH, TRACK_TOO_SHORT, ALREADY_SCROBBLED, ALREADY_QUEUED,
    SERVER_REJECTED, TOO_OLD, PLAYER_NOT_ALLOWED, NO_METADATA,
}

/** Result of the last send attempt – shown in the queue so nothing waits silently. */
data class ScrobbleStatus(
    val lastSubmitMs: Long = 0,
    val lastError: String? = null,
    val needsSession: Boolean = false,
    val lastAttemptMs: Long = 0,
    val lastOutcome: SubmitOutcome? = null,
    val lastAccepted: Int = 0,
)

/**
 * Own scrobbles: an offline queue in Room (survives restarts and dead zones) that is sent to
 * Last.fm in batches of 50 as soon as there is network.
 */
class ScrobbleRepository(
    private val settings: SettingsRepository,
    private val client: LastFmClient,
    db: AppDatabase,
    private val errorText: (Throwable) -> String = { it.message ?: it.javaClass.simpleName },
    /** (username, api key, api secret, session key) – overridable for tests. */
    private val sessionProvider: (suspend () -> Session?)? = null,
    /** (artist, album, track) sent → as Last.fm corrected it; the player cover follows. */
    private val onCorrected: (Triple<String, String, String>, Triple<String, String, String>) -> Unit = { _, _ -> },
) {
    data class Session(val username: String, val apiKey: String, val secret: String, val sessionKey: String)

    private val queueDao = db.queueDao()
    private val scrobbleDao = db.scrobbleDao()
    private val logDao = db.scrobbleLogDao()
    private val lengthDao = db.trackLengthDao()

    /** Newest processed plays for the diagnosis page. */
    val log: Flow<List<com.scrobblestats.app.data.local.ScrobbleLogEntry>> = logDao.observe(LOG_SHOWN)

    /** Writes one diagnosis entry; never fails the scrobbling itself. */
    suspend fun log(artist: String, track: String, player: String, status: LogStatus, reason: LogReason, detail: String? = null): Long =
        runCatching {
            val id = logDao.insert(com.scrobblestats.app.data.local.ScrobbleLogEntry(
                at = System.currentTimeMillis(), artist = artist, track = track, player = player,
                status = status.name, reason = reason.name, detail = detail,
            ))
            if (id % 50 == 0L) logDao.trimTo(LOG_MAX)
            id
        }.getOrDefault(-1L)

    /** The queued entry of this track becomes sent / rejected / duplicate. */
    private suspend fun resolveLog(artist: String, track: String, status: LogStatus, reason: LogReason, detail: String? = null) {
        runCatching {
            val e = logDao.latest(artist, track, LogStatus.QUEUED.name)
            if (e != null) logDao.update(e.id, status.name, reason.name, detail)
            else log(artist, track, "", status, reason, detail)
        }
    }

    /** Still waiting: say why (no network, no session, daily limit). */
    private suspend fun markWaiting(items: List<QueuedScrobble>, reason: LogReason, detail: String?) {
        items.forEach { q ->
            runCatching { logDao.latest(q.artist, q.track, LogStatus.QUEUED.name)?.let { logDao.update(it.id, LogStatus.QUEUED.name, reason.name, detail) } }
        }
    }

    suspend fun clearLog() = logDao.clear()

    /** Remembers the length the player reported – for listening time and sessions (1.5). */
    private suspend fun rememberLength(meta: TrackMeta) {
        val sec = (meta.durationMs / 1000).toInt()
        if (sec in 31..3600) runCatching {
            lengthDao.put(com.scrobblestats.app.data.local.TrackLengthEntity(meta.artist.trim().lowercase(), meta.track.trim().lowercase(), sec, "player", System.currentTimeMillis()))
        }
    }
    private val lock = Mutex()

    val queue: Flow<List<QueuedScrobble>> = queueDao.observeAll()
    val pendingCount: Flow<Int> = queueDao.observePendingCount()

    private val _status = MutableStateFlow(ScrobbleStatus())
    val status: StateFlow<ScrobbleStatus> = _status.asStateFlow()

    private suspend fun session(): Session? {
        sessionProvider?.let { return it() }
        val creds = settings.currentCredentials() ?: return null
        val secret = settings.apiSecret()?.takeIf { it.isNotBlank() } ?: return null
        val sk = settings.sessionKey()?.takeIf { it.isNotBlank() } ?: return null
        return Session(creds.username, creds.apiKey, secret, sk)
    }

    suspend fun hasSession(): Boolean = session() != null

    /**
     * Adds a finished play to the queue. Returns false for a duplicate: the same track around the
     * same time is already queued or already in the history (e.g. the player scrobbles itself).
     */
    suspend fun enqueue(meta: TrackMeta, startedAtSec: Long, player: String): Boolean = lock.withLock {
        rememberLength(meta)
        val window = duplicateWindowSec(meta.durationMs / 1000)
        if (queueDao.countSimilar(meta.artist, meta.track, startedAtSec - 60, startedAtSec + 60) > 0) {
            log(meta.artist, meta.track, player, LogStatus.DUPLICATE, LogReason.ALREADY_QUEUED); return false
        }
        if (scrobbleDao.countSimilar(meta.artist, meta.track, startedAtSec - window, startedAtSec + window) > 0) {
            log(meta.artist, meta.track, player, LogStatus.DUPLICATE, LogReason.ALREADY_SCROBBLED); return false
        }
        log(meta.artist, meta.track, player, LogStatus.QUEUED, LogReason.IN_QUEUE)
        queueDao.insert(
            QueuedScrobble(
                uts = startedAtSec, artist = meta.artist, track = meta.track, album = meta.album,
                albumArtist = meta.albumArtist, durationSec = (meta.durationMs / 1000).toInt(), player = player,
            )
        )
        queueDao.trimTo(MAX_QUEUE)
        true
    }

    /** "Now playing" is best effort: failures are ignored, nothing is queued. */
    suspend fun nowPlaying(meta: TrackMeta) {
        val (_, key, secret, sk) = session() ?: run { ErrorLog.info("scrobble", "no Last.fm session – now playing not sent"); return }
        runCatching { client.updateNowPlaying(key, secret, sk, meta.artist, meta.track, meta.album, (meta.durationMs / 1000).toInt()) }
            .onSuccess { ErrorLog.info("scrobble", "now playing: ${meta.artist} – ${meta.track}") }
            .onFailure { ErrorLog.log("scrobble", "now playing failed: ${it.message}") }
    }

    suspend fun love(artist: String, track: String, love: Boolean) {
        val (_, key, secret, sk) = session() ?: throw LastFmException(9, "No session")
        client.love(key, secret, sk, artist, track, love)
    }

    suspend fun update(item: QueuedScrobble) = queueDao.update(item.copy(status = QueuedScrobble.STATUS_PENDING, lastError = null, attempts = 0))

    suspend fun delete(ids: List<Long>) = queueDao.delete(ids)

    suspend fun clear() = queueDao.clear()

    /** Sends everything that is pending. Called by [ScrobbleWorker]. */
    suspend fun submitPending(nowSec: Long = System.currentTimeMillis() / 1000): SubmitOutcome = lock.withLock {
        val (username, key, secret, sk) = session() ?: run {
            if (queueDao.pending(1).isNotEmpty()) ErrorLog.info("scrobble", "no Last.fm session – queue waits")
            markWaiting(queueDao.pending(BATCH), LogReason.NO_SESSION, null)
            _status.value = _status.value.copy(needsSession = true, lastAttemptMs = System.currentTimeMillis(), lastOutcome = SubmitOutcome.NO_SESSION)
            return SubmitOutcome.NO_SESSION
        }
        var acceptedTotal = 0
        val attempt = System.currentTimeMillis()
        try {
            while (true) {
                val batch = queueDao.pending(BATCH)
                if (batch.isEmpty()) break
                // Last.fm refuses scrobbles older than ~14 days – keep them visible, but don't send.
                val (old, fresh) = batch.partition { ScrobbleRules.isTooOld(it.uts, nowSec) }
                old.forEach {
                    queueDao.update(it.copy(status = QueuedScrobble.STATUS_REJECTED, lastError = TOO_OLD))
                    resolveLog(it.artist, it.track, LogStatus.REJECTED, LogReason.TOO_OLD)
                }
                if (fresh.isEmpty()) continue
                // The player may scrobble by itself, or an earlier answer got lost: compare with Last.fm first.
                val remote = runCatching {
                    client.recentTracks(key, username, limit = 200, from = fresh.minOf { it.uts } - 900, to = nowSec + 60).tracks
                }.getOrNull()
                val (dupes, send) = fresh.partition { q -> remote != null && isDuplicate(q, remote) }
                if (dupes.isNotEmpty()) {
                    queueDao.delete(dupes.map { it.id })
                    dupes.forEach { resolveLog(it.artist, it.track, LogStatus.DUPLICATE, LogReason.ALREADY_SCROBBLED) }
                    ErrorLog.log("scrobble", "${dupes.size} duplicate(s) skipped – already on Last.fm")
                }
                if (send.isEmpty()) continue
                val results = client.scrobble(key, secret, sk, send.map {
                    ScrobbleRequest(it.artist, it.track, it.uts, it.album, it.albumArtist, it.durationSec)
                })
                val accepted = ArrayList<ScrobbleEntity>()
                send.zip(results).forEach { (q, r) ->
                    when {
                        r.accepted -> {
                            val artist = r.artist ?: q.artist
                            val album = r.album ?: q.album
                            // cover of the same album from the history; the next sync adds Last.fm's own
                            val cover = if (album.isNotBlank()) runCatching { scrobbleDao.albumImage(artist, album) }.getOrNull() else null
                            accepted += ScrobbleEntity(uts = q.uts, artist = artist, album = album, track = r.track ?: q.track, imageUrl = cover)
                            queueDao.delete(listOf(q.id))
                            val corrected = Triple(artist, album, r.track ?: q.track)
                            if (corrected != Triple(q.artist, q.album, q.track)) runCatching { onCorrected(Triple(q.artist, q.album, q.track), corrected) }
                            resolveLog(q.artist, q.track, LogStatus.SENT, LogReason.OK,
                                (r.track ?: q.track).takeIf { artist != q.artist || it != q.track }?.let { "→ $artist – $it" })
                        }
                        r.ignoredCode == 5 -> { // daily limit reached: try again later
                            markWaiting(listOf(q), LogReason.DAILY_LIMIT, r.ignoredMessage)
                            _status.value = _status.value.copy(lastError = r.ignoredMessage, lastAttemptMs = attempt, lastOutcome = SubmitOutcome.RETRY, needsSession = false)
                            if (accepted.isNotEmpty()) scrobbleDao.insertAll(accepted)
                            return SubmitOutcome.RETRY
                        }
                        else -> {
                            queueDao.update(q.copy(status = QueuedScrobble.STATUS_REJECTED, attempts = q.attempts + 1, lastError = r.ignoredMessage ?: "Ignored (${r.ignoredCode})"))
                            resolveLog(q.artist, q.track, LogStatus.REJECTED, LogReason.SERVER_REJECTED, r.ignoredMessage ?: "code ${r.ignoredCode}")
                        }
                    }
                }
                if (accepted.isNotEmpty()) scrobbleDao.insertAll(accepted)
                acceptedTotal += accepted.size
                ErrorLog.info("scrobble", "sent ${send.size}: ${accepted.size} accepted" +
                    send.zip(results).filter { !it.second.accepted }.joinToString("") { (q, r) -> "; refused ${q.artist} – ${q.track} (${r.ignoredMessage ?: r.ignoredCode})" })
            }
            _status.value = ScrobbleStatus(lastSubmitMs = System.currentTimeMillis(), lastAttemptMs = attempt, lastOutcome = SubmitOutcome.DONE, lastAccepted = acceptedTotal)
            return SubmitOutcome.DONE
        } catch (e: LastFmException) {
            ErrorLog.log("scrobble", "submit failed (${e.code})", e)
            markWaiting(queueDao.pending(BATCH), if (e.code == 9 || e.code == 4) LogReason.NO_SESSION else LogReason.IN_QUEUE, errorText(e))
            _status.value = _status.value.copy(
                lastError = errorText(e), needsSession = e.code == 9 || e.code == 4, lastAttemptMs = attempt,
                lastOutcome = if (e.code == 9 || e.code == 4) SubmitOutcome.NO_SESSION else SubmitOutcome.RETRY,
            )
            return if (e.code == 9 || e.code == 4) SubmitOutcome.NO_SESSION else SubmitOutcome.RETRY
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLog.log("scrobble", "submit failed", e)
            markWaiting(queueDao.pending(BATCH), if (e is java.io.IOException) LogReason.WAITING_NETWORK else LogReason.IN_QUEUE, errorText(e))
            _status.value = _status.value.copy(lastError = errorText(e), lastAttemptMs = attempt, lastOutcome = SubmitOutcome.RETRY, needsSession = false)
            return SubmitOutcome.RETRY
        }
    }

    /** Housekeeping: cap the queue, drop refused entries after 30 days. */
    suspend fun cleanUp() {
        queueDao.trimTo(MAX_QUEUE)
        queueDao.deleteRejectedBefore(System.currentTimeMillis() - 30L * 86_400_000)
    }

    suspend fun pendingNow(): List<QueuedScrobble> = queueDao.pending(MAX_QUEUE)

    companion object {
        const val LOG_SHOWN = 300
        const val LOG_MAX = 500
        const val BATCH = 50
        const val MAX_QUEUE = 1000
        const val TOO_OLD = "too_old"

        /**
         * Same track within ± half its length (at least 90 s) counts as the same play – close enough
         * for a player that scrobbles by itself, far enough apart for "repeat one".
         */
        fun duplicateWindowSec(durationSec: Long): Long = maxOf(90L, durationSec / 2)

        fun isDuplicate(q: QueuedScrobble, remote: List<RecentTrack>): Boolean {
            val w = duplicateWindowSec(q.durationSec.toLong())
            return remote.any { r ->
                r.uts != null && kotlin.math.abs(r.uts - q.uts) <= w &&
                    r.artist.equals(q.artist, true) && r.track.equals(q.track, true)
            }
        }
    }
}

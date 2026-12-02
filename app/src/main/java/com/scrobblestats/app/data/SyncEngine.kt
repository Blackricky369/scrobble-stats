package com.scrobblestats.app.data

import com.scrobblestats.app.ErrorLog
import com.scrobblestats.app.data.local.ScrobbleDao
import com.scrobblestats.app.data.local.ScrobbleDedup
import com.scrobblestats.app.data.local.ScrobbleEntity
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.data.remote.LastFmException
import com.scrobblestats.app.data.remote.RecentPage
import com.scrobblestats.app.domain.Credentials
import com.scrobblestats.app.domain.SyncPhase
import com.scrobblestats.app.domain.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Mirrors the user's complete scrobble history into the local Room database.
 *
 *  1. Forward sync: everything newer than the last sync (with 3 days overlap so late
 *     submitted offline scrobbles are caught; duplicates are ignored by a unique index).
 *  2. Backfill: walks backwards in time with `to=<oldest known>` until the very first
 *     scrobble is reached. Every page persists its progress, so the sync can be
 *     interrupted at any time (app closed, WorkManager time limit) and resumes later.
 */
/** Splits [registeredUts .. upper] into equal slices; the oldest slice also covers anything before registration. */
internal fun planWindows(registeredUts: Long, upper: Long, count: Int = SyncEngine.WINDOWS): List<SyncEngine.Window> {
    val lower = registeredUts.takeIf { it in 1 until upper } ?: (upper - 20L * 365 * 86_400).coerceAtLeast(1)
    val n = if (upper - lower < 2 * 86_400) 1 else count
    val step = (upper - lower) / n
    return (0 until n).map { i ->
        val from = if (i == 0) 0L else lower + i * step
        val top = if (i == n - 1) upper else lower + (i + 1) * step - 1
        SyncEngine.Window(from = from, upper = top, cursor = top)
    }
}

/**
 * The history is complete from the newest data down to the returned point: walk the slices
 * from newest to oldest; a finished slice extends the range to its start, an unfinished one
 * only down to just above its cursor (that second may be partly loaded).
 */
internal fun completeFrom(windows: List<SyncEngine.Window>): Long {
    var complete = Long.MAX_VALUE
    for (w in windows.sortedByDescending { it.upper }) {
        complete = if (w.done) w.from else return w.cursor + 1
    }
    return complete.coerceAtLeast(0)
}

class SyncEngine(
    private val settings: SettingsRepository,
    private val client: LastFmClient,
    private val dao: ScrobbleDao,
    private val credentials: suspend () -> Credentials? = { settings.currentCredentials() },
    private val errorText: (Throwable) -> String = { it.message ?: it.javaClass.simpleName },
    /** Called after every successful sync (e.g. to refresh the home screen widget). */
    private val onSynced: suspend () -> Unit = {},
) {
    companion object {
        const val WINDOWS = 8
        const val PARALLEL = 4
    }

    private val mutex = Mutex()
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    suspend fun refreshStatus() {
        val m = settings.currentMarkers()
        _status.update { it.copy(localCount = dao.count(), fullHistory = m.fullHistory, lastSyncMs = m.lastSyncMs, syncedFromUts = syncedFrom(m)) }
    }

    /** Oldest point of the gap-free local history. */
    private suspend fun syncedFrom(m: SyncMarkers): Long? = if (m.fullHistory) dao.oldestUts() else m.oldestUts.takeIf { it > 0 }

    /** @return true when the sync finished without errors. */
    suspend fun sync(): Boolean {
        if (mutex.isLocked) return true // another sync is already running
        return mutex.withLock { runSync() }
    }

    private suspend fun runSync(): Boolean {
        val creds = credentials() ?: return false
        var markers = settings.currentMarkers()
        _status.update { it.copy(running = true, phase = SyncPhase.CONNECTING, page = 0, error = null, fullHistory = markers.fullHistory) }
        try {
            val now = System.currentTimeMillis() / 1000
            val profile = runCatching { client.userInfo(creds.apiKey, creds.username) }.getOrNull()
            val remoteTotal = profile?.playcount ?: 0L
            _status.update { it.copy(remoteTotal = remoteTotal, localCount = dao.count()) }

            if (dao.count() == 0L && markers.newestUts == 0L) {
                settings.updateMarkers(newest = now, oldest = 0L, full = false)
                markers = settings.currentMarkers()
            } else if (markers.newestUts > 0L) {
                // ---- 1. forward sync
                var from = (markers.newestUts - 3 * 86_400L).coerceAtLeast(0L)
                // once: earlier versions stored own scrobbles without cover – load the last 14 days again
                if (!settings.imagesRepaired()) {
                    dao.oldestWithoutImage(now - 14 * 86_400L)?.let { from = minOf(from, it) }
                }
                var page = 1
                while (true) {
                    _status.update { it.copy(phase = SyncPhase.NEW_SCROBBLES, page = page) }
                    val p = fetch { client.recentTracks(creds.apiKey, creds.username, page = page, from = from, to = now) }
                    store(p)
                    if (page >= p.totalPages || p.tracks.isEmpty()) break
                    page++
                }
                settings.updateMarkers(newest = now)
                settings.setImagesRepaired()
                runCatching { dao.fillImagesFromAlbums(now - 60 * 86_400L) }
            }

            // ---- 2. backfill the complete history (parallel time windows)
            if (!markers.fullHistory) {
                _status.update { it.copy(phase = SyncPhase.HISTORY) }
                backfill(creds, profile?.registeredUts ?: 0L, now)
            }
            settings.updateMarkers(lastSyncMs = System.currentTimeMillis())
            val m = settings.currentMarkers()
            _status.update {
                it.copy(running = false, phase = SyncPhase.IDLE, localCount = dao.count(), fullHistory = m.fullHistory, lastSyncMs = m.lastSyncMs, syncedFromUts = syncedFrom(m))
            }
            runCatching { onSynced() }
            return true
        } catch (c: CancellationException) {
            _status.update { it.copy(running = false, phase = SyncPhase.IDLE) }
            throw c
        } catch (e: Exception) {
            _status.update { it.copy(running = false, phase = SyncPhase.IDLE, error = errorText(e), localCount = dao.count()) }
            return false
        }
    }

    private suspend fun store(page: RecentPage) {
        val entities = page.tracks.filter { !it.nowPlaying && it.uts != null }.map {
            ScrobbleEntity(uts = it.uts!!, artist = it.artist, album = it.album, track = it.track, imageUrl = it.imageUrl)
        }
        if (entities.isNotEmpty()) {
            dao.insertAll(entities)
            // Own scrobbles may be stored in the player's spelling ("MAPHRA" vs. Last.fm's "Maphra"):
            // keep one row per play in Last.fm's spelling, and add the cover if the stored copy has none.
            runCatching {
                val plan = ScrobbleDedup.reconcile(entities, entities.map { it.uts }.distinct().chunked(500).flatMap { dao.atTimes(it) })
                if (!plan.isEmpty) {
                    if (plan.deleteIds.isNotEmpty()) dao.deleteIds(plan.deleteIds)
                    plan.rewrites.forEach { dao.rewrite(it.id, it.artist, it.album, it.track, it.imageUrl) }
                }
            }.onFailure { ErrorLog.log("sync", "reconcile failed", it) }
        }
        _status.update { it.copy(localCount = dao.count()) }
    }

    /** Retries transient failures (rate limit, 5xx, network) with exponential backoff. */
    private suspend fun <T> fetch(block: suspend () -> T): T {
        var wait = 1_500L
        repeat(4) { attempt ->
            try {
                return block() // spacing between requests: LastFmClient's rate limiter
            } catch (c: CancellationException) {
                throw c
            } catch (e: LastFmException) {
                if (e.code in setOf(6, 10, 26, 4, 13) || attempt == 3) throw e
            } catch (e: Exception) {
                if (attempt == 3) throw e
            }
            delay(wait); wait *= 2
        }
        return block()
    }

    // ------------------------------------------------------------------ parallel backfill

    /** One time slice of the history, downloaded from [cursor] backwards to [from]. */
    data class Window(val from: Long, val upper: Long, val cursor: Long, val done: Boolean = false)

    private val planLock = Mutex()

    /**
     * Splits the not yet loaded history into [WINDOWS] time slices and downloads up to
     * [PARALLEL] of them at the same time, newest first. Every page updates the persisted
     * plan, so an interrupted sync resumes exactly where each slice stopped.
     */
    private suspend fun backfill(creds: Credentials, registeredUts: Long, now: Long) = kotlinx.coroutines.coroutineScope {
        val windows = (loadPlan() ?: newPlan(registeredUts, now)).toMutableList()
        savePlan(windows)
        val next = java.util.concurrent.atomic.AtomicInteger(0)
        val order = windows.indices.sortedByDescending { windows[it].upper } // newest slices first
        List(PARALLEL) {
            launch {
                while (true) {
                    val idx = order.getOrNull(next.getAndIncrement()) ?: break
                    loadWindow(creds, windows, idx)
                }
            }
        }.forEach { it.join() }
        settings.updateMarkers(full = true, oldest = dao.oldestUts() ?: 0L)
        settings.saveBackfillPlan(null)
    }

    /**
     * Last.fm treats `from` as inclusive and `to` as exclusive. We therefore ask for
     * `to = cursor + 1` (cursor itself included) and only move the cursor down to the oldest
     * second seen; that second is fetched again on the next request, so scrobbles sharing a
     * timestamp are never cut off at a page border (duplicates are ignored by the database).
     * A single second with more than 200 scrobbles is paged through with `page`.
     */
    private suspend fun loadWindow(creds: Credentials, windows: MutableList<Window>, idx: Int) {
        var page = 1
        while (true) {
            val w = planLock.withLock { windows[idx] }
            if (w.done) return
            val p = fetch {
                client.recentTracks(creds.apiKey, creds.username, page = page, from = w.from.takeIf { it > 0 }, to = w.cursor + 1)
            }
            val items = p.tracks.filter { !it.nowPlaying && it.uts != null && it.uts in w.from..w.cursor }
            if (items.isNotEmpty()) store(p.copy(tracks = items))
            val minTs = items.minOfOrNull { it.uts!! }
            val done = items.isEmpty() || page >= p.totalPages
            val cursor = minTs ?: w.cursor
            page = if (!done && cursor == w.cursor) page + 1 else 1
            planLock.withLock {
                windows[idx] = w.copy(cursor = cursor, done = done)
                savePlan(windows)
            }
        }
    }

    private suspend fun loadPlan(): List<Window>? = settings.backfillPlan()?.let { decodePlan(it) }?.takeIf { it.isNotEmpty() }

    /** Everything newer than the legacy cursor (or the sync anchor) is already loaded. */
    private suspend fun newPlan(registeredUts: Long, now: Long): List<Window> {
        val m = settings.currentMarkers()
        val upper = m.oldestUts.takeIf { it > 0 } ?: m.newestUts.takeIf { it > 0 } ?: now
        return planWindows(registeredUts, upper)
    }

    /** Persists the plan and the point down to which the history is complete (for the statistics). */
    private suspend fun savePlan(windows: List<Window>) {
        settings.saveBackfillPlan(encodePlan(windows))
        settings.updateMarkers(oldest = completeFrom(windows))
    }

    suspend fun wipe() {
        dao.clear()
        settings.resetSync()
        _status.value = SyncStatus()
    }
}

internal fun encodePlan(windows: List<SyncEngine.Window>): String =
    kotlinx.serialization.json.JsonArray(windows.map { w ->
        kotlinx.serialization.json.JsonObject(mapOf(
            "from" to kotlinx.serialization.json.JsonPrimitive(w.from),
            "upper" to kotlinx.serialization.json.JsonPrimitive(w.upper),
            "cursor" to kotlinx.serialization.json.JsonPrimitive(w.cursor),
            "done" to kotlinx.serialization.json.JsonPrimitive(w.done),
        ))
    }).toString()

internal fun decodePlan(json: String): List<SyncEngine.Window>? = runCatching {
    (kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonArray).map { el ->
        val o = el as kotlinx.serialization.json.JsonObject
        fun l(k: String) = (o.getValue(k) as kotlinx.serialization.json.JsonPrimitive).content.toLong()
        SyncEngine.Window(l("from"), l("upper"), l("cursor"), (o.getValue("done") as kotlinx.serialization.json.JsonPrimitive).content.toBoolean())
    }
}.getOrNull()

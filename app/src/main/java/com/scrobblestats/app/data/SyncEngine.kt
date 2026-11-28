package com.scrobblestats.app.data

import com.scrobblestats.app.data.local.ScrobbleDao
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
class SyncEngine(
    private val settings: SettingsRepository,
    private val client: LastFmClient,
    private val dao: ScrobbleDao,
    private val credentials: suspend () -> Credentials? = { settings.currentCredentials() },
    private val errorText: (Throwable) -> String = { it.message ?: it.javaClass.simpleName },
    /** Called after every successful sync (e.g. to refresh the home screen widget). */
    private val onSynced: suspend () -> Unit = {},
) {
    private val mutex = Mutex()
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    suspend fun refreshStatus() {
        val m = settings.currentMarkers()
        _status.update { it.copy(localCount = dao.count(), fullHistory = m.fullHistory, lastSyncMs = m.lastSyncMs) }
    }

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
            val remoteTotal = runCatching { client.userInfo(creds.apiKey, creds.username).playcount }.getOrDefault(0L)
            _status.update { it.copy(remoteTotal = remoteTotal, localCount = dao.count()) }

            if (dao.count() == 0L && markers.newestUts == 0L) {
                settings.updateMarkers(newest = now, oldest = 0L, full = false)
                markers = settings.currentMarkers()
            } else if (markers.newestUts > 0L) {
                // ---- 1. forward sync
                val from = (markers.newestUts - 3 * 86_400L).coerceAtLeast(0L)
                var page = 1
                while (true) {
                    _status.update { it.copy(phase = SyncPhase.NEW_SCROBBLES, page = page) }
                    val p = fetch { client.recentTracks(creds.apiKey, creds.username, page = page, from = from, to = now) }
                    store(p)
                    if (page >= p.totalPages || p.tracks.isEmpty()) break
                    page++
                    delay(220)
                }
                settings.updateMarkers(newest = now)
            }

            // ---- 2. backfill the complete history
            if (!markers.fullHistory) {
                var cursor = markers.oldestUts.takeIf { it > 0 } ?: (dao.oldestUts() ?: now)
                while (true) {
                    _status.update { it.copy(phase = SyncPhase.HISTORY) }
                    val p = fetch { client.recentTracks(creds.apiKey, creds.username, page = 1, to = cursor) }
                    val items = p.tracks.filter { !it.nowPlaying && it.uts != null }
                    if (items.isEmpty()) {
                        settings.updateMarkers(full = true)
                        break
                    }
                    store(p)
                    val minTs = items.minOf { it.uts!! }
                    cursor = if (minTs < cursor) minTs else cursor - 1
                    val done = p.total <= items.size
                    settings.updateMarkers(oldest = cursor, full = done)
                    if (done) break
                    delay(220)
                }
            }
            settings.updateMarkers(lastSyncMs = System.currentTimeMillis())
            val m = settings.currentMarkers()
            _status.update {
                it.copy(running = false, phase = SyncPhase.IDLE, localCount = dao.count(), fullHistory = m.fullHistory, lastSyncMs = m.lastSyncMs)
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
        if (entities.isNotEmpty()) dao.insertAll(entities)
        _status.update { it.copy(localCount = dao.count()) }
    }

    /** Retries transient failures (rate limit, 5xx, network) with exponential backoff. */
    private suspend fun <T> fetch(block: suspend () -> T): T {
        var wait = 1_500L
        repeat(4) { attempt ->
            try {
                return block()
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

    suspend fun wipe() {
        dao.clear()
        settings.resetSync()
        _status.value = SyncStatus()
    }
}

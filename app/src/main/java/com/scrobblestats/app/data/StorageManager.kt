package com.scrobblestats.app.data

import android.content.Context
import coil3.SingletonImageLoader
import com.scrobblestats.app.ErrorLog
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.scrobble.ScrobbleRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File

data class StorageInfo(
    val databaseBytes: Long,
    val scrobbles: Long,
    val queue: Int,
    val infoEntries: Int,
    val infoBytes: Long,
    val imageCacheBytes: Long,
    val httpCacheBytes: Long,
    val logBytes: Long,
) {
    val cacheBytes: Long get() = infoBytes + imageCacheBytes + httpCacheBytes
}

/** Storage overview and clean-up. The scrobble history itself is never touched here. */
class StorageManager(
    private val context: Context,
    private val db: AppDatabase,
    private val trackInfo: TrackInfoRepository,
    private val scrobbles: ScrobbleRepository,
    private val okHttp: OkHttpClient,
) {
    suspend fun info(): StorageInfo = withContext(Dispatchers.IO) {
        val dbFile = context.getDatabasePath("scrobbles.db")
        val dbBytes = listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).sumOf { if (it.exists()) it.length() else 0L }
        val (entries, bytes) = trackInfo.stats()
        StorageInfo(
            databaseBytes = dbBytes,
            scrobbles = db.scrobbleDao().count(),
            queue = db.queueDao().count(),
            infoEntries = entries,
            infoBytes = bytes,
            imageCacheBytes = dirSize(File(context.cacheDir, "covers")),
            httpCacheBytes = runCatching { okHttp.cache?.size() ?: 0L }.getOrDefault(0L),
            logBytes = ErrorLog.sizeBytes(),
        )
    }

    /** Daily housekeeping: outdated song infos, capped queue, leftover preview files. */
    suspend fun cleanUp() = withContext(Dispatchers.IO) {
        runCatching { trackInfo.cleanUp() }
        runCatching { scrobbles.cleanUp() }
        runCatching { com.scrobblestats.app.data.PlayerArtStore(File(context.filesDir, "player_art")).cleanUp() }
    }

    /** "Clear cache": images, HTTP responses, song infos and genre tags – the history stays. */
    suspend fun clearCaches() = withContext(Dispatchers.IO) {
        runCatching { okHttp.cache?.evictAll() }
        runCatching {
            val loader = SingletonImageLoader.get(context)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        runCatching { trackInfo.clear() }
        runCatching { db.tagDao().clearTags(); db.tagDao().clearFetchLog() }
        context.cacheDir.listFiles { f -> f.name.startsWith("preview") }?.forEach { it.delete() }
    }

    private fun dirSize(dir: File): Long = if (!dir.exists()) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

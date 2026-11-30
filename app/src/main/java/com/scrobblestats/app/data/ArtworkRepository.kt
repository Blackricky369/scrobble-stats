package com.scrobblestats.app.data

import com.scrobblestats.app.data.local.InfoCacheDao
import com.scrobblestats.app.data.local.InfoCacheEntity
import com.scrobblestats.app.data.remote.DeezerClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Pictures Last.fm does not deliver: artist pictures (Last.fm only returns a placeholder since
 * 2019) and covers of scrobbles stored without one. Looked up on Deezer once, then cached in
 * Room (works offline) and in memory (no flicker while scrolling). "" = Deezer has none.
 */
class ArtworkRepository(
    private val cache: InfoCacheDao,
    private val deezer: DeezerClient,
    private val enabled: suspend () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val memory = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > MEMORY_MAX
    }
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** Instant answer from memory (for the first frame); null = unknown or none. */
    fun cached(key: ArtKey): String? = synchronized(memory) { memory[key.id] }?.ifEmpty { null }

    suspend fun resolve(key: ArtKey): String? {
        if (!enabled()) return null // checked first: nothing from Deezer once the setting is off
        synchronized(memory) { memory[key.id] }?.let { return it.ifEmpty { null } }
        val lock = locks.getOrPut(key.id) { Mutex() }
        return lock.withLock {
            synchronized(memory) { memory[key.id] }?.let { return@withLock it.ifEmpty { null } }
            val stored = runCatching { cache.get(SOURCE, key.id) }.getOrNull()
            val fresh = stored != null && now() - stored.fetchedAt < if (stored.json.isEmpty()) NOT_FOUND_TTL_MS else FOUND_TTL_MS
            val url = if (fresh) stored.json else lookup(key)?.also { found ->
                runCatching { cache.put(InfoCacheEntity(SOURCE, key.id, found, now())) }
            } ?: stored?.json // network problem: keep an older answer, ask again next time
            if (url != null) synchronized(memory) { memory[key.id] = url }
            locks.remove(key.id)
            url?.ifEmpty { null }
        }
    }

    /** @return the URL, "" when Deezer has none, null on a network error. */
    private suspend fun lookup(key: ArtKey): String? = try {
        when (key) {
            is ArtKey.Artist -> deezer.findArtistPicture(key.name)
            is ArtKey.Album -> deezer.findAlbumCover(key.artist, key.album)
            is ArtKey.Track -> deezer.findTrack(key.artist, key.track)?.coverUrl?.let(::smallCover)
        }.orEmpty()
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
    }

    fun clearMemory() = synchronized(memory) { memory.clear() }

    companion object {
        const val SOURCE = "art"
        private const val MEMORY_MAX = 600
        private const val FOUND_TTL_MS = 90L * 86_400_000
        private const val NOT_FOUND_TTL_MS = 14L * 86_400_000

        /** Lists show 40–84 dp – the 250 px version is plenty. */
        fun smallCover(url: String) = url.replace(Regex("/\\d{3,4}x\\d{3,4}-"), "/250x250-")
    }
}

/** What a picture is looked up for. Keys are case-insensitive. */
sealed interface ArtKey {
    val id: String

    data class Artist(val name: String) : ArtKey {
        override val id get() = "a:" + name.trim().lowercase()
    }

    data class Album(val artist: String, val album: String) : ArtKey {
        override val id get() = "l:" + artist.trim().lowercase() + "\u0000" + album.trim().lowercase()
    }

    data class Track(val artist: String, val track: String) : ArtKey {
        override val id get() = "t:" + artist.trim().lowercase() + "\u0000" + track.trim().lowercase()
    }

    companion object {
        /** Cover for a scrobble without one: by album if known, else by track. */
        fun forScrobble(artist: String, album: String?, track: String): ArtKey =
            if (!album.isNullOrBlank()) Album(artist, album) else Track(artist, track)
    }
}

package com.scrobblestats.app.data

import com.scrobblestats.app.data.local.InfoCacheDao
import com.scrobblestats.app.data.local.InfoCacheEntity
import com.scrobblestats.app.data.remote.DeezerClient
import com.scrobblestats.app.data.remote.ItunesClient
import com.scrobblestats.app.data.remote.MusicBrainzClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Pictures Last.fm does not deliver: artist pictures (Last.fm only returns a placeholder since
 * 2019) and covers of scrobbles stored without one. Looked up once – Deezer first, then the
 * optional sources iTunes and MusicBrainz/Cover Art Archive (covers only) – and cached in Room
 * (works offline) and in memory (no flicker while scrolling). "" = no source has one.
 */
class ArtworkRepository(
    private val cache: InfoCacheDao,
    private val deezer: DeezerClient,
    private val sources: suspend () -> com.scrobblestats.app.data.ArtSources,
    private val itunes: ItunesClient? = null,
    private val musicBrainz: MusicBrainzClient? = null,
    private val now: () -> Long = System::currentTimeMillis,
    /** Covers player apps delivered on this device (live mode) – checked first, works offline. */
    private val playerArt: com.scrobblestats.app.data.PlayerArtStore? = null,
) {
    /** The player's own cover for [key], if live mode saw the track (no network, no setting needed). */
    fun local(key: ArtKey): String? = playerArt?.local(key)

    private val memory = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > MEMORY_MAX
    }
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** Instant answer from memory (for the first frame); null = unknown or none. */
    fun cached(key: ArtKey): String? = synchronized(memory) { memory[key.id] }?.ifEmpty { null }

    suspend fun resolve(key: ArtKey): String? {
        local(key)?.let { return it }
        val src = sources()
        if (!src.any) return null // checked first: nothing is looked up once all sources are off
        synchronized(memory) { memory[key.id] }?.takeIf { usable(it, src) }?.let { return it.ifEmpty { null } }
        val lock = locks.getOrPut(key.id) { Mutex() }
        return lock.withLock {
            synchronized(memory) { memory[key.id] }?.takeIf { usable(it, src) }?.let { return@withLock it.ifEmpty { null } }
            val stored = runCatching { cache.get(SOURCE, key.id) }.getOrNull()?.takeIf { usable(it.json, src) }
            val fresh = stored != null && now() - stored.fetchedAt < if (stored.json.isEmpty()) NOT_FOUND_TTL_MS else FOUND_TTL_MS
            val url = if (fresh) stored.json else lookup(key, src)?.also { found ->
                runCatching { cache.put(InfoCacheEntity(SOURCE, key.id, found, now())) }
            } ?: stored?.json // network problem: keep an older answer, ask again next time
            if (url != null) synchronized(memory) { memory[key.id] = url }
            locks.remove(key.id)
            url?.ifEmpty { null }
        }
    }

    /** @return the URL, "" when no enabled source has one, null when every asked source failed (network). */
    private suspend fun lookup(key: ArtKey, src: com.scrobblestats.app.data.ArtSources): String? {
        val steps = buildList<suspend () -> String?> {
            if (src.deezer) add {
                when (key) {
                    is ArtKey.Artist -> deezer.findArtistPicture(key.name)
                    is ArtKey.Album -> deezer.findAlbumCover(key.artist, key.album)
                    is ArtKey.Track -> deezer.findTrack(key.artist, key.track)?.coverUrl?.let(::smallCover)
                }
            }
            // iTunes and MusicBrainz have covers, but no artist pictures
            if (src.itunes && itunes != null && key !is ArtKey.Artist) add {
                when (key) {
                    is ArtKey.Album -> itunes.findAlbumCover(key.artist, key.album)
                    is ArtKey.Track -> itunes.findTrackCover(key.artist, key.track)
                    else -> null
                }
            }
            if (src.musicBrainz && musicBrainz != null && key !is ArtKey.Artist) add {
                when (key) {
                    is ArtKey.Album -> musicBrainz.findAlbumCover(key.artist, key.album)
                    is ArtKey.Track -> musicBrainz.findTrackCover(key.artist, key.track)
                    else -> null
                }
            }
        }
        var failed = 0
        for (step in steps) {
            try {
                step()?.let { return it }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                failed++
                com.scrobblestats.app.ErrorLog.log("art", "lookup failed: ${e.message}")
            }
        }
        return if (steps.isNotEmpty() && failed == steps.size) null else ""
    }

    fun clearMemory() = synchronized(memory) { memory.clear() }

    /** A source was switched on: ask again for everything that had no picture so far. */
    suspend fun forgetMisses() {
        synchronized(memory) { memory.entries.removeAll { it.value.isEmpty() } }
        runCatching { cache.deleteMisses(SOURCE) }
    }

    companion object {
        const val SOURCE = "art"

        /** Pure – unit tested. A stored picture of a source the user switched off is not used (no contact to it). */
        fun usable(url: String, src: com.scrobblestats.app.data.ArtSources): Boolean {
            if (url.isEmpty()) return true
            val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return true
            fun on(vararg suffixes: String) = suffixes.any { host == it || host.endsWith(".$it") }
            return when {
                on("dzcdn.net", "deezer.com") -> src.deezer
                on("mzstatic.com", "apple.com") -> src.itunes
                on("coverartarchive.org", "archive.org") -> src.musicBrainz
                else -> true
            }
        }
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

    /** [track]: only for the player covers on this device (an album key also finds the track's cover). */
    data class Album(val artist: String, val album: String, val track: String? = null) : ArtKey {
        override val id get() = "l:" + artist.trim().lowercase() + "\u0000" + album.trim().lowercase()
    }

    data class Track(val artist: String, val track: String) : ArtKey {
        override val id get() = "t:" + artist.trim().lowercase() + "\u0000" + track.trim().lowercase()
    }

    companion object {
        /** Cover for a scrobble without one: by album if known, else by track. */
        fun forScrobble(artist: String, album: String?, track: String): ArtKey =
            if (!album.isNullOrBlank()) Album(artist, album, track) else Track(artist, track)
    }
}

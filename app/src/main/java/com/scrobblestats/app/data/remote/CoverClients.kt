package com.scrobblestats.app.data.remote

import com.scrobblestats.app.BuildConfig
import com.scrobblestats.app.data.remote.DeezerClient.Companion.normalize
import com.scrobblestats.app.data.remote.LastFmClient.Companion.list
import com.scrobblestats.app.data.remote.LastFmClient.Companion.obj
import com.scrobblestats.app.data.remote.LastFmClient.Companion.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

private suspend fun OkHttpClient.getJson(url: okhttp3.HttpUrl, limiter: RateLimiter, userAgent: String? = null): JsonObject? {
    limiter.acquire()
    val body = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).apply { if (userAgent != null) header("User-Agent", userAgent) }.build()
        newCall(req).execute().use { res ->
            if (res.code == 404) return@withContext null
            if (!res.isSuccessful) throw IOException("HTTP ${res.code} from ${url.host}")
            res.body.string()
        }
    } ?: return null
    return lenient.parseToJsonElement(body) as? JsonObject
}

/**
 * Apple's public iTunes search (no account, no key) – covers for songs and albums Deezer does not
 * know. Apple allows about 20 requests per minute.
 */
class ItunesClient(
    private val okHttp: OkHttpClient,
    private val baseUrl: String = "https://itunes.apple.com/",
    private val limiter: RateLimiter = RateLimiter(MIN_INTERVAL_MS),
) {
    suspend fun findAlbumCover(artist: String, album: String): String? {
        val o = okHttp.getJson(search("$artist $album", "album"), limiter) ?: return null
        val hits = o.list("results").mapNotNull { it as? JsonObject }
            .map { Triple(it.str("artistName").orEmpty(), it.str("collectionName").orEmpty(), it.str("artworkUrl100")) }
        return pickAlbum(hits, artist, album)?.let(::bigger)
    }

    suspend fun findTrackCover(artist: String, track: String): String? {
        val o = okHttp.getJson(search("$artist $track", "song"), limiter) ?: return null
        val hits = o.list("results").mapNotNull { it as? JsonObject }
            .map { Triple(it.str("artistName").orEmpty(), it.str("trackName").orEmpty(), it.str("artworkUrl100")) }
        return pickTrack(hits, artist, track)?.let(::bigger)
    }

    private fun search(term: String, entity: String) = (baseUrl + "search").toHttpUrl().newBuilder()
        .addQueryParameter("term", term).addQueryParameter("entity", entity)
        .addQueryParameter("limit", "15").addQueryParameter("media", "music").build()

    companion object {
        const val MIN_INTERVAL_MS = 3_000L

        /** Pure – unit tested. 100 px thumbnails exist in any size: ask for 300 px. */
        fun bigger(url: String) = url.replace(Regex("/\\d{2,4}x\\d{2,4}(bb)?\\."), "/300x300bb.")

        private fun artistOk(cand: String, artist: String): Boolean {
            val a = normalize(artist); val c = normalize(cand)
            return a.isNotEmpty() && (c == a || c.split(" & ", ", ").any { it == a } || c.startsWith("$a "))
        }

        /** Pure – unit tested. (artist, album, art) – artist and normalised title must match. */
        fun pickAlbum(hits: List<Triple<String, String, String?>>, artist: String, album: String): String? {
            val t = normalize(album)
            val ok = hits.filter { artistOk(it.first, artist) && !it.third.isNullOrBlank() }
            return (ok.firstOrNull { it.second.trim().equals(album.trim(), true) }
                ?: ok.firstOrNull { normalize(it.second) == t }
                ?: ok.firstOrNull { normalize(it.second).removeSuffix(" single").removeSuffix(" ep").trim() == t })?.third
        }

        /** Pure – unit tested. (artist, track, art). */
        fun pickTrack(hits: List<Triple<String, String, String?>>, artist: String, track: String): String? {
            val t = normalize(track)
            val ok = hits.filter { artistOk(it.first, artist) && !it.third.isNullOrBlank() }
            return (ok.firstOrNull { it.second.trim().equals(track.trim(), true) } ?: ok.firstOrNull { normalize(it.second) == t })?.third
        }
    }
}

/**
 * MusicBrainz (open music database) + Cover Art Archive: covers for releases MusicBrainz knows.
 * MusicBrainz allows one request per second and asks for a meaningful User-Agent.
 */
class MusicBrainzClient(
    private val okHttp: OkHttpClient,
    private val mbUrl: String = "https://musicbrainz.org/ws/2/",
    private val caaUrl: String = "https://coverartarchive.org/",
    private val limiter: RateLimiter = RateLimiter(MIN_INTERVAL_MS),
    private val caaLimiter: RateLimiter = RateLimiter(300),
) {
    private val userAgent = "ScrobbleStats/${BuildConfig.VERSION_NAME} ( https://github.com/Blackricky369/scrobble-stats )"

    suspend fun findAlbumCover(artist: String, album: String): String? {
        val url = (mbUrl + "release-group").toHttpUrl().newBuilder()
            .addQueryParameter("query", "releasegroup:\"${album.q()}\" AND artist:\"${artist.q()}\"")
            .addQueryParameter("limit", "10").addQueryParameter("fmt", "json").build()
        val o = okHttp.getJson(url, limiter, userAgent) ?: return null
        val groups = o.list("release-groups").mapNotNull { it as? JsonObject }.map { g ->
            Triple(credit(g), g.str("title").orEmpty(), g.str("id"))
        }
        return candidates(groups, artist, album).firstNotNullOfOrNull { front(it) }
    }

    suspend fun findTrackCover(artist: String, track: String): String? {
        val url = (mbUrl + "recording").toHttpUrl().newBuilder()
            .addQueryParameter("query", "recording:\"${track.q()}\" AND artist:\"${artist.q()}\"")
            .addQueryParameter("limit", "10").addQueryParameter("fmt", "json").build()
        val o = okHttp.getJson(url, limiter, userAgent) ?: return null
        val recs = o.list("recordings").mapNotNull { it as? JsonObject }
        val t = normalize(track); val a = normalize(artist)
        val groupIds = recs.filter { normalize(it.str("title").orEmpty()) == t && normalize(credit(it)).let { c -> c == a || c.startsWith("$a ") } }
            .flatMap { r -> r.list("releases").mapNotNull { (it as? JsonObject)?.obj("release-group")?.str("id") } }
            .distinct().take(3)
        return groupIds.firstNotNullOfOrNull { front(it) }
    }

    /** 250 px front cover of a release group, or null when the Cover Art Archive has none. */
    private suspend fun front(groupId: String): String? {
        val o = okHttp.getJson((caaUrl + "release-group/$groupId").toHttpUrl(), caaLimiter, userAgent) ?: return null
        val img = o.list("images").mapNotNull { it as? JsonObject }
            .firstOrNull { (it["front"] as? JsonPrimitive)?.booleanOrNull == true } ?: return null
        val thumb = img.obj("thumbnails")
        return (thumb?.str("250") ?: thumb?.str("small") ?: img.str("image"))?.replace("http://", "https://")
    }

    private fun credit(o: JsonObject): String =
        o.list("artist-credit").mapNotNull { (it as? JsonObject)?.let { c -> c.str("name") ?: c.obj("artist")?.str("name") } }.joinToString(" ")

    private fun String.q() = replace("\\", " ").replace("\"", " ")

    companion object {
        const val MIN_INTERVAL_MS = 1_100L

        /** Pure – unit tested. (artist credit, title, id) of matching release groups, best first. */
        fun candidates(groups: List<Triple<String, String, String?>>, artist: String, album: String): List<String> {
            val a = normalize(artist); val t = normalize(album)
            val ok = groups.filter { it.third != null && normalize(it.first).let { c -> c == a || c.startsWith("$a ") } }
            return (ok.filter { it.second.trim().equals(album.trim(), true) } + ok.filter { normalize(it.second) == t })
                .mapNotNull { it.third }.distinct().take(3)
        }
    }
}

package com.scrobblestats.app.data.remote

import com.scrobblestats.app.data.remote.LastFmClient.Companion.int
import com.scrobblestats.app.data.remote.LastFmClient.Companion.list
import com.scrobblestats.app.data.remote.LastFmClient.Companion.long
import com.scrobblestats.app.data.remote.LastFmClient.Companion.obj
import com.scrobblestats.app.data.remote.LastFmClient.Companion.str
import com.scrobblestats.app.domain.DeezerAlbum
import com.scrobblestats.app.domain.DeezerArtist
import com.scrobblestats.app.domain.DeezerTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.text.Normalizer

class DeezerException(val code: Int, message: String) : Exception(message)

/**
 * Public Deezer API (no account, no key): song, album and artist facts plus the 30 s preview.
 * Deezer allows 50 requests per 5 seconds – the limiter keeps a safe distance.
 */
class DeezerClient(
    private val okHttp: OkHttpClient,
    private val baseUrl: String = "https://api.deezer.com/",
    private val limiter: RateLimiter = RateLimiter(MIN_INTERVAL_MS),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private suspend fun get(path: String, query: Map<String, String> = emptyMap()): JsonObject {
        val url = (baseUrl + path).toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        limiter.acquire()
        val body = withContext(Dispatchers.IO) {
            okHttp.newCall(Request.Builder().url(url).build()).execute().use { res ->
                if (!res.isSuccessful) throw IOException("Deezer HTTP ${res.code}")
                res.body.string()
            }
        }
        val o = json.parseToJsonElement(body) as? JsonObject ?: throw DeezerException(-1, "Invalid response")
        o.obj("error")?.let { e -> throw DeezerException(e.int("code") ?: -1, e.str("message") ?: "Deezer error") }
        return o
    }

    /** Best matching track for artist + title, or null if Deezer does not know it. */
    suspend fun findTrack(artist: String, track: String): DeezerTrack? {
        val strict = get("search", mapOf("q" to "artist:\"${artist.quoteSafe()}\" track:\"${track.quoteSafe()}\"", "limit" to "10"))
        val candidates = strict.list("data").mapNotNull { (it as? JsonObject)?.toTrack() }.ifEmpty {
            get("search", mapOf("q" to "$artist $track", "limit" to "10")).list("data").mapNotNull { (it as? JsonObject)?.toTrack() }
        }
        return bestMatch(candidates.map { it.first to it.second }, artist, track)
    }

    /** Fills in the fields only /track/{id} has (release date, BPM, gain, ISRC, contributors, …). */
    suspend fun trackDetails(base: DeezerTrack): DeezerTrack {
        val o = get("track/${base.id}")
        return base.copy(
            releaseDate = o.str("release_date")?.takeIf { it.isNotBlank() && it != "0000-00-00" },
            bpm = (o["bpm"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 },
            gainDb = (o["gain"] as? JsonPrimitive)?.doubleOrNull,
            isrc = o.str("isrc")?.takeIf { it.isNotBlank() },
            contributors = o.list("contributors").mapNotNull { c ->
                val co = c as? JsonObject ?: return@mapNotNull null
                val name = co.str("name") ?: return@mapNotNull null
                val role = co.str("role")?.takeIf { it.isNotBlank() && !it.equals("Main", true) }
                if (role != null) "$name ($role)" else name
            }.distinct(),
            trackPosition = o.int("track_position"),
            diskNumber = o.int("disk_number"),
            countries = (o["available_countries"] as? kotlinx.serialization.json.JsonArray)?.size,
            durationSec = o.int("duration") ?: base.durationSec,
            rank = o.long("rank") ?: base.rank,
            previewUrl = o.str("preview")?.takeIf { it.isNotBlank() } ?: base.previewUrl,
            detailsLoaded = true,
        )
    }

    suspend fun album(id: Long): DeezerAlbum {
        val o = get("album/$id")
        return DeezerAlbum(
            label = o.str("label")?.takeIf { it.isNotBlank() },
            genres = o.obj("genres")?.list("data").orEmpty().mapNotNull { (it as? JsonObject)?.str("name") },
            type = o.str("record_type")?.takeIf { it.isNotBlank() },
            tracks = o.int("nb_tracks"),
            fans = o.long("fans"),
        )
    }

    suspend fun artist(id: Long): DeezerArtist {
        val o = get("artist/$id")
        return DeezerArtist(fans = o.long("nb_fan"), albums = o.int("nb_album"))
    }

    /** Picture of the artist with exactly this (normalised) name, or null. */
    suspend fun findArtistPicture(name: String): String? {
        val hits = get("search/artist", mapOf("q" to name, "limit" to "10")).list("data").mapNotNull { it as? JsonObject }
        return pickArtistPicture(hits.map { (it.str("name") ?: "") to it.str("picture_medium") }, name)
    }

    /** Cover of the album (artist must match, title after normalisation), or null. */
    suspend fun findAlbumCover(artist: String, album: String): String? {
        val strict = get("search/album", mapOf("q" to "artist:\"${artist.quoteSafe()}\" album:\"${album.quoteSafe()}\"", "limit" to "10"))
        val hits = strict.list("data").mapNotNull { it as? JsonObject }.ifEmpty {
            get("search/album", mapOf("q" to "$artist $album", "limit" to "10")).list("data").mapNotNull { it as? JsonObject }
        }
        return pickAlbumCover(hits.map { Triple(it.obj("artist")?.str("name").orEmpty(), it.str("title").orEmpty(), it.str("cover_medium")) }, artist, album)
    }

    /** Downloads the 30 s MP3 preview into [target] (deleted by the caller after the analysis). */
    suspend fun downloadPreview(url: String, target: File, maxBytes: Long = 3L * 1024 * 1024) = withContext(Dispatchers.IO) {
        limiter.acquire()
        okHttp.newCall(Request.Builder().url(url).build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Preview HTTP ${res.code}")
            val len = res.body.contentLength()
            if (len > maxBytes) throw IOException("Preview too large")
            res.body.byteStream().use { input -> target.outputStream().use { out -> input.copyTo(out) } }
        }
    }

    private fun JsonObject.toTrack(): Pair<DeezerTrack, String>? {
        val id = long("id") ?: return null
        val artistObj = obj("artist")
        val albumObj = obj("album")
        val t = DeezerTrack(
            id = id,
            title = str("title") ?: return null,
            durationSec = int("duration"),
            rank = long("rank"),
            explicit = (get("explicit_lyrics") as? JsonPrimitive)?.booleanOrNull,
            previewUrl = str("preview")?.takeIf { it.isNotBlank() },
            albumId = albumObj?.long("id"),
            artistId = artistObj?.long("id"),
            coverUrl = albumObj?.str("cover_xl") ?: albumObj?.str("cover_big") ?: albumObj?.str("cover_medium"),
        )
        return t to (artistObj?.str("name").orEmpty())
    }

    private fun String.quoteSafe() = replace("\"", " ")

    companion object {
        /** 50 requests per 5 seconds allowed → one every 100 ms; keep some margin. */
        const val MIN_INTERVAL_MS = 130L

        fun normalize(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
            .replace(Regex("\\b(feat|ft|featuring)\\b.*"), " ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

        /** Deezer's "no picture" placeholder has an empty hash: …/images/artist//250x250-… */
        private fun realPicture(url: String?) = url?.takeIf { it.isNotBlank() && !Regex("/images/\\w+//").containsMatchIn(it) }

        /** Pure – unit tested. Only an exact name match counts (no wrong faces for similar names). */
        fun pickArtistPicture(candidates: List<Pair<String, String?>>, name: String): String? {
            val n = normalize(name)
            if (n.isEmpty()) return null
            return candidates.firstOrNull { (cand, pic) -> normalize(cand) == n && realPicture(pic) != null }?.second
        }

        /** Pure – unit tested. (artist, title, cover) – exact title first, then the cleaned-up title. */
        fun pickAlbumCover(candidates: List<Triple<String, String, String?>>, artist: String, album: String): String? {
            val a = normalize(artist)
            val t = normalize(album)
            val ok = candidates.filter { normalize(it.first) == a && realPicture(it.third) != null }
            return (ok.firstOrNull { it.second.trim().equals(album.trim(), true) }
                ?: ok.firstOrNull { normalize(it.second) == t })?.third
        }

        /**
         * Pure – unit tested. Prefers the candidate whose artist and title match after normalisation;
         * falls back to the first candidate whose artist matches. Unrelated results are rejected.
         */
        fun bestMatch(candidates: List<Pair<DeezerTrack, String>>, artist: String, track: String): DeezerTrack? {
            val a = normalize(artist)
            val t = normalize(track)
            fun artistOk(other: String) = normalize(other).let { it == a || it.contains(a) || a.contains(it) && it.isNotEmpty() }
            // exact title first ("Song" beats "Song (Live)"), then the cleaned-up title
            return candidates.firstOrNull { (c, ar) -> artistOk(ar) && c.title.trim().equals(track.trim(), true) }?.first
                ?: candidates.firstOrNull { (c, ar) -> artistOk(ar) && normalize(c.title) == t }?.first
                ?: candidates.firstOrNull { (c, ar) -> artistOk(ar) && (normalize(c.title).startsWith(t) || t.startsWith(normalize(c.title))) }?.first
        }
    }
}

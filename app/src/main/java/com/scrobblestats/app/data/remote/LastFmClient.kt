package com.scrobblestats.app.data.remote

import com.scrobblestats.app.domain.ItemInfo
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.UserProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.HttpException
import retrofit2.Retrofit
import java.security.MessageDigest

class LastFmException(val code: Int, message: String) : Exception(message)

data class RecentTrack(
    val uts: Long?,          // null while "now playing"
    val artist: String,
    val album: String,
    val track: String,
    val imageUrl: String?,
    val nowPlaying: Boolean,
)

data class RecentPage(val tracks: List<RecentTrack>, val page: Int, val totalPages: Int, val total: Long)

data class ChartPage(val items: List<RankedItem>, val total: Long)

/** One entry of a track.scrobble batch. */
data class ScrobbleRequest(
    val artist: String,
    val track: String,
    val timestamp: Long,
    val album: String = "",
    val albumArtist: String = "",
    val durationSec: Int = 0,
)

/** Per-entry answer of track.scrobble. [ignoredCode]: 0 = accepted, see Last.fm docs for the others. */
data class ScrobbleResult(val accepted: Boolean, val ignoredCode: Int, val ignoredMessage: String?, val artist: String?, val track: String?, val album: String?)

class LastFmClient(
    okHttp: OkHttpClient,
    baseUrl: String = "https://ws.audioscrobbler.com/",
    /** All requests of the app share this limiter: stays below Last.fm's ~5 requests per second. */
    private val limiter: RateLimiter = RateLimiter(MIN_REQUEST_INTERVAL_MS),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val api: LastFmApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(okHttp)
        .build()
        .create(LastFmApi::class.java)

    // ---------------------------------------------------------------- low level

    private suspend fun call(apiKey: String, method: String, params: Map<String, String>): JsonObject {
        val all = buildMap {
            putAll(params)
            put("method", method)
            put("api_key", apiKey)
            put("format", "json")
        }
        limiter.acquire()
        val res = try {
            parse(api.get(all))
        } catch (e: HttpException) {
            throw parseHttpError(e)
        }
        checkError(res)
        return res
    }

    private suspend fun signedPost(apiKey: String, secret: String, method: String, params: Map<String, String>): JsonObject {
        val base = buildMap {
            putAll(params)
            put("method", method)
            put("api_key", apiKey)
        }
        val signed = base + mapOf("api_sig" to sign(base, secret), "format" to "json")
        limiter.acquire()
        val res = try {
            parse(api.post(signed))
        } catch (e: HttpException) {
            throw parseHttpError(e)
        }
        checkError(res)
        return res
    }

    private suspend fun signedGet(apiKey: String, secret: String, method: String, params: Map<String, String>): JsonObject {
        val base = buildMap {
            putAll(params)
            put("method", method)
            put("api_key", apiKey)
        }
        val signed = base + mapOf("api_sig" to sign(base, secret), "format" to "json")
        limiter.acquire()
        val res = try {
            parse(api.get(signed))
        } catch (e: HttpException) {
            throw parseHttpError(e)
        }
        checkError(res)
        return res
    }

    private fun parse(body: ResponseBody): JsonObject = body.use {
        json.parseToJsonElement(it.string()) as? JsonObject ?: throw LastFmException(-1, "Invalid response")
    }

    private fun sign(params: Map<String, String>, secret: String): String {
        val raw = params.toSortedMap().entries.joinToString("") { it.key + it.value } + secret
        val digest = MessageDigest.getInstance("MD5").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun parseHttpError(e: HttpException): LastFmException {
        val body = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
        val obj = body?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
        val code = obj?.int("error") ?: e.code()
        val msg = obj?.str("message") ?: "HTTP ${e.code()}"
        return LastFmException(code, msg)
    }

    private fun checkError(res: JsonObject) {
        val code = res.int("error") ?: return
        throw LastFmException(code, res.str("message") ?: "Unknown error")
    }

    // ---------------------------------------------------------------- endpoints

    suspend fun userInfo(apiKey: String, user: String): UserProfile {
        val u = call(apiKey, "user.getinfo", mapOf("user" to user)).obj("user")
            ?: throw LastFmException(6, "User not found")
        return UserProfile(
            name = u.str("name") ?: user,
            realName = u.str("realname")?.takeIf { it.isNotBlank() },
            imageUrl = bestImage(u["image"]),
            country = u.str("country")?.takeIf { it.isNotBlank() && it != "None" },
            registeredUts = u.obj("registered")?.long("unixtime") ?: 0L,
            playcount = u.long("playcount") ?: 0L,
            artistCount = u.long("artist_count") ?: 0L,
            albumCount = u.long("album_count") ?: 0L,
            trackCount = u.long("track_count") ?: 0L,
            url = u.str("url"),
        )
    }

    suspend fun recentTracks(
        apiKey: String, user: String, page: Int = 1, limit: Int = 200, from: Long? = null, to: Long? = null,
    ): RecentPage {
        val params = buildMap {
            put("user", user); put("limit", limit.toString()); put("page", page.toString())
            from?.let { put("from", it.toString()) }
            to?.let { put("to", it.toString()) }
        }
        val rt = call(apiKey, "user.getrecenttracks", params).obj("recenttracks")
            ?: return RecentPage(emptyList(), page, 0, 0)
        val attr = rt.obj("@attr")
        val tracks = rt.list("track").mapNotNull { el ->
            val t = el as? JsonObject ?: return@mapNotNull null
            val np = t.obj("@attr")?.str("nowplaying") == "true"
            RecentTrack(
                uts = t.obj("date")?.long("uts"),
                artist = t.obj("artist")?.let { it.str("#text") ?: it.str("name") } ?: return@mapNotNull null,
                album = t.obj("album")?.str("#text").orEmpty(),
                track = t.str("name") ?: return@mapNotNull null,
                imageUrl = bestImage(t["image"]),
                nowPlaying = np,
            )
        }
        return RecentPage(
            tracks = tracks,
            page = attr?.int("page") ?: page,
            totalPages = attr?.int("totalPages") ?: 0,
            total = attr?.long("total") ?: 0,
        )
    }

    suspend fun nowPlaying(apiKey: String, user: String): NowPlaying? =
        recentTracks(apiKey, user, limit = 1).tracks.firstOrNull { it.nowPlaying }?.let {
            NowPlaying(it.track, it.artist, it.album.ifBlank { null }, it.imageUrl)
        }

    /** Scrobble count in a time window (uses the `total` attribute). */
    suspend fun scrobbleCount(apiKey: String, user: String, from: Long, to: Long): Long =
        recentTracks(apiKey, user, limit = 1, from = from, to = to).total

    suspend fun topArtists(apiKey: String, user: String, period: String, limit: Int): ChartPage {
        val r = call(apiKey, "user.gettopartists", mapOf("user" to user, "period" to period, "limit" to "$limit"))
            .obj("topartists") ?: return ChartPage(emptyList(), 0)
        return ChartPage(r.list("artist").mapNotNull { it.asObj()?.toRanked(ItemKind.ARTIST) }, r.obj("@attr")?.long("total") ?: 0)
    }

    suspend fun topAlbums(apiKey: String, user: String, period: String, limit: Int): ChartPage {
        val r = call(apiKey, "user.gettopalbums", mapOf("user" to user, "period" to period, "limit" to "$limit"))
            .obj("topalbums") ?: return ChartPage(emptyList(), 0)
        return ChartPage(r.list("album").mapNotNull { it.asObj()?.toRanked(ItemKind.ALBUM) }, r.obj("@attr")?.long("total") ?: 0)
    }

    suspend fun topTracks(apiKey: String, user: String, period: String, limit: Int): ChartPage {
        val r = call(apiKey, "user.gettoptracks", mapOf("user" to user, "period" to period, "limit" to "$limit"))
            .obj("toptracks") ?: return ChartPage(emptyList(), 0)
        return ChartPage(r.list("track").mapNotNull { it.asObj()?.toRanked(ItemKind.TRACK) }, r.obj("@attr")?.long("total") ?: 0)
    }

    /** Weekly chart endpoints accept arbitrary from/to windows – used for 60 days and 9 months. */
    suspend fun weeklyArtistChart(apiKey: String, user: String, from: Long, to: Long): List<RankedItem> =
        call(apiKey, "user.getweeklyartistchart", mapOf("user" to user, "from" to "$from", "to" to "$to"))
            .obj("weeklyartistchart")?.list("artist")?.mapNotNull { it.asObj()?.toRanked(ItemKind.ARTIST) }.orEmpty()

    suspend fun weeklyAlbumChart(apiKey: String, user: String, from: Long, to: Long): List<RankedItem> =
        call(apiKey, "user.getweeklyalbumchart", mapOf("user" to user, "from" to "$from", "to" to "$to"))
            .obj("weeklyalbumchart")?.list("album")?.mapNotNull { it.asObj()?.toRanked(ItemKind.ALBUM) }.orEmpty()

    suspend fun weeklyTrackChart(apiKey: String, user: String, from: Long, to: Long): List<RankedItem> =
        call(apiKey, "user.getweeklytrackchart", mapOf("user" to user, "from" to "$from", "to" to "$to"))
            .obj("weeklytrackchart")?.list("track")?.mapNotNull { it.asObj()?.toRanked(ItemKind.TRACK) }.orEmpty()

    suspend fun albumImage(apiKey: String, artist: String, album: String): String? = runCatching {
        bestImage(call(apiKey, "album.getinfo", mapOf("artist" to artist, "album" to album, "autocorrect" to "1")).obj("album")?.get("image"))
    }.getOrNull()

    /**
     * Most listened artists on Last.fm – worldwide (chart.getTopArtists) or for one country
     * (geo.getTopArtists) – with their listener counts. Used as the "average listener" reference.
     */
    suspend fun chartTopArtists(apiKey: String, country: String?, limit: Int): List<Pair<String, Long>> {
        val res = if (country.isNullOrBlank()) call(apiKey, "chart.gettopartists", mapOf("limit" to "$limit")).obj("artists")
        else call(apiKey, "geo.gettopartists", mapOf("country" to country, "limit" to "$limit")).obj("topartists")
        return res?.list("artist").orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o.str("name") ?: return@mapNotNull null
            name to (o.long("listeners") ?: 0L)
        }.filter { it.second > 0 }
    }

    /** Top tags of an artist (name + relative weight 0..100). Unknown artists yield an empty list. */
    suspend fun artistTopTags(apiKey: String, artist: String): List<Pair<String, Int>> = try {
        call(apiKey, "artist.gettoptags", mapOf("artist" to artist, "autocorrect" to "1"))
            .obj("toptags")?.list("tag").orEmpty().mapNotNull { el ->
                val t = el as? JsonObject ?: return@mapNotNull null
                val name = t.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                name to (t.int("count") ?: 0)
            }
    } catch (e: LastFmException) {
        if (e.code == 6) emptyList() else throw e
    }

    /**
     * artist.getInfo / album.getInfo / track.getInfo. Returns the info and the best image.
     * [lang] selects the language of the biography / wiki summary.
     */
    suspend fun itemInfo(apiKey: String, kind: ItemKind, name: String, artist: String?, username: String, lang: String): Pair<ItemInfo, String?>? {
        val params = buildMap {
            put("autocorrect", "1"); put("username", username)
            if (lang.isNotBlank()) put("lang", lang)
            when (kind) {
                ItemKind.ARTIST -> put("artist", name)
                ItemKind.ALBUM -> { put("artist", artist.orEmpty()); put("album", name) }
                ItemKind.TRACK -> { put("artist", artist.orEmpty()); put("track", name) }
            }
        }
        val (method, root) = when (kind) {
            ItemKind.ARTIST -> "artist.getinfo" to "artist"
            ItemKind.ALBUM -> "album.getinfo" to "album"
            ItemKind.TRACK -> "track.getinfo" to "track"
        }
        val o = call(apiKey, method, params).obj(root) ?: return null
        val stats = o.obj("stats") ?: o
        val tagsObj = o.obj("tags") ?: o.obj("toptags")
        val text = (o.obj("bio") ?: o.obj("wiki"))?.str("summary")
        val image = bestImage(o["image"]) ?: o.obj("album")?.let { bestImage(it["image"]) }
        return ItemInfo(
            listeners = stats.long("listeners"),
            globalPlaycount = stats.long("playcount"),
            tags = tagsObj?.list("tag").orEmpty().mapNotNull { (it as? JsonObject)?.str("name") }.take(6),
            summary = text?.let { cleanSummary(it) }?.takeIf { it.isNotBlank() },
            url = o.str("url"),
        ) to image
    }

    // ---------------------------------------------------------------- scrobbling (needs a session key)

    /** Submits up to 50 scrobbles in one request (track.scrobble). Results are in the order of [items]. */
    suspend fun scrobble(apiKey: String, secret: String, sessionKey: String, items: List<ScrobbleRequest>): List<ScrobbleResult> {
        require(items.size in 1..50)
        val params = buildMap {
            put("sk", sessionKey)
            items.forEachIndexed { i, s ->
                put("artist[$i]", s.artist); put("track[$i]", s.track); put("timestamp[$i]", s.timestamp.toString())
                if (s.album.isNotBlank()) put("album[$i]", s.album)
                if (s.albumArtist.isNotBlank()) put("albumArtist[$i]", s.albumArtist)
                if (s.durationSec > 0) put("duration[$i]", s.durationSec.toString())
            }
        }
        val root = signedPost(apiKey, secret, "track.scrobble", params).obj("scrobbles")
            ?: throw LastFmException(-1, "Invalid response")
        return parseScrobbleResults(root, items.size)
    }

    suspend fun updateNowPlaying(apiKey: String, secret: String, sessionKey: String, artist: String, track: String, album: String, durationSec: Int) {
        val params = buildMap {
            put("sk", sessionKey); put("artist", artist); put("track", track)
            if (album.isNotBlank()) put("album", album)
            if (durationSec > 0) put("duration", durationSec.toString())
        }
        signedPost(apiKey, secret, "track.updateNowPlaying", params)
    }

    suspend fun love(apiKey: String, secret: String, sessionKey: String, artist: String, track: String, love: Boolean) {
        signedPost(apiKey, secret, if (love) "track.love" else "track.unlove", mapOf("sk" to sessionKey, "artist" to artist, "track" to track))
    }

    /** track.getInfo for the "now playing" infos: tags, own play count, listeners, loved. */
    suspend fun trackInfo(apiKey: String, artist: String, track: String, username: String): com.scrobblestats.app.domain.LastFmTrackInfo? {
        val o = try {
            call(apiKey, "track.getinfo", mapOf("artist" to artist, "track" to track, "username" to username, "autocorrect" to "1")).obj("track")
        } catch (e: LastFmException) {
            if (e.code == 6) return null else throw e
        } ?: return null
        return parseTrackInfo(o)
    }

    // ---------------------------------------------------------------- authentication

    /** Mobile session login (needs API secret + password; password is never stored). */
    suspend fun mobileSession(apiKey: String, secret: String, username: String, password: String): Pair<String, String> {
        val s = signedPost(apiKey, secret, "auth.getMobileSession", mapOf("username" to username, "password" to password))
            .obj("session") ?: throw LastFmException(4, "No session")
        return (s.str("name") ?: username) to (s.str("key") ?: throw LastFmException(4, "No session key"))
    }

    /** Step 1 of web auth: request a token which the user authorizes in the browser. */
    suspend fun authToken(apiKey: String, secret: String): String =
        signedGet(apiKey, secret, "auth.getToken", emptyMap()).str("token")
            ?: throw LastFmException(4, "No token")

    /** Step 2 of web auth: exchange the authorized token for a session key. */
    suspend fun webSession(apiKey: String, secret: String, token: String): Pair<String, String> {
        val s = signedGet(apiKey, secret, "auth.getSession", mapOf("token" to token)).obj("session")
            ?: throw LastFmException(4, "No session")
        return (s.str("name") ?: "") to (s.str("key") ?: throw LastFmException(4, "No session key"))
    }

    fun webAuthUrl(apiKey: String, token: String) =
        "https://www.last.fm/api/auth/?api_key=$apiKey&token=$token&cb=scrobblestats://auth"

    // ---------------------------------------------------------------- json helpers

    private fun JsonObject.toRanked(kind: ItemKind): RankedItem? {
        val name = str("name") ?: return null
        val artist = when (val a = get("artist")) {
            is JsonObject -> a.str("name") ?: a.str("#text")
            is JsonPrimitive -> a.contentOrNull
            else -> null
        }
        return RankedItem(
            kind = kind,
            name = name,
            subtitle = if (kind == ItemKind.ARTIST) null else artist,
            plays = long("playcount") ?: 0L,
            imageUrl = bestImage(get("image")),
        )
    }

    companion object {
        /** Minimum time between two Last.fm requests: stays below the allowed ~5 per second. */
        const val MIN_REQUEST_INTERVAL_MS = 220L

        /** Pure – unit tested. Last.fm returns a single object instead of an array for one scrobble. */
        fun parseScrobbleResults(root: JsonObject, count: Int): List<ScrobbleResult> {
            val list = root.list("scrobble")
            return (0 until count).map { i ->
                val s = list.getOrNull(i) as? JsonObject
                val ignored = s?.obj("ignoredMessage")
                val code = ignored?.int("code") ?: 0
                ScrobbleResult(
                    accepted = s != null && code == 0,
                    ignoredCode = if (s == null) -1 else code,
                    ignoredMessage = ignored?.str("#text")?.takeIf { it.isNotBlank() },
                    artist = s?.obj("artist")?.str("#text"),
                    track = s?.obj("track")?.str("#text"),
                    album = s?.obj("album")?.str("#text"),
                )
            }
        }

        /** Pure – unit tested. track.getInfo → everything the app shows about a song. */
        fun parseTrackInfo(o: JsonObject): com.scrobblestats.app.domain.LastFmTrackInfo {
            val album = o.obj("album")
            val wiki = o.obj("wiki")
            return com.scrobblestats.app.domain.LastFmTrackInfo(
                tags = (o.obj("toptags"))?.list("tag").orEmpty().mapNotNull { (it as? JsonObject)?.str("name") }.take(8),
                userPlaycount = o.long("userplaycount"),
                listeners = o.long("listeners"),
                loved = o.str("userloved")?.let { it == "1" },
                durationSec = o.long("duration")?.takeIf { it > 0 }?.let { (it / 1000).toInt() },
                globalPlaycount = o.long("playcount"),
                album = album?.str("title")?.takeIf { it.isNotBlank() },
                albumArtist = album?.str("artist")?.takeIf { it.isNotBlank() },
                imageUrl = album?.let { bestImage(it["image"]) },
                summary = wiki?.str("summary")?.let(::cleanSummary)?.takeIf { it.isNotBlank() },
                published = wiki?.str("published")?.takeIf { it.isNotBlank() },
                url = o.str("url"),
            )
        }

        /** Strips the HTML link Last.fm appends ("Read more on Last.fm") and any tags/entities. */
        fun cleanSummary(raw: String): String = raw
            .replace(Regex("<a [^>]*>.*?</a>", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("<[^>]+>"), "")
            .replace("&quot;", "\"").replace("&amp;", "&").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim().trimEnd('.', ' ').let { if (it.isEmpty()) it else "$it." }

        private const val PLACEHOLDER = "2a96cbd8b46e442fc41c2b86b821562f"

        fun bestImage(el: JsonElement?): String? {
            val arr = el as? JsonArray ?: return null
            val urls = arr.mapNotNull { (it as? JsonObject)?.str("#text")?.takeIf { u -> u.isNotBlank() } }
            return urls.lastOrNull()?.takeUnless { it.contains(PLACEHOLDER) }?.replace("http://", "https://")
        }

        fun JsonElement.asObj(): JsonObject? = this as? JsonObject
        fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject
        fun JsonObject.str(key: String): String? = when (val v = get(key)) {
            null, JsonNull -> null
            is JsonPrimitive -> v.contentOrNull
            is JsonObject -> v.str("#text")
            else -> null
        }
        fun JsonObject.long(key: String): Long? = str(key)?.trim()?.toLongOrNull()
            ?: (get(key) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong()
        fun JsonObject.int(key: String): Int? = long(key)?.toInt()

        /** Last.fm returns a single object instead of an array when there is just one entry. */
        fun JsonObject.list(key: String): List<JsonElement> = when (val v = get(key)) {
            is JsonArray -> v
            is JsonObject -> listOf(v)
            else -> emptyList()
        }
    }
}

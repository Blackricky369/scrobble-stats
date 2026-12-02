package com.scrobblestats.app.data

import com.scrobblestats.app.ErrorLog
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.local.InfoCacheEntity
import com.scrobblestats.app.data.remote.DeezerClient
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.domain.AudioStats
import com.scrobblestats.app.domain.DeezerAlbum
import com.scrobblestats.app.domain.DeezerArtist
import com.scrobblestats.app.domain.DeezerTrack
import com.scrobblestats.app.domain.InfoField
import com.scrobblestats.app.domain.InfoGroup
import com.scrobblestats.app.domain.LastFmTrackInfo
import com.scrobblestats.app.domain.TrackInfoUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File

/**
 * Song infos under "now playing": Deezer facts, the preview analysis and Last.fm data. Only the
 * fields the user enabled are loaded; everything is cached in Room and therefore works offline.
 */
class TrackInfoRepository(
    private val db: AppDatabase,
    private val deezer: DeezerClient,
    private val lastFm: LastFmClient,
    private val cacheDir: File,
) {
    private val cache = db.infoCacheDao()
    private val scrobbles = db.scrobbleDao()

    /**
     * Loads the infos for [enabled] fields. [onUpdate] receives intermediate states, so fast
     * parts (cache, Deezer) appear before the slower preview analysis.
     */
    suspend fun load(
        artist: String, track: String, enabled: Set<InfoField>, apiKey: String?, username: String?,
        onUpdate: (TrackInfoUi) -> Unit,
    ): TrackInfoUi {
        val key = keyOf(artist, track)
        val groups = enabled.map { it.group }.toSet()
        var ui = TrackInfoUi(key, loading = true)
        onUpdate(ui)
        var error: String? = null

        // ---- local history (always offline)
        if (InfoField.FIRST_LISTEN in enabled || InfoField.YOUR_PLAYS in enabled) {
            val s = scrobbles.itemSummary(artist, "", track)
            ui = ui.copy(localPlays = s.plays.takeIf { it > 0 }, firstListenUts = s.firstUts)
        }

        // ---- Deezer
        val needsDeezer = groups.any { it in DEEZER_GROUPS } || InfoGroup.AUDIO in groups
        if (needsDeezer) {
            try {
                val cached = readDeezer(key)
                var entry = cached ?: DeezerEntry(found = null, track = null, album = null, artist = null)
                if (entry.found == null || (entry.found == false && cachedOlderThan(key, SRC_DEEZER, NOT_FOUND_TTL_MS))) {
                    val t = deezer.findTrack(artist, track)
                    entry = DeezerEntry(found = t != null, track = t, album = null, artist = null)
                }
                val t = entry.track
                if (t != null) {
                    var tt: DeezerTrack = t
                    if (!tt.detailsLoaded && enabled.any { it.needsTrackDetails }) tt = deezer.trackDetails(tt)
                    val album = entry.album ?: if (InfoGroup.DEEZER_ALBUM in groups && tt.albumId != null) deezer.album(tt.albumId!!) else null
                    val art = entry.artist ?: if (InfoGroup.DEEZER_ARTIST in groups && tt.artistId != null) deezer.artist(tt.artistId!!) else null
                    entry = entry.copy(track = tt, album = album, artist = art)
                }
                if (entry != cached) cache.put(InfoCacheEntity(SRC_DEEZER, key, encodeDeezer(entry), System.currentTimeMillis()))
                entry.track?.durationSec?.let { rememberLength(artist, track, it, SRC_DEEZER) }
                ui = ui.copy(deezer = entry.track, album = entry.album, artist = entry.artist, notFound = entry.found == false)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                // offline: show whatever the cache had
                readDeezer(key)?.let { ui = ui.copy(deezer = it.track, album = it.album, artist = it.artist) }
                error = e.message
                ErrorLog.log("info", "Deezer failed: ${e.message}")
            }
            onUpdate(ui)
        }

        // ---- Last.fm (cached for a day, older data is used offline). Also when Deezer does not know
        // the song (e.g. only on YouTube Music): then Last.fm's facts stand in for Deezer's.
        val deezerMissing = ui.deezer == null
        if (apiKey != null && username != null && (deezerMissing || enabled.any { it in LASTFM_FIELDS })) {
            val cachedRaw = cache.get(SRC_LASTFM, key)
            val cachedInfo = cachedRaw?.let { decodeLastFm(it.json) }
            val fresh = cachedRaw != null && System.currentTimeMillis() - cachedRaw.fetchedAt < LASTFM_TTL_MS
            val info = if (fresh) cachedInfo else try {
                lastFm.trackInfo(apiKey, artist, track, username)?.also {
                    cache.put(InfoCacheEntity(SRC_LASTFM, key, encodeLastFm(it), System.currentTimeMillis()))
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                error = error ?: e.message
                cachedInfo
            }
            ui = ui.copy(lastFm = info)
            if (ui.deezer?.durationSec == null) info?.durationSec?.let { rememberLength(artist, track, it, SRC_LASTFM) }
            onUpdate(ui)
        }

        // ---- preview analysis (slowest: download + decode)
        if (InfoGroup.AUDIO in groups) {
            val cachedAudio = cache.get(SRC_AUDIO, key)?.let { decodeAudio(it.json) }
            val preview = ui.deezer?.previewUrl
            val audio = cachedAudio ?: if (preview != null) {
                onUpdate(ui.copy(audioLoading = true))
                try {
                    analyzePreview(preview)?.also { cache.put(InfoCacheEntity(SRC_AUDIO, key, encodeAudio(it), System.currentTimeMillis())) }
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    ErrorLog.log("info", "preview analysis failed", e)
                    null
                }
            } else null
            ui = ui.copy(audio = audio, audioLoading = false)
        }
        ui = ui.copy(loading = false, error = if (ui.deezer == null && ui.lastFm == null && ui.localPlays == null) error else null)
        onUpdate(ui)
        return ui
    }

    /** Quick check whether Last.fm says the current user loved the track (for the ♥ button). */
    suspend fun loved(apiKey: String, artist: String, track: String, username: String): Boolean? {
        val key = keyOf(artist, track)
        return runCatching { lastFm.trackInfo(apiKey, artist, track, username) }.getOrNull()?.also {
            cache.put(InfoCacheEntity(SRC_LASTFM, key, encodeLastFm(it), System.currentTimeMillis()))
        }?.loved ?: cache.get(SRC_LASTFM, key)?.let { decodeLastFm(it.json) }?.loved
    }

    /** Updates the cached "loved" flag after the user tapped ♥. */
    suspend fun setLovedCached(artist: String, track: String, loved: Boolean) {
        val key = keyOf(artist, track)
        val cur = cache.get(SRC_LASTFM, key)?.let { decodeLastFm(it.json) } ?: LastFmTrackInfo(emptyList(), null, null, null)
        cache.put(InfoCacheEntity(SRC_LASTFM, key, encodeLastFm(cur.copy(loved = loved)), System.currentTimeMillis()))
    }

    private suspend fun analyzePreview(url: String): AudioStats? = withContext(Dispatchers.IO) {
        val file = File.createTempFile("preview", ".mp3", cacheDir)
        try {
            deezer.downloadPreview(url, file)
            AudioAnalyzer.analyze(AudioAnalyzer.decode(file))
        } finally {
            file.delete()
        }
    }

    /** Known track lengths feed the listening time and the session durations (1.5). */
    private suspend fun rememberLength(artist: String, track: String, sec: Int, source: String) {
        if (sec !in 31..3600) return
        runCatching {
            db.trackLengthDao().put(com.scrobblestats.app.data.local.TrackLengthEntity(artist.trim().lowercase(), track.trim().lowercase(), sec, source, System.currentTimeMillis()))
        }
    }

    private suspend fun cachedOlderThan(key: String, source: String, ageMs: Long): Boolean =
        cache.get(source, key)?.let { System.currentTimeMillis() - it.fetchedAt > ageMs } ?: true

    private suspend fun readDeezer(key: String): DeezerEntry? = cache.get(SRC_DEEZER, key)?.let { decodeDeezer(it.json) }

    /** Removes outdated entries (Last.fm after 30 days, everything after 180 days) and caps the cache. */
    suspend fun cleanUp() {
        cache.deleteBefore(System.currentTimeMillis() - MAX_AGE_MS)
        cache.trimTo(MAX_ENTRIES)
        cacheDir.listFiles { f -> f.name.startsWith("preview") }?.forEach { it.delete() }
    }

    suspend fun clear() = cache.clear()
    suspend fun stats(): Pair<Int, Long> = cache.count() to cache.bytes()

    data class DeezerEntry(val found: Boolean?, val track: DeezerTrack?, val album: DeezerAlbum?, val artist: DeezerArtist?)

    companion object {
        const val SRC_DEEZER = "deezer"
        const val SRC_LASTFM = "lastfm"
        const val SRC_AUDIO = "audio"
        private val DEEZER_GROUPS = setOf(InfoGroup.DEEZER_SONG, InfoGroup.DEEZER_ALBUM, InfoGroup.DEEZER_ARTIST)
        private val LASTFM_FIELDS = setOf(InfoField.TAGS, InfoField.LISTENERS, InfoField.YOUR_PLAYS, InfoField.GLOBAL_PLAYS, InfoField.ABOUT)
        private const val NOT_FOUND_TTL_MS = 7L * 86_400_000
        private const val LASTFM_TTL_MS = 86_400_000L
        private const val MAX_AGE_MS = 180L * 86_400_000
        const val MAX_ENTRIES = 6000

        fun keyOf(artist: String, track: String) = artist.trim().lowercase() + "\u0000" + track.trim().lowercase()

        // ---------------------------------------------------------------- (de)serialisation, unit tested

        private fun p(v: Any?): JsonElement = when (v) {
            null -> JsonNull
            is String -> JsonPrimitive(v)
            is Number -> JsonPrimitive(v)
            is Boolean -> JsonPrimitive(v)
            is List<*> -> JsonArray(v.map { p(it) })
            else -> JsonPrimitive(v.toString())
        }

        private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.l(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
        private fun JsonObject.i(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
        private fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull
        private fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
        private fun JsonObject.strings(k: String) = (this[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }

        fun encodeDeezer(e: DeezerEntry): String = JsonObject(buildMap {
            put("found", p(e.found))
            e.track?.let { t ->
                put("track", JsonObject(mapOf(
                    "id" to p(t.id), "title" to p(t.title), "duration" to p(t.durationSec), "rank" to p(t.rank),
                    "explicit" to p(t.explicit), "preview" to p(t.previewUrl), "albumId" to p(t.albumId), "artistId" to p(t.artistId),
                    "cover" to p(t.coverUrl), "release" to p(t.releaseDate), "bpm" to p(t.bpm), "gain" to p(t.gainDb), "isrc" to p(t.isrc),
                    "contributors" to p(t.contributors), "pos" to p(t.trackPosition), "disk" to p(t.diskNumber), "countries" to p(t.countries),
                    "details" to p(t.detailsLoaded),
                )))
            }
            e.album?.let { a -> put("album", JsonObject(mapOf("label" to p(a.label), "genres" to p(a.genres), "type" to p(a.type), "tracks" to p(a.tracks), "fans" to p(a.fans)))) }
            e.artist?.let { a -> put("artist", JsonObject(mapOf("fans" to p(a.fans), "albums" to p(a.albums)))) }
        }).toString()

        fun decodeDeezer(raw: String): DeezerEntry? = runCatching {
            val o = Json.parseToJsonElement(raw) as JsonObject
            val t = (o["track"] as? JsonObject)?.let { t ->
                DeezerTrack(
                    id = t.l("id")!!, title = t.s("title").orEmpty(), durationSec = t.i("duration"), rank = t.l("rank"),
                    explicit = t.b("explicit"), previewUrl = t.s("preview"), albumId = t.l("albumId"), artistId = t.l("artistId"),
                    coverUrl = t.s("cover"), releaseDate = t.s("release"), bpm = t.d("bpm"), gainDb = t.d("gain"), isrc = t.s("isrc"),
                    contributors = t.strings("contributors"), trackPosition = t.i("pos"), diskNumber = t.i("disk"), countries = t.i("countries"),
                    detailsLoaded = t.b("details") ?: false,
                )
            }
            val a = (o["album"] as? JsonObject)?.let { DeezerAlbum(it.s("label"), it.strings("genres").orEmpty(), it.s("type"), it.i("tracks"), it.l("fans")) }
            val ar = (o["artist"] as? JsonObject)?.let { DeezerArtist(it.l("fans"), it.i("albums")) }
            DeezerEntry(o.b("found"), t, a, ar)
        }.getOrNull()

        fun encodeAudio(a: AudioStats): String =
            JsonObject(mapOf("lufs" to p(a.lufs), "peak" to p(a.peakDb), "bass" to p(a.bassShare), "low" to p(a.lowestToneHz))).toString()

        fun decodeAudio(raw: String): AudioStats? = runCatching {
            val o = Json.parseToJsonElement(raw) as JsonObject
            AudioStats(o.d("lufs"), o.d("peak"), o.d("bass"), o.d("low"))
        }.getOrNull()

        fun encodeLastFm(i: LastFmTrackInfo): String = JsonObject(mapOf(
            "tags" to p(i.tags), "plays" to p(i.userPlaycount), "listeners" to p(i.listeners), "loved" to p(i.loved),
            "duration" to p(i.durationSec), "global" to p(i.globalPlaycount), "album" to p(i.album), "albumArtist" to p(i.albumArtist),
            "image" to p(i.imageUrl), "summary" to p(i.summary), "published" to p(i.published), "url" to p(i.url),
        )).toString()

        fun decodeLastFm(raw: String): LastFmTrackInfo? = runCatching {
            val o = Json.parseToJsonElement(raw) as JsonObject
            LastFmTrackInfo(
                o.strings("tags").orEmpty(), o.l("plays"), o.l("listeners"), o.b("loved"),
                durationSec = o.i("duration"), globalPlaycount = o.l("global"), album = o.s("album"), albumArtist = o.s("albumArtist"),
                imageUrl = o.s("image"), summary = o.s("summary"), published = o.s("published"), url = o.s("url"),
            )
        }.getOrNull()
    }
}

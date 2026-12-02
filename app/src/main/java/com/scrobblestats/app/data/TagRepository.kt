package com.scrobblestats.app.data

import androidx.room.withTransaction
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.local.ArtistTagEntity
import com.scrobblestats.app.data.local.TagFetchEntity
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.domain.Genre
import com.scrobblestats.app.domain.GenreProfile
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.TagCloud
import com.scrobblestats.app.domain.TagWord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Builds a personal tag cloud: every top artist contributes its Last.fm tags weighted by
 * (plays of the artist in the period) × (tag weight / 100). Tags are cached in Room for
 * 30 days, so the cloud works offline and only new artists cause API calls.
 */
class TagRepository(private val db: AppDatabase, private val client: LastFmClient) {
    private val dao = db.tagDao()

    suspend fun cloud(
        apiKey: String,
        artists: List<RankedItem>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): TagCloud = coroutineScope {
        val targets = artists.filter { it.plays > 0 }.take(MAX_ARTISTS)
        if (targets.isEmpty()) return@coroutineScope TagCloud(emptyList(), 0, 0)
        val names = targets.map { it.name }
        ensureTags(apiKey, names, onProgress)
        val tagsByArtist = dao.tagsFor(names).groupBy { it.artist }
        val playsByArtist = targets.associate { it.name to it.plays }
        val artistKeys = artists.map { normalize(it.name) }.toSet()
        compute(tagsByArtist, playsByArtist, artistKeys, targets.size)
    }

    /** Makes sure tags of all [names] are cached (fetches missing or outdated ones, 4 at a time). */
    suspend fun ensureTags(apiKey: String, names: List<String>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }) = coroutineScope {
        val now = System.currentTimeMillis()
        val fresh = names.chunked(500).flatMap { dao.freshArtists(it, now - MAX_AGE_MS) }.toSet()
        val missing = names.distinct().filterNot { it in fresh }
        if (missing.isEmpty()) return@coroutineScope
        val done = AtomicInteger(0)
        onProgress(0, missing.size)
        val gate = Semaphore(4) // stays well below Last.fm's rate limit
        missing.map { artist ->
            async {
                gate.withPermit {
                    try {
                        val tags = client.artistTopTags(apiKey, artist)
                        db.withTransaction {
                            dao.deleteTags(artist)
                            dao.insertTags(tags.distinctBy { it.first }.map { ArtistTagEntity(artist, it.first, it.second) })
                            dao.insertFetch(TagFetchEntity(artist, System.currentTimeMillis()))
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: Exception) {
                        // offline / rate limited: retried on the next load
                    }
                    onProgress(done.incrementAndGet(), missing.size)
                    delay(120)
                }
            }
        }.awaitAll()
    }

    /** Genre profile of a set of artists weighted by [weights] (plays or listeners). */
    suspend fun genreProfile(apiKey: String, weights: List<Pair<String, Long>>, onProgress: (Int, Int) -> Unit = { _, _ -> }): GenreProfile {
        val top = weights.filter { it.second > 0 }.take(MAX_ARTISTS_PROFILE)
        val names = top.map { it.first }
        ensureTags(apiKey, names, onProgress)
        val tags = names.chunked(500).flatMap { dao.tagsFor(it) }.groupBy { it.artist }
        return profile(tags, top.toMap())
    }

    /** Tags of [names] from the cache only (no requests) – call [ensureTags] first. */
    suspend fun cachedTags(names: Collection<String>): Map<String, List<ArtistTagEntity>> =
        names.distinct().chunked(500).flatMap { dao.tagsFor(it) }.groupBy { it.artist }

    private val averageCache = HashMap<String, Pair<Long, GenreProfile>>()

    /** "Average listener": the most listened artists worldwide or in [country], weighted by listeners. Cached 7 days in memory. */
    suspend fun averageProfile(apiKey: String, country: String?, onProgress: (Int, Int) -> Unit = { _, _ -> }): GenreProfile {
        val key = country?.lowercase() ?: "world"
        averageCache[key]?.let { (at, p) -> if (System.currentTimeMillis() - at < 7L * 24 * 3600 * 1000) return p }
        val artists = client.chartTopArtists(apiKey, country, AVERAGE_ARTISTS)
        val p = genreProfile(apiKey, artists, onProgress)
        averageCache[key] = System.currentTimeMillis() to p
        return p
    }

    suspend fun clear() {
        dao.clearTags(); dao.clearFetchLog()
    }

    companion object {
        private const val MAX_ARTISTS = 50
        private const val MAX_ARTISTS_PROFILE = 100
        private const val AVERAGE_ARTISTS = 100
        private const val MAX_WORDS = 60
        private const val TAGS_PER_ARTIST = 12
        private const val MIN_TAG_WEIGHT = 10
        private const val MAX_AGE_MS = 30L * 24 * 3600 * 1000

        /** Personal/meta tags that say nothing about the music. */
        private val BLOCKLIST = setOf(
            "seen live", "favorites", "favorite", "favourite", "favourites", "my favorite", "my favourite",
            "favorite artists", "favourite artists", "favorite bands", "love", "loved", "awesome", "beautiful",
            "albums i own", "amazing", "cool", "good", "great", "best", "epic", "check out", "spotify",
            "under 2000 listeners", "all", "music", "artist", "band", "bands", "male vocalists", "male vocalist",
            "sexy", "fucking awesome", "lieblingsband", "lieblingsbands", "vinyl", "my music", "favs", "fav",
        )

        fun normalize(tag: String): String =
            tag.lowercase()
                .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
                .replace('-', ' ').replace('_', ' ').replace(Regex("\\s+"), " ").trim()

        /** Maps a normalized tag onto one of the broad genres (first match wins), or null. */
        fun genreOf(tagKey: String): Genre? {
            fun has(vararg words: String) = words.any { tagKey.contains(it) }
            return when {
                has("metal", "metalcore", "deathcore", "djent", "grindcore") -> Genre.METAL
                has("hip hop", "hiphop", "rap", "trap", "grime", "drill") -> Genre.HIPHOP
                has("rnb", "r&b", "r and b", "soul", "funk") -> Genre.RNB
                has("jazz", "blues", "classical", "orchestral", "baroque", "opera") -> Genre.JAZZ
                has("rock", "grunge", "punk", "emo", "hardcore") -> Genre.ROCK
                has("pop", "schlager") -> Genre.POP
                has("electronic", "electro", "edm", "house", "techno", "trance", "dubstep", "drum and bass", "dnb",
                    "ambient", "synthwave", "idm", "dance", "hardstyle") -> Genre.ELECTRONIC
                has("indie", "alternative", "shoegaze", "lo fi", "dream pop") -> Genre.INDIE
                else -> null
            }
        }

        /**
         * Pure – unit tested. Each artist splits its weight across its genres in proportion to its
         * (strongest per genre) tag weights; the result is normalized to shares summing to 1.
         */
        fun profile(tagsByArtist: Map<String, List<ArtistTagEntity>>, weights: Map<String, Long>): GenreProfile {
            val sums = HashMap<Genre, Double>()
            var used = 0
            for ((artist, w) in weights) {
                val perGenre = HashMap<Genre, Double>()
                tagsByArtist[artist].orEmpty()
                    .filter { it.weight >= MIN_TAG_WEIGHT }
                    .sortedByDescending { it.weight }.take(TAGS_PER_ARTIST)
                    .forEach { t -> genreOf(normalize(t.tag))?.let { g -> perGenre[g] = maxOf(perGenre[g] ?: 0.0, t.weight.toDouble()) } }
                val total = perGenre.values.sum()
                if (total <= 0) continue
                used++
                perGenre.forEach { (g, v) -> sums.merge(g, w * v / total, Double::plus) }
            }
            val all = sums.values.sum()
            return GenreProfile(if (all > 0) sums.mapValues { it.value / all } else emptyMap(), used)
        }

        /**
         * Pure – unit tested. Fine-grained tags behind each broad genre ("drill-down"), weighted like
         * [profile]: plays × tag weight. Shares are relative within the genre.
         */
        fun subGenres(tagsByArtist: Map<String, List<ArtistTagEntity>>, weights: Map<String, Long>, perGenre: Int = 6): Map<Genre, List<com.scrobblestats.app.domain.SubGenre>> {
            val sums = HashMap<Genre, HashMap<String, Double>>()
            val labels = HashMap<String, String>()
            for ((artist, w) in weights) {
                val seen = HashMap<String, Double>()
                tagsByArtist[artist].orEmpty().filter { it.weight >= MIN_TAG_WEIGHT }.sortedByDescending { it.weight }.take(TAGS_PER_ARTIST)
                    .forEach { t ->
                        val key = normalize(t.tag)
                        if (key.isEmpty() || key in BLOCKLIST) return@forEach
                        if (genreOf(key) == null) return@forEach
                        seen[key] = maxOf(seen[key] ?: 0.0, t.weight.toDouble())
                        labels.putIfAbsent(key, t.tag.trim())
                    }
                seen.forEach { (key, v) -> sums.getOrPut(genreOf(key)!!) { HashMap() }.merge(key, w * v, Double::plus) }
            }
            return sums.mapValues { (_, m) ->
                val total = m.values.sum().takeIf { it > 0 } ?: 1.0
                m.entries.sortedByDescending { it.value }.take(perGenre).map { com.scrobblestats.app.domain.SubGenre(labels[it.key] ?: it.key, it.value / total) }
            }
        }

        /** Pure aggregation – unit tested. */
        fun compute(
            tagsByArtist: Map<String, List<ArtistTagEntity>>,
            playsByArtist: Map<String, Long>,
            artistKeys: Set<String>,
            artistsTotal: Int,
        ): TagCloud {
            val weights = HashMap<String, Double>()
            val labels = HashMap<String, HashMap<String, Double>>()
            val contributors = HashMap<String, HashMap<String, Double>>()
            var used = 0
            for ((artist, tags) in tagsByArtist) {
                val plays = playsByArtist[artist] ?: continue
                val relevant = tags.filter { it.weight >= MIN_TAG_WEIGHT }.sortedByDescending { it.weight }.take(TAGS_PER_ARTIST)
                if (relevant.isNotEmpty()) used++
                // merge spelling variants per artist (e.g. "Post Grunge" + "post-grunge")
                val perArtist = HashMap<String, Double>()
                for (t in relevant) {
                    val key = normalize(t.tag)
                    if (key.isEmpty() || key in BLOCKLIST || key in artistKeys) continue
                    val w = plays * t.weight / 100.0
                    perArtist[key] = maxOf(perArtist[key] ?: 0.0, w)
                    labels.getOrPut(key) { HashMap() }.merge(t.tag.trim(), w, Double::plus)
                }
                perArtist.forEach { (key, w) ->
                    weights.merge(key, w, Double::plus)
                    contributors.getOrPut(key) { HashMap() }.merge(artist, w, Double::plus)
                }
            }
            val top = weights.entries.sortedByDescending { it.value }.take(MAX_WORDS)
            val total = top.sumOf { it.value }.takeIf { it > 0 } ?: 1.0
            val words = top.map { (key, w) ->
                TagWord(
                    label = labels[key]?.maxByOrNull { it.value }?.key ?: key,
                    weight = w,
                    share = w / total,
                    topArtists = contributors[key].orEmpty().entries.sortedByDescending { it.value }.take(3).map { it.key },
                )
            }
            return TagCloud(words, used, artistsTotal)
        }
    }
}

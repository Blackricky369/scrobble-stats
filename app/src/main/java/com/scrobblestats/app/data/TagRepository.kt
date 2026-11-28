package com.scrobblestats.app.data

import androidx.room.withTransaction
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.local.ArtistTagEntity
import com.scrobblestats.app.data.local.TagFetchEntity
import com.scrobblestats.app.data.remote.LastFmClient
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
        val now = System.currentTimeMillis()
        val fresh = dao.freshArtists(names, now - MAX_AGE_MS).toSet()
        val missing = names.filterNot { it in fresh }

        if (missing.isNotEmpty()) {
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

        val tagsByArtist = dao.tagsFor(names).groupBy { it.artist }
        val playsByArtist = targets.associate { it.name to it.plays }
        val artistKeys = artists.map { normalize(it.name) }.toSet()
        compute(tagsByArtist, playsByArtist, artistKeys, targets.size)
    }

    suspend fun clear() {
        dao.clearTags(); dao.clearFetchLog()
    }

    companion object {
        private const val MAX_ARTISTS = 50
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

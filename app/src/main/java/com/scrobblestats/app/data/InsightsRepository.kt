package com.scrobblestats.app.data

import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.local.SessionRow
import com.scrobblestats.app.data.local.TrackLengthEntity
import com.scrobblestats.app.domain.Bucket
import com.scrobblestats.app.domain.Coverage
import com.scrobblestats.app.domain.Credentials
import com.scrobblestats.app.domain.Genre
import com.scrobblestats.app.domain.GenreEvolution
import com.scrobblestats.app.domain.GenrePoint
import com.scrobblestats.app.domain.GenreProfile
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.ListeningSession
import com.scrobblestats.app.domain.ListeningTime
import com.scrobblestats.app.domain.PeriodComparison
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.SessionStats
import com.scrobblestats.app.domain.SessionTrendPoint
import com.scrobblestats.app.domain.TimeRange
import com.scrobblestats.app.domain.UserProfile
import com.scrobblestats.app.domain.YearExtras
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * The 1.5 analyses: free period comparison, listening sessions, genre development, listening time
 * and the extras of the year in review. Everything except tags comes from the local history.
 */
class InsightsRepository(
    private val db: AppDatabase,
    private val stats: StatsRepository,
    private val tags: TagRepository,
    private val settings: SettingsRepository,
) {
    private val dao = db.scrobbleDao()
    private val lengths = db.trackLengthDao()
    private val zone: ZoneId get() = ZoneId.systemDefault()

    // ---------------------------------------------------------------- data quality

    /** How far the gap-free local history reaches – and whether it covers [from, to). */
    suspend fun coverage(from: Long): Coverage {
        val m = settings.currentMarkers()
        val oldest = if (m.fullHistory) dao.oldestUts() else m.oldestUts.takeIf { it > 0 }
        return Coverage(complete = m.fullHistory || (oldest != null && oldest <= from), syncedFromUts = oldest, fullHistory = m.fullHistory)
    }

    // ---------------------------------------------------------------- listening time

    suspend fun listeningTime(from: Long, to: Long): ListeningTime {
        val plays = dao.playsPerTrack(from, to)
        val known = lengths.forRange(from, to).associateBy { it.artistKey + "\u0000" + it.trackKey }
        return listeningTime(plays.map { Triple(it.a, it.t, it.c) }, known)
    }

    // ---------------------------------------------------------------- comparison

    suspend fun compare(a: TimeRange, b: TimeRange, creds: Credentials, profile: UserProfile?, withGenres: Boolean): PeriodComparison {
        val sa = stats.load(a, creds, profile)
        val sbRaw = stats.load(b, creds, profile)
        val sb = sbRaw.copy(
            topArtists = StatsRepository.withRankDeltas(sbRaw.topArtists, sa.topArtists),
            topAlbums = StatsRepository.withRankDeltas(sbRaw.topAlbums, sa.topAlbums),
            topTracks = StatsRepository.withRankDeltas(sbRaw.topTracks, sa.topTracks),
        )
        val ga = if (withGenres) runCatching { tags.genreProfile(creds.apiKey, sa.topArtists.map { it.name to it.plays }) }.getOrNull() else null
        val gb = if (withGenres) runCatching { tags.genreProfile(creds.apiKey, sb.topArtists.map { it.name to it.plays }) }.getOrNull() else null
        val inB = sb.topArtists.take(50).map { it.name.lowercase() }.toSet()
        val dropped = sa.topArtists.take(10).filter { it.name.lowercase() !in inB }
        return PeriodComparison(sa, sb, ga, gb, dropped, coverage(a.fromUts), coverage(b.fromUts))
    }

    // ---------------------------------------------------------------- sessions

    suspend fun sessions(range: TimeRange, gapMinutes: Int): SessionStats {
        val from = maxOf(range.fromUts, dao.oldestUts() ?: range.fromUts)
        val rows = dao.sessionRows(from, range.toUts)
        val known = lengths.forRange(from, range.toUts).associate { (it.artistKey + "\u0000" + it.trackKey) to it.seconds }
        val avg = averageLength(known.values)
        var knownCount = 0
        val list = buildSessions(rows, gapMinutes * 60L) { r ->
            known[r.artist.lowercase() + "\u0000" + r.track.lowercase()]?.also { knownCount++ } ?: avg
        }
        val days = (ChronoUnit.DAYS.between(day(from), day(range.toUts - 1)) + 1).toInt().coerceAtLeast(1)
        val activeDays = rows.map { day(it.uts) }.toSet().size
        val sorted = list.map { it.durationSec }.sorted()
        val hours = IntArray(24).also { h -> list.forEach { s -> h[Instant.ofEpochSecond(s.startUts).atZone(zone).hour]++ } }
        val bucket = if (days <= 120) Bucket.WEEK else Bucket.MONTH
        val trend = list.groupBy { bucketStart(it.startUts, bucket) }.toSortedMap().map { (k, v) ->
            SessionTrendPoint(k, v.size, v.sumOf { it.durationSec } / v.size)
        }
        return SessionStats(
            gapMinutes = gapMinutes, sessions = list.size, days = days, activeDays = activeDays,
            avgSec = if (list.isEmpty()) 0 else list.sumOf { it.durationSec } / list.size,
            medianSec = if (sorted.isEmpty()) 0 else sorted[sorted.size / 2],
            totalSec = list.sumOf { it.durationSec },
            longest = list.maxByOrNull { it.durationSec },
            avgPlays = list.map { it.plays }.average().takeIf { !it.isNaN() } ?: 0.0,
            avgArtists = list.map { it.artists }.average().takeIf { !it.isNaN() } ?: 0.0,
            avgAlbums = list.map { it.albums }.average().takeIf { !it.isNaN() } ?: 0.0,
            startHours = hours, trend = trend, trendBucket = bucket,
            lengthsKnownShare = if (rows.isEmpty()) 0.0 else knownCount.toDouble() / rows.size,
            coverage = coverage(range.fromUts),
        )
    }

    // ---------------------------------------------------------------- genre development

    suspend fun genreEvolution(range: TimeRange, apiKey: String, onProgress: (Int, Int) -> Unit = { _, _ -> }): GenreEvolution {
        val from = maxOf(range.fromUts, dao.oldestUts() ?: range.fromUts)
        val rows = dao.artistsPerMonth(from, range.toUts)
        val months = rows.map { it.k }.distinct().size
        // long histories: quarters or years keep the chart readable
        val keyOf: (String) -> String = when {
            months <= 24 -> { k -> k }
            months <= 72 -> { k -> k.take(5) + "Q" + ((k.drop(5).toInt() - 1) / 3 + 1) }
            else -> { k -> k.take(4) }
        }
        val bucket = if (months <= 24) Bucket.MONTH else Bucket.MONTH
        val perBucket = rows.groupBy { keyOf(it.k) }.toSortedMap().mapValues { (_, list) ->
            list.groupBy { it.artist }.mapValues { e -> e.value.sumOf { it.c } }.entries.sortedByDescending { it.value }.take(ARTISTS_PER_BUCKET)
        }
        val overallWeights = rows.groupBy { it.artist }.mapValues { e -> e.value.sumOf { it.c } }
        val topOverall = overallWeights.entries.sortedByDescending { it.value }.take(ARTISTS_OVERALL)
        val names = (perBucket.values.flatten().map { it.key } + topOverall.map { it.key }).distinct().take(MAX_TAG_ARTISTS)
        tags.ensureTags(apiKey, names, onProgress)
        val cached = tags.cachedTags(names)
        val points = perBucket.map { (k, top) ->
            val p = TagRepository.profile(cached, top.associate { it.key to it.value })
            GenrePoint(bucketKeyStart(k), p.shares, top.sumOf { it.value })
        }
        val overallMap = topOverall.associate { it.key to it.value }
        val overall = TagRepository.profile(cached, overallMap)
        val (rising, falling) = trendOf(points)
        return GenreEvolution(
            points = points, bucket = bucket, rising = rising, falling = falling, overall = overall,
            subGenres = TagRepository.subGenres(cached, overallMap), artistsUsed = overall.artistsUsed,
            coverage = coverage(range.fromUts),
        )
    }

    /** Genres of one artist from its (cached or fetched) tags – for the detail page. */
    suspend fun artistGenres(apiKey: String, artist: String): Pair<GenreProfile, List<com.scrobblestats.app.domain.SubGenre>> {
        tags.ensureTags(apiKey, listOf(artist))
        val cached = tags.cachedTags(listOf(artist))
        val p = TagRepository.profile(cached, mapOf(artist to 1L))
        val subs = TagRepository.subGenres(cached, mapOf(artist to 1L), perGenre = 4).values.flatten().sortedByDescending { it.share }.take(6)
        return p to subs
    }

    // ---------------------------------------------------------------- year in review extras

    suspend fun yearExtras(year: Int, apiKey: String?, withGenres: Boolean): YearExtras {
        val from = LocalDate.of(year, 1, 1).atStartOfDay(zone).toEpochSecond()
        val to = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toEpochSecond()
        val prevFrom = LocalDate.of(year - 1, 1, 1).atStartOfDay(zone).toEpochSecond()
        val coverage = coverage(from)
        val prevCovered = coverage(prevFrom).complete

        val top = dao.topArtists(from, to, 300).map { RankedItem(ItemKind.ARTIST, it.name, null, it.plays, null) }
        val ranked = if (prevCovered) {
            val prev = dao.topArtists(prevFrom, from, 2000).map { RankedItem(ItemKind.ARTIST, it.name, null, it.plays, null) }
            StatsRepository.withRankDeltas(top.take(50), prev)
        } else emptyList()
        val climber = biggestClimber(ranked)
        val discovery = if (coverage.fullHistory) dao.topNewArtists(from, to, 1).firstOrNull()?.let { RankedItem(ItemKind.ARTIST, it.name, null, it.plays, null) } else null
        val rediscovered = if (coverage.fullHistory) {
            val lastYear = dao.artistsBetween(prevFrom, from).map { it.lowercase() }.toSet()
            val before = dao.artistsBetween(0, prevFrom).map { it.lowercase() }.toSet()
            rediscovered(top, lastYear, before).take(5)
        } else emptyList()
        val months = IntArray(12).also { arr -> dao.perMonth(from, to).forEach { r -> r.k.toIntOrNull()?.takeIf { it in 1..12 }?.let { arr[it - 1] = r.c } } }
        val varied = IntArray(12).also { arr -> dao.distinctArtistsPerMonth(from, to).forEach { r -> r.k.toIntOrNull()?.takeIf { it in 1..12 }?.let { arr[it - 1] = r.c } } }
        val total = months.sum().toLong()
        val newShare = if (coverage.fullHistory && total > 0) dao.playsOfNewArtists(from, to).toDouble() / total else null

        var genres: GenreProfile? = null
        val quarters = ArrayList<GenreProfile?>()
        if (withGenres && apiKey != null && top.isNotEmpty()) {
            val quarterTops = (0 until 4).map { q ->
                val qf = LocalDate.of(year, q * 3 + 1, 1).atStartOfDay(zone).toEpochSecond()
                val qt = LocalDate.of(year, q * 3 + 1, 1).plusMonths(3).atStartOfDay(zone).toEpochSecond()
                dao.topArtists(qf, qt, ARTISTS_PER_BUCKET).associate { it.name to it.plays }
            }
            val names = (top.take(100).map { it.name } + quarterTops.flatMap { it.keys }).distinct()
            runCatching {
                tags.ensureTags(apiKey, names)
                val cached = tags.cachedTags(names)
                genres = TagRepository.profile(cached, top.take(100).associate { it.name to it.plays })
                quarterTops.forEach { m -> quarters += if (m.isEmpty()) null else TagRepository.profile(cached, m) }
            }
        }
        return YearExtras(
            genres = genres, quarters = quarters, biggestClimber = climber,
            climberRank = climber?.let { c -> ranked.indexOf(c) + 1 }, biggestDiscovery = discovery,
            rediscovered = rediscovered,
            mostActiveMonth = months.indices.maxByOrNull { months[it] }?.takeIf { months[it] > 0 },
            mostVariedMonth = varied.indices.maxByOrNull { varied[it] }?.takeIf { varied[it] > 0 },
            variedMonthArtists = varied.maxOrNull() ?: 0,
            newArtistShare = newShare,
            listening = listeningTime(from, to),
            coverage = coverage,
        )
    }

    /** Copies track lengths already in the song info cache (Deezer, Last.fm) into the length table – once. */
    suspend fun importLengthsFromCache(cache: com.scrobblestats.app.data.local.InfoCacheDao) {
        val now = System.currentTimeMillis()
        for (src in listOf(TrackInfoRepository.SRC_LASTFM, TrackInfoRepository.SRC_DEEZER)) {
            runCatching { cache.all(src) }.getOrDefault(emptyList()).forEach { e ->
                val sec = when (src) {
                    TrackInfoRepository.SRC_DEEZER -> TrackInfoRepository.decodeDeezer(e.json)?.track?.durationSec
                    else -> TrackInfoRepository.decodeLastFm(e.json)?.durationSec
                } ?: return@forEach
                val parts = e.key.split("\u0000")
                if (parts.size == 2 && sec in 31..3600) runCatching { lengths.put(TrackLengthEntity(parts[0], parts[1], sec, src, now)) }
            }
        }
    }

    private fun day(uts: Long) = Instant.ofEpochSecond(uts).atZone(zone).toLocalDate()

    private fun bucketStart(uts: Long, bucket: Bucket): Long {
        val d = day(uts)
        val start = if (bucket == Bucket.WEEK) d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) else d.withDayOfMonth(1)
        return start.atStartOfDay(zone).toEpochSecond()
    }

    /** 'YYYY-MM', 'YYYY-Qn' or 'YYYY' → start of that bucket. */
    private fun bucketKeyStart(k: String): Long {
        val d = when {
            k.length == 7 && k[4] == '-' && k[5] != 'Q' -> YearMonth.parse(k).atDay(1)
            k.contains("Q") -> LocalDate.of(k.take(4).toInt(), (k.substringAfter("Q").toInt() - 1) * 3 + 1, 1)
            else -> LocalDate.of(k.take(4).toInt(), 1, 1)
        }
        return d.atStartOfDay(zone).toEpochSecond()
    }

    companion object {
        private const val ARTISTS_PER_BUCKET = 30
        private const val ARTISTS_OVERALL = 100
        private const val MAX_TAG_ARTISTS = 400
        /** Used when no track length is known (and too few are known for an own average). */
        const val DEFAULT_LENGTH_SEC = 210

        fun averageLength(known: Collection<Int>): Int =
            if (known.size >= 20) known.average().toInt().coerceIn(60, 900) else DEFAULT_LENGTH_SEC

        /** Pure – unit tested. (artist key, track key, plays) + known lengths → listening time. */
        fun listeningTime(plays: List<Triple<String, String, Long>>, known: Map<String, TrackLengthEntity>): ListeningTime {
            val avg = averageLength(known.values.map { it.seconds })
            var sec = 0L; var knownPlays = 0L; var total = 0L
            plays.forEach { (a, t, c) ->
                total += c
                val len = known[a + "\u0000" + t]?.seconds
                if (len != null) { knownPlays += c; sec += len.toLong() * c } else sec += avg.toLong() * c
            }
            return ListeningTime(sec, knownPlays, total, avg)
        }

        /**
         * Pure – unit tested. Splits time-ordered scrobbles into sessions: a new one starts when the
         * pause after the end of the previous track (start + length) is longer than [gapSec].
         */
        fun buildSessions(rows: List<SessionRow>, gapSec: Long, lengthOf: (SessionRow) -> Int): List<ListeningSession> {
            val out = ArrayList<ListeningSession>()
            var cur = ArrayList<SessionRow>()
            var curEnd = 0L
            fun flush() {
                if (cur.isEmpty()) return
                val artists = cur.groupingBy { it.artist.lowercase() }.eachCount()
                out += ListeningSession(
                    startUts = cur.first().uts, endUts = curEnd, plays = cur.size, artists = artists.size,
                    albums = cur.filter { it.album.isNotBlank() }.map { it.artist.lowercase() + "\u0000" + it.album.lowercase() }.toSet().size,
                    topArtist = artists.maxByOrNull { it.value }?.key?.let { k -> cur.first { it.artist.lowercase() == k }.artist },
                )
                cur = ArrayList()
            }
            for (r in rows) {
                if (cur.isNotEmpty() && r.uts - curEnd > gapSec) flush()
                cur += r
                curEnd = maxOf(curEnd.takeIf { cur.size > 1 } ?: 0L, r.uts + lengthOf(r))
            }
            flush()
            return out
        }

        /** Pure – unit tested. The artist that climbed most places (needs a previous rank). */
        fun biggestClimber(ranked: List<RankedItem>): RankedItem? =
            ranked.mapIndexedNotNull { i, it -> it.prevRank?.let { p -> it to (p - (i + 1)) } }
                .filter { it.second > 0 }.maxByOrNull { it.second }?.first

        /** Pure – unit tested. Played this year, not last year, but at some time before. */
        fun rediscovered(top: List<RankedItem>, lastYear: Set<String>, before: Set<String>): List<RankedItem> =
            top.filter { val k = it.name.lowercase(); k !in lastYear && k in before }

        /** Pure – unit tested. Change of each genre's share between the first and the last third. */
        fun trendOf(points: List<GenrePoint>): Pair<Pair<Genre, Double>?, Pair<Genre, Double>?> {
            val used = points.filter { it.shares.isNotEmpty() }
            if (used.size < 2) return null to null
            val n = maxOf(1, used.size / 3)
            fun avg(list: List<GenrePoint>, g: Genre) = list.sumOf { it.share(g) } / list.size
            val first = used.take(n); val last = used.takeLast(n)
            val deltas = Genre.entries.map { it to (avg(last, it) - avg(first, it)) }
            return deltas.filter { it.second > 0.005 }.maxByOrNull { it.second } to deltas.filter { it.second < -0.005 }.minByOrNull { it.second }
        }
    }
}

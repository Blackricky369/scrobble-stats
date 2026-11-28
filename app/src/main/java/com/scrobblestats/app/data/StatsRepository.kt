package com.scrobblestats.app.data

import com.scrobblestats.app.data.local.KeyCount
import com.scrobblestats.app.data.local.NameCount
import com.scrobblestats.app.data.local.ScrobbleDao
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.domain.Bucket
import com.scrobblestats.app.domain.Credentials
import com.scrobblestats.app.domain.DataSource
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.Kpis
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.domain.TimelinePoint
import com.scrobblestats.app.domain.UserProfile
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Builds a [StatsSnapshot] for a [Period]. If the local Room mirror covers the whole
 * period, everything is computed offline (exact, fast). Otherwise the Last.fm API is used:
 * period top charts for the standard ranges and the weekly chart endpoints (arbitrary
 * from/to window) for 60 days and 9 months.
 */
class StatsRepository(
    private val dao: ScrobbleDao,
    private val client: LastFmClient,
    private val settings: SettingsRepository,
) {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    suspend fun load(period: Period, creds: Credentials, profile: UserProfile?): StatsSnapshot {
        val now = System.currentTimeMillis() / 1000
        val from = period.fromUts(now)
        val markers = settings.currentMarkers()
        val oldest = dao.oldestUts()
        val localCovers = markers.fullHistory || (period != Period.ALL && oldest != null && oldest <= from)
        return if (localCovers) local(period, from, now, profile, markers.fullHistory)
        else remote(period, from, now, creds, profile)
    }

    // ---------------------------------------------------------------- local

    private suspend fun local(period: Period, from: Long, now: Long, profile: UserProfile?, full: Boolean): StatsSnapshot {
        val scrobbles = dao.countSince(from)
        val artists = dao.distinctArtists(from)
        val newArtists = if (full && period != Period.ALL) dao.newArtistsSince(from) else null
        val kpis = Kpis(
            scrobbles = scrobbles,
            avgPerDay = scrobbles / periodDays(period, now, profile, dao.oldestUts()),
            artists = artists,
            discoveryRate = newArtists?.let { if (artists > 0) it.toDouble() / artists else 0.0 },
            newArtists = newArtists,
            albums = dao.distinctAlbums(from),
            tracks = dao.distinctTracks(from),
        )
        val (bucket, timeline) = timeline(period, from, now, dao.perDay(from), profile)
        return StatsSnapshot(
            period = period,
            source = DataSource.LOCAL,
            kpis = kpis,
            topArtists = dao.topArtists(from, LIMIT).map { it.toRanked(ItemKind.ARTIST) },
            topAlbums = dao.topAlbums(from, LIMIT).map { it.toRanked(ItemKind.ALBUM) },
            topTracks = dao.topTracks(from, LIMIT).map { it.toRanked(ItemKind.TRACK) },
            timeline = timeline,
            bucket = bucket,
            hourly = hours(dao.perHour(from)),
            weekday = weekdays(dao.perWeekday(from)),
            rhythmFromLocal = true,
        )
    }

    // ---------------------------------------------------------------- remote

    private suspend fun remote(period: Period, from: Long, now: Long, creds: Credentials, profile: UserProfile?): StatsSnapshot = coroutineScope {
        val key = creds.apiKey
        val user = creds.username
        val artists: List<RankedItem>
        val albums: List<RankedItem>
        val tracks: List<RankedItem>
        val kpis: Kpis

        if (period.apiPeriod != null) {
            val a = async { client.topArtists(key, user, period.apiPeriod, API_LIMIT) }
            val b = async { client.topAlbums(key, user, period.apiPeriod, API_LIMIT) }
            val t = async { client.topTracks(key, user, period.apiPeriod, API_LIMIT) }
            val count = async {
                if (period == Period.ALL) profile?.playcount ?: client.userInfo(key, user).playcount
                else client.scrobbleCount(key, user, from, now)
            }
            val ap = a.await(); val bp = b.await(); val tp = t.await()
            artists = ap.items; albums = bp.items; tracks = tp.items
            val scrobbles = count.await()
            kpis = Kpis(
                scrobbles = scrobbles,
                avgPerDay = scrobbles / periodDays(period, now, profile, dao.oldestUts()),
                artists = if (period == Period.ALL && profile != null) profile.artistCount else ap.total,
                discoveryRate = null, newArtists = null,
                albums = if (period == Period.ALL && profile != null) profile.albumCount else bp.total,
                tracks = if (period == Period.ALL && profile != null) profile.trackCount else tp.total,
            )
        } else {
            // 60 days / 9 months: exact window via weekly chart endpoints
            val a = async { client.weeklyArtistChart(key, user, from, now) }
            val b = async { client.weeklyAlbumChart(key, user, from, now) }
            val t = async { client.weeklyTrackChart(key, user, from, now) }
            artists = a.await(); tracks = t.await()
            albums = withCovers(key, b.await())
            val scrobbles = artists.sumOf { it.plays }
            kpis = Kpis(
                scrobbles = scrobbles,
                avgPerDay = scrobbles / periodDays(period, now, profile, dao.oldestUts()),
                artists = artists.size.toLong(),
                discoveryRate = null, newArtists = null,
                albums = albums.size.toLong(),
                tracks = tracks.size.toLong(),
            )
        }

        // Curves & rhythm come from whatever local history is already synced.
        val hasLocal = dao.countSince(from) > 0
        val (bucket, timeline) = timeline(period, from, now, dao.perDay(from), profile)
        StatsSnapshot(
            period = period,
            source = DataSource.API,
            kpis = kpis,
            topArtists = artists,
            topAlbums = albums,
            topTracks = tracks,
            timeline = timeline,
            bucket = bucket,
            hourly = hours(dao.perHour(from)),
            weekday = weekdays(dao.perWeekday(from)),
            rhythmFromLocal = hasLocal,
        )
    }

    /** Weekly album charts carry no artwork – take it from the local mirror or album.getInfo. */
    private suspend fun withCovers(key: String, albums: List<RankedItem>): List<RankedItem> = coroutineScope {
        albums.mapIndexed { i, album ->
            async {
                if (album.imageUrl != null) return@async album
                val artist = album.subtitle ?: return@async album
                val img = dao.albumImage(artist, album.name) ?: if (i < 24) client.albumImage(key, artist, album.name) else null
                album.copy(imageUrl = img)
            }
        }.awaitAll()
    }

    // ---------------------------------------------------------------- helpers

    /** Days in the period, capped to the account age so young accounts get a fair average. */
    private fun periodDays(period: Period, now: Long, profile: UserProfile?, oldestLocal: Long?): Double {
        val start = listOfNotNull(profile?.registeredUts?.takeIf { it > 0 }, oldestLocal).minOrNull()
        val accountDays = start?.let { ((now - it) / 86_400.0).coerceAtLeast(1.0) }
        val days = period.days?.toDouble()
        return when {
            days == null -> accountDays ?: 1.0
            accountDays == null -> days
            else -> minOf(days, accountDays)
        }
    }

    private fun timeline(period: Period, from: Long, now: Long, rows: List<KeyCount>, profile: UserProfile?): Pair<Bucket, List<TimelinePoint>> {
        val perDay = rows.mapNotNull { r -> runCatching { LocalDate.parse(r.k) to r.c }.getOrNull() }.toMap()
        val today = LocalDate.now(zone)
        val start: LocalDate = if (from > 0) Instant.ofEpochSecond(from).atZone(zone).toLocalDate()
        else listOfNotNull(
            perDay.keys.minOrNull(),
            profile?.registeredUts?.takeIf { it > 0 }?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDate() },
        ).minOrNull() ?: today.minusDays(30)

        val days = period.days ?: Int.MAX_VALUE
        val bucket = when {
            days <= 90 -> Bucket.DAY
            days <= 365 -> Bucket.WEEK
            else -> Bucket.MONTH
        }
        val keyOf: (LocalDate) -> LocalDate = when (bucket) {
            Bucket.DAY -> { d -> d }
            Bucket.WEEK -> { d -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
            Bucket.MONTH -> { d -> d.withDayOfMonth(1) }
        }
        val step: (LocalDate) -> LocalDate = when (bucket) {
            Bucket.DAY -> { d -> d.plusDays(1) }
            Bucket.WEEK -> { d -> d.plusWeeks(1) }
            Bucket.MONTH -> { d -> d.plusMonths(1) }
        }
        val sums = HashMap<LocalDate, Int>()
        perDay.forEach { (d, c) -> sums.merge(keyOf(d), c, Int::plus) }
        val points = ArrayList<TimelinePoint>()
        var cur = keyOf(start)
        val end = keyOf(today)
        while (!cur.isAfter(end)) {
            points += TimelinePoint(cur.atStartOfDay(zone).toEpochSecond(), sums[cur] ?: 0)
            cur = step(cur)
        }
        return bucket to points
    }

    private fun hours(rows: List<KeyCount>) = IntArray(24).also { arr ->
        rows.forEach { r -> r.k.toIntOrNull()?.takeIf { it in 0..23 }?.let { arr[it] = r.c } }
    }

    /** SQLite %w: 0 = Sunday … 6 = Saturday → index 0 = Monday … 6 = Sunday */
    private fun weekdays(rows: List<KeyCount>) = IntArray(7).also { arr ->
        rows.forEach { r -> r.k.toIntOrNull()?.takeIf { it in 0..6 }?.let { arr[(it + 6) % 7] = r.c } }
    }

    private fun NameCount.toRanked(kind: ItemKind) = RankedItem(kind, name, sub, plays, image?.takeIf { it.isNotBlank() })

    companion object {
        private const val LIMIT = 1000
        private const val API_LIMIT = 500
    }
}

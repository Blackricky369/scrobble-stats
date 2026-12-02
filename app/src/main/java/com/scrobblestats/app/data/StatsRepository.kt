package com.scrobblestats.app.data

import com.scrobblestats.app.data.local.KeyCount
import com.scrobblestats.app.data.local.NameCount
import com.scrobblestats.app.data.local.ScrobbleDao
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.domain.Bucket
import com.scrobblestats.app.domain.Credentials
import com.scrobblestats.app.domain.DataSource
import com.scrobblestats.app.domain.ItemDetail
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.KpiBase
import com.scrobblestats.app.domain.Kpis
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.domain.TimeRange
import com.scrobblestats.app.domain.TimelinePoint
import com.scrobblestats.app.domain.UserProfile
import com.scrobblestats.app.domain.YearReview
import com.scrobblestats.app.domain.Compatibility
import com.scrobblestats.app.domain.GenreProfile
import com.scrobblestats.app.domain.Milestone
import com.scrobblestats.app.domain.Streaks
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Builds statistics for a [TimeRange]. If the local Room mirror covers the whole range,
 * everything is computed offline (exact, fast, with comparison to the previous window).
 * Otherwise the Last.fm API is used: period top charts for the standard ranges and the
 * weekly chart endpoints (arbitrary from/to window) for 60 days, 9 months and custom ranges.
 */
class StatsRepository(
    private val dao: ScrobbleDao,
    private val client: LastFmClient,
    private val settings: SettingsRepository,
) {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun rangeFor(period: Period, nowSec: Long = System.currentTimeMillis() / 1000): TimeRange =
        TimeRange(period, period.fromUts(nowSec), nowSec + 1)

    /**
     * @param useLocal false for other users' profiles: never touch the own local database.
     */
    suspend fun load(range: TimeRange, creds: Credentials, profile: UserProfile?, useLocal: Boolean = true): StatsSnapshot {
        if (!useLocal) return remote(range, creds, profile, useLocal = false)
        val markers = settings.currentMarkers()
        // While the parallel sync runs, old slices may already be loaded while the middle is still
        // missing – so only trust the range the sync reports as gap-free.
        val oldest = if (markers.fullHistory) dao.oldestUts() else markers.oldestUts.takeIf { it > 0 }
        val localCovers = markers.fullHistory || (range.period != Period.ALL && oldest != null && oldest <= range.fromUts)
        return if (localCovers) local(range, profile, markers.fullHistory, oldest)
        else remote(range, creds, profile, useLocal = true)
    }

    // ---------------------------------------------------------------- local

    private suspend fun local(range: TimeRange, profile: UserProfile?, full: Boolean, oldest: Long?): StatsSnapshot {
        val (from, to) = range.fromUts to range.toUts
        val scrobbles = dao.countBetween(from, to)
        val artists = dao.distinctArtists(from, to)
        val newArtists = if (full && range.period != Period.ALL) dao.newArtistsBetween(from, to) else null

        // previous window of equal length – only when the local mirror covers it
        val (prevFrom, prevTo) = previousWindow(range)
        // Only compare when listening data exists before the range (otherwise everything would be "new").
        val comparable = range.period != Period.ALL && prevFrom >= 0 && oldest != null && oldest < from &&
            (full || oldest <= prevFrom)
        val previous = if (comparable) KpiBase(
            scrobbles = dao.countBetween(prevFrom, prevTo),
            artists = dao.distinctArtists(prevFrom, prevTo),
            albums = dao.distinctAlbums(prevFrom, prevTo),
            tracks = dao.distinctTracks(prevFrom, prevTo),
        ) else null

        val kpis = Kpis(
            scrobbles = scrobbles,
            avgPerDay = scrobbles / effectiveDays(range, profile, oldest),
            artists = artists,
            discoveryRate = newArtists?.let { if (artists > 0) it.toDouble() / artists else 0.0 },
            newArtists = newArtists,
            albums = dao.distinctAlbums(from, to),
            tracks = dao.distinctTracks(from, to),
            previous = previous,
        )

        var topArtists = dao.topArtists(from, to, LIMIT).map { it.toRanked(ItemKind.ARTIST) }
        var topAlbums = dao.topAlbums(from, to, LIMIT).map { it.toRanked(ItemKind.ALBUM) }
        var topTracks = dao.topTracks(from, to, LIMIT).map { it.toRanked(ItemKind.TRACK) }
        if (comparable) {
            topArtists = withRankDeltas(topArtists, dao.topArtists(prevFrom, prevTo, PREV_LIMIT).map { it.toRanked(ItemKind.ARTIST) })
            topAlbums = withRankDeltas(topAlbums, dao.topAlbums(prevFrom, prevTo, PREV_LIMIT).map { it.toRanked(ItemKind.ALBUM) })
            topTracks = withRankDeltas(topTracks, dao.topTracks(prevFrom, prevTo, PREV_LIMIT).map { it.toRanked(ItemKind.TRACK) })
        }

        val (bucket, timeline) = timeline(range, dao.perDay(from, to), profile)
        return StatsSnapshot(
            range = range,
            source = DataSource.LOCAL,
            kpis = kpis,
            topArtists = topArtists,
            topAlbums = topAlbums,
            topTracks = topTracks,
            timeline = timeline,
            bucket = bucket,
            hourly = hours(dao.perHour(from, to)),
            weekday = weekdays(dao.perWeekday(from, to)),
            rhythmFromLocal = true,
        )
    }

    /**
     * The window a range is compared with: the same length right before it – for "this month" the
     * same days at the start of the previous month (1–2 Dec vs. 1–2 Nov).
     */
    fun previousWindow(range: TimeRange): Pair<Long, Long> = previousWindow(range, zone)

    // ---------------------------------------------------------------- remote

    private suspend fun remote(range: TimeRange, creds: Credentials, profile: UserProfile?, useLocal: Boolean): StatsSnapshot = coroutineScope {
        val key = creds.apiKey
        val user = creds.username
        val period = range.period
        val (from, to) = range.fromUts to range.toUts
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
                else client.scrobbleCount(key, user, from, to)
            }
            val ap = a.await(); val bp = b.await(); val tp = t.await()
            artists = ap.items; albums = bp.items; tracks = tp.items
            val scrobbles = count.await()
            kpis = Kpis(
                scrobbles = scrobbles,
                avgPerDay = scrobbles / effectiveDays(range, profile, null),
                artists = if (period == Period.ALL && profile != null) profile.artistCount else ap.total,
                discoveryRate = null, newArtists = null,
                albums = if (period == Period.ALL && profile != null) profile.albumCount else bp.total,
                tracks = if (period == Period.ALL && profile != null) profile.trackCount else tp.total,
            )
        } else {
            // 60 days / 9 months / custom: exact window via weekly chart endpoints
            val a = async { client.weeklyArtistChart(key, user, from, to) }
            val b = async { client.weeklyAlbumChart(key, user, from, to) }
            val t = async { client.weeklyTrackChart(key, user, from, to) }
            artists = a.await(); tracks = t.await()
            albums = withCovers(key, b.await(), useLocal)
            val scrobbles = artists.sumOf { it.plays }
            kpis = Kpis(
                scrobbles = scrobbles,
                avgPerDay = scrobbles / effectiveDays(range, profile, null),
                artists = artists.size.toLong(),
                discoveryRate = null, newArtists = null,
                albums = albums.size.toLong(),
                tracks = tracks.size.toLong(),
            )
        }

        // Curves & rhythm come from whatever own local history is already synced – only from where it
        // is gap-free, so days not loaded yet never look like days without listening.
        val markers = if (useLocal) settings.currentMarkers() else null
        val syncedFrom = markers?.let { m -> if (m.fullHistory) dao.oldestUts() else m.oldestUts.takeIf { it > 0 } }
        val curveFrom = if (useLocal && syncedFrom != null && syncedFrom > from) syncedFrom else from
        val hasCurve = useLocal && syncedFrom != null
        val perDay = if (hasCurve) dao.perDay(curveFrom, to) else emptyList()
        val (bucket, timeline) = timeline(range, perDay, profile)
        StatsSnapshot(
            range = range,
            source = DataSource.API,
            kpis = kpis,
            topArtists = artists,
            topAlbums = albums,
            topTracks = tracks,
            timeline = timeline,
            bucket = bucket,
            hourly = if (hasCurve) hours(dao.perHour(curveFrom, to)) else IntArray(24),
            weekday = if (hasCurve) weekdays(dao.perWeekday(curveFrom, to)) else IntArray(7),
            rhythmFromLocal = hasCurve && perDay.isNotEmpty(),
            curveFromUts = if (useLocal) (if (hasCurve) curveFrom.takeIf { it > from } else to) else null,
        )
    }

    /** Weekly album charts carry no artwork – take it from the local mirror or album.getInfo. */
    private suspend fun withCovers(key: String, albums: List<RankedItem>, useLocal: Boolean): List<RankedItem> = coroutineScope {
        albums.mapIndexed { i, album ->
            async {
                if (album.imageUrl != null) return@async album
                val artist = album.subtitle ?: return@async album
                val local = if (useLocal) dao.albumImage(artist, album.name) else null
                val img = local ?: if (i < 24) client.albumImage(key, artist, album.name) else null
                album.copy(imageUrl = img)
            }
        }.awaitAll()
    }

    // ---------------------------------------------------------------- detail pages

    suspend fun detail(
        kind: ItemKind, name: String, artist: String?, range: TimeRange,
        apiKey: String, username: String, lang: String,
    ): ItemDetail {
        val a = if (kind == ItemKind.ARTIST) name else artist.orEmpty()
        val album = if (kind == ItemKind.ALBUM) name else ""
        val track = if (kind == ItemKind.TRACK) name else ""
        val summary = dao.itemSummary(a, album, track)
        val perDay = dao.itemPerDay(a, album, track)
        val now = System.currentTimeMillis() / 1000
        val start = summary.firstUts ?: range.fromUts
        val (bucket, timeline) = timelineFor(
            Instant.ofEpochSecond(start).atZone(zone).toLocalDate(),
            LocalDate.now(zone),
            bucketForSpan((now - start) / 86_400),
            perDay,
        )
        val info = runCatching { client.itemInfo(apiKey, kind, name, artist, username, lang) }.getOrNull()
        return ItemDetail(
            kind = kind,
            name = name,
            artist = artist.takeIf { kind != ItemKind.ARTIST },
            album = null,
            imageUrl = if (kind == ItemKind.ARTIST) null else dao.itemImage(a, album, track) ?: info?.second,
            plays = summary.plays,
            firstUts = summary.firstUts,
            lastUts = summary.lastUts,
            playsInRange = dao.itemCountBetween(a, album, track, range.fromUts, range.toUts),
            timeline = timeline,
            bucket = bucket,
            topTracks = when (kind) {
                ItemKind.ARTIST -> dao.tracksOf(a, "", 50).map { it.toRanked(ItemKind.TRACK).copy(subtitle = a) }
                ItemKind.ALBUM -> dao.tracksOf(a, album, 100).map { it.toRanked(ItemKind.TRACK).copy(subtitle = a) }
                ItemKind.TRACK -> emptyList()
            },
            topAlbums = if (kind == ItemKind.ARTIST) dao.albumsOf(a, 30).map { it.toRanked(ItemKind.ALBUM) } else emptyList(),
            info = info?.first,
        )
    }

    // ---------------------------------------------------------------- year in review

    suspend fun availableYears(): List<Int> {
        val oldest = dao.oldestUts() ?: return emptyList()
        val first = Instant.ofEpochSecond(oldest).atZone(zone).year
        val last = LocalDate.now(zone).year
        return (last downTo first).toList()
    }

    suspend fun yearReview(year: Int): YearReview {
        val from = LocalDate.of(year, 1, 1).atStartOfDay(zone).toEpochSecond()
        val to = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toEpochSecond()
        val scrobbles = dao.countBetween(from, to)
        val months = IntArray(12).also { arr ->
            dao.perMonth(from, to).forEach { r -> r.k.toIntOrNull()?.takeIf { it in 1..12 }?.let { arr[it - 1] = r.c } }
        }
        return YearReview(
            year = year,
            scrobbles = scrobbles,
            activeDays = dao.perDay(from, to).size,
            estimatedHours = Math.round(scrobbles * AVG_TRACK_MINUTES / 60.0),
            artists = dao.distinctArtists(from, to),
            tracks = dao.distinctTracks(from, to),
            newArtists = dao.newArtistsBetween(from, to),
            topArtists = dao.topArtists(from, to, 50).map { it.toRanked(ItemKind.ARTIST) },
            topTracks = dao.topTracks(from, to, 5).map { it.toRanked(ItemKind.TRACK) },
            topAlbums = dao.topAlbums(from, to, 5).map { it.toRanked(ItemKind.ALBUM) },
            topNewArtist = dao.topNewArtists(from, to, 1).firstOrNull()?.name,
            months = months,
            topGenres = emptyList(),
        )
    }

    // ---------------------------------------------------------------- streaks & milestones

    /** Listening streaks and milestone scrobbles from the local history (needs the full history). */
    suspend fun streaks(): Streaks? {
        if (!settings.currentMarkers().fullHistory) return null
        val total = dao.count()
        if (total == 0L) return null
        val days = dao.perDay(0, System.currentTimeMillis() / 1000 + 1)
            .mapNotNull { runCatching { LocalDate.parse(it.k) }.getOrNull() }.toSortedSet()
        val (current, longest, longestEnd) = streakStats(days, LocalDate.now(zone))
        val milestones = MILESTONES.filter { it <= total }.mapNotNull { n ->
            dao.nth(n - 1)?.let { Milestone(n, it.track, it.artist, it.uts) }
        }
        return Streaks(
            current = current, longest = longest,
            longestEndUts = longestEnd?.atStartOfDay(zone)?.toEpochSecond(),
            activeDays = days.size, milestones = milestones,
            nextMilestone = MILESTONES.firstOrNull { it > total }, total = total,
        )
    }

    // ---------------------------------------------------------------- 1.4: on this day, streak page, weekly report

    /** Scrobbles on today's calendar date in every earlier year with data. */
    suspend fun onThisDay(today: LocalDate = LocalDate.now(zone)): List<com.scrobblestats.app.domain.OnThisDay> {
        val oldest = dao.oldestUts() ?: return emptyList()
        val firstYear = Instant.ofEpochSecond(oldest).atZone(zone).year
        return (1..(today.year - firstYear)).mapNotNull { ago ->
            val day = runCatching { today.minusYears(ago.toLong()) }.getOrNull() ?: return@mapNotNull null
            val from = day.atStartOfDay(zone).toEpochSecond()
            val to = day.plusDays(1).atStartOfDay(zone).toEpochSecond()
            val count = dao.countBetween(from, to)
            if (count == 0L) null
            else com.scrobblestats.app.domain.OnThisDay(ago, from, count, dao.topTracks(from, to, 3).map { it.toRanked(ItemKind.TRACK) })
        }
    }

    /** Everything for the streaks & milestones page. */
    suspend fun streakDetails(): com.scrobblestats.app.domain.StreakDetails? {
        val s = streaks() ?: return null
        val today = LocalDate.now(zone)
        val perDay = dao.perDay(0, System.currentTimeMillis() / 1000 + 1)
            .mapNotNull { r -> runCatching { LocalDate.parse(r.k) to r.c }.getOrNull() }.toMap()
        val start = today.minusWeeks(52).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val days = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }
            .map { com.scrobblestats.app.domain.DayCount(it, perDay[it] ?: 0) }.toList()
        val last30 = (0 until 30).sumOf { perDay[today.minusDays(it.toLong())] ?: 0 }
        val avg = last30 / 30.0
        val upcoming = MILESTONES.filter { it > s.total }.take(3).map { n ->
            val remaining = n - s.total
            val eta = if (avg > 0) System.currentTimeMillis() / 1000 + (remaining / avg * 86_400).toLong() else null
            com.scrobblestats.app.domain.MilestoneForecast(n, remaining, eta)
        }
        val hours = hours(dao.perHour(0, System.currentTimeMillis() / 1000 + 1))
        val night = (0..4).sumOf { hours[it] }.toLong()
        val artistsTotal = dao.distinctArtistsTotal()
        val badges = badges(s.longest, s.total, artistsTotal, night, perDay.values.maxOrNull()?.toLong() ?: 0L)
        val artistStreaks = artistStreaks(dao.artistDays(ARTIST_STREAK_ARTISTS).map { it.artist to it.d }, today).take(10)
        return com.scrobblestats.app.domain.StreakDetails(s, days, avg, upcoming, badges, artistStreaks)
    }

    /** Monday–Sunday week containing [day] compared to the week before. */
    suspend fun weekReport(day: LocalDate = LocalDate.now(zone)): com.scrobblestats.app.domain.WeekReport {
        val monday = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val from = monday.atStartOfDay(zone).toEpochSecond()
        val to = monday.plusWeeks(1).atStartOfDay(zone).toEpochSecond()
        val prevFrom = monday.minusWeeks(1).atStartOfDay(zone).toEpochSecond()
        val top = dao.topTracks(from, to, 1).firstOrNull()
        return com.scrobblestats.app.domain.WeekReport(
            scrobbles = dao.countBetween(from, to),
            previous = dao.countBetween(prevFrom, from),
            topArtist = dao.topArtists(from, to, 1).firstOrNull()?.name,
            topTrack = top?.name, topTrackArtist = top?.sub,
            newArtists = if (settings.currentMarkers().fullHistory) dao.newArtistsBetween(from, to) else 0,
            activeDays = dao.perDay(from, to).size,
        )
    }

    suspend fun recent(limit: Int, offset: Int) = dao.recent(limit, offset)

    /** History with filters (date window, artist, album, text) – newest first. */
    suspend fun history(f: com.scrobblestats.app.ui.screens.HistoryFilter, query: String, limit: Int, offset: Int) =
        dao.filtered(f.from ?: 0, f.to ?: Long.MAX_VALUE, f.artist.trim(), f.album.trim(), likePattern(query), limit, offset)

    suspend fun historyCount(f: com.scrobblestats.app.ui.screens.HistoryFilter, query: String) =
        dao.filteredCount(f.from ?: 0, f.to ?: Long.MAX_VALUE, f.artist.trim(), f.album.trim(), likePattern(query))

    /** Same filters, one row per track, most played first. */
    suspend fun historyByCount(f: com.scrobblestats.app.ui.screens.HistoryFilter, query: String, limit: Int, offset: Int): List<RankedItem> =
        dao.filteredByCount(f.from ?: 0, f.to ?: Long.MAX_VALUE, f.artist.trim(), f.album.trim(), likePattern(query), limit, offset)
            .map { RankedItem(ItemKind.TRACK, it.name, it.sub, it.plays, it.image?.takeIf { u -> u.isNotBlank() }) }

    private fun likePattern(query: String): String {
        val q = query.trim()
        return if (q.isEmpty()) "" else "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
    }

    /** Search in the whole local history (artist, album, track). */
    suspend fun search(query: String): Triple<List<RankedItem>, List<RankedItem>, List<RankedItem>> {
        val q = query.trim()
        if (q.length < 2) return Triple(emptyList(), emptyList(), emptyList())
        val pattern = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        fun com.scrobblestats.app.data.local.SearchHit.ranked(kind: ItemKind) = RankedItem(kind, name, sub, plays, image?.takeIf { it.isNotBlank() })
        return Triple(
            dao.searchArtists(pattern, 10).map { it.ranked(ItemKind.ARTIST) },
            dao.searchAlbums(pattern, 10).map { it.ranked(ItemKind.ALBUM) },
            dao.searchTracks(pattern, 50).map { it.ranked(ItemKind.TRACK) },
        )
    }

    // ---------------------------------------------------------------- helpers

    /** Days in the range, capped to the account age so young accounts get a fair average. */
    private fun effectiveDays(range: TimeRange, profile: UserProfile?, oldestLocal: Long?): Double {
        val start = listOfNotNull(profile?.registeredUts?.takeIf { it > 0 }, oldestLocal).minOrNull()
        val from = maxOf(range.fromUts, start ?: range.fromUts)
        return ((range.toUts - from) / 86_400.0).coerceAtLeast(1.0)
    }

    private fun bucketForSpan(days: Long) = when {
        days <= 92 -> Bucket.DAY
        days <= 730 -> Bucket.WEEK
        else -> Bucket.MONTH
    }

    private fun timeline(range: TimeRange, rows: List<KeyCount>, profile: UserProfile?): Pair<Bucket, List<TimelinePoint>> {
        val today = LocalDate.now(zone)
        val end = minOf(today, Instant.ofEpochSecond(range.toUts - 1).atZone(zone).toLocalDate())
        val start: LocalDate = if (range.fromUts > 0) Instant.ofEpochSecond(range.fromUts).atZone(zone).toLocalDate()
        else listOfNotNull(
            rows.firstOrNull()?.let { runCatching { LocalDate.parse(it.k) }.getOrNull() },
            profile?.registeredUts?.takeIf { it > 0 }?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDate() },
        ).minOrNull() ?: today.minusDays(30)
        val bucket = when {
            range.period == Period.ALL -> Bucket.MONTH
            range.period.days != null -> if (range.period.days <= 90) Bucket.DAY else Bucket.WEEK
            else -> bucketForSpan(java.time.temporal.ChronoUnit.DAYS.between(start, end))
        }
        return timelineFor(start, end, bucket, rows)
    }

    private fun timelineFor(start: LocalDate, end: LocalDate, bucket: Bucket, rows: List<KeyCount>): Pair<Bucket, List<TimelinePoint>> {
        val perDay = rows.mapNotNull { r -> runCatching { LocalDate.parse(r.k) to r.c }.getOrNull() }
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
        val last = keyOf(maxOf(start, end))
        while (!cur.isAfter(last)) {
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
        /** Pure – unit tested. */
        fun previousWindow(range: TimeRange, zone: ZoneId): Pair<Long, Long> {
            if (range.period == Period.MONTH) {
                val start = Instant.ofEpochSecond(range.fromUts).atZone(zone).toLocalDate().minusMonths(1)
                val prevFrom = start.atStartOfDay(zone).toEpochSecond()
                return prevFrom to minOf(prevFrom + range.lengthSec, range.fromUts)
            }
            return (range.fromUts - range.lengthSec) to range.fromUts
        }

        private const val ARTIST_STREAK_ARTISTS = 300

        val STREAK_BADGES = listOf(7L, 30L, 100L, 365L)
        val SCROBBLE_BADGES = listOf(1_000L, 10_000L, 100_000L)
        val ARTIST_BADGES = listOf(100L, 1_000L)

        /** Pure – unit tested. Achievements; [nightPlays] = plays between 0 and 5 o'clock, [bestDay] = most plays on one day. */
        fun badges(longest: Int, total: Long, artists: Long, nightPlays: Long, bestDay: Long): List<com.scrobblestats.app.domain.Badge> {
            val b = ArrayList<com.scrobblestats.app.domain.Badge>()
            STREAK_BADGES.forEach { b += com.scrobblestats.app.domain.Badge(com.scrobblestats.app.domain.BadgeKind.STREAK, it, longest >= it, longest.toLong()) }
            SCROBBLE_BADGES.forEach { b += com.scrobblestats.app.domain.Badge(com.scrobblestats.app.domain.BadgeKind.SCROBBLES, it, total >= it, total) }
            ARTIST_BADGES.forEach { b += com.scrobblestats.app.domain.Badge(com.scrobblestats.app.domain.BadgeKind.ARTISTS, it, artists >= it, artists) }
            b += com.scrobblestats.app.domain.Badge(com.scrobblestats.app.domain.BadgeKind.NIGHT, 100, nightPlays >= 100, nightPlays)
            b += com.scrobblestats.app.domain.Badge(com.scrobblestats.app.domain.BadgeKind.DAY, 100, bestDay >= 100, bestDay)
            return b
        }

        /** Pure – unit tested. [rows] = (artist, ISO date) sorted by artist, date. Sorted by longest streak. */
        fun artistStreaks(rows: List<Pair<String, String>>, today: LocalDate): List<com.scrobblestats.app.domain.ArtistStreak> =
            rows.groupBy({ it.first }, { it.second }).mapNotNull { (artist, dates) ->
                val set = dates.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSortedSet()
                if (set.isEmpty()) return@mapNotNull null
                val (current, longest, end) = streakStats(set, today)
                com.scrobblestats.app.domain.ArtistStreak(artist, longest, current, end)
            }.filter { it.longest >= 2 }.sortedWith(compareByDescending<com.scrobblestats.app.domain.ArtistStreak> { it.longest }.thenByDescending { it.current })

        val MILESTONES = listOf(1L, 100, 500, 1_000, 2_500, 5_000, 10_000, 25_000, 50_000, 100_000, 250_000, 500_000, 1_000_000)

        /** Pure – unit tested. Returns (current streak, longest streak, last day of the longest). */
        fun streakStats(days: java.util.SortedSet<LocalDate>, today: LocalDate): Triple<Int, Int, LocalDate?> {
            var current = 0
            var d = if (today in days) today else today.minusDays(1)
            while (d in days) { current++; d = d.minusDays(1) }
            var longest = 0; var run = 0; var prev: LocalDate? = null; var longestEnd: LocalDate? = null
            for (day in days) {
                run = if (prev != null && prev.plusDays(1) == day) run + 1 else 1
                if (run > longest) { longest = run; longestEnd = day }
                prev = day
            }
            return Triple(current, longest, longestEnd)
        }

        /** Below this many scrobbles (top artists) a taste comparison says nothing. */
        const val COMPAT_MIN_PLAYS = 10L

        /** Both sides need some scrobbles and at least one artist with genre tags. */
        fun hasCompatData(artists: List<RankedItem>, profile: GenreProfile): Boolean =
            artists.sumOf { it.plays.coerceAtLeast(0) } >= COMPAT_MIN_PLAYS && profile.shares.values.sum() > 0.0

        /**
         * Pure – unit tested. 60 % genre overlap + 40 % artist overlap (square-rooted, because two
         * people rarely share more than a small part of their artists). Null when one side has too
         * little data – an empty profile would otherwise still score 50 % on genres.
         */
        fun compatibility(
            mineArtists: List<RankedItem>, theirArtists: List<RankedItem>, mine: GenreProfile, theirs: GenreProfile,
        ): Compatibility? {
            if (!hasCompatData(mineArtists, mine) || !hasCompatData(theirArtists, theirs)) return null
            val genreMatch = 1.0 - 0.5 * com.scrobblestats.app.domain.Genre.entries.sumOf { kotlin.math.abs(mine.share(it) - theirs.share(it)) }
            fun shares(list: List<RankedItem>): Map<String, Double> {
                val top = list.filter { it.plays > 0 }.take(100)
                val sum = top.sumOf { it.plays }.toDouble().takeIf { it > 0 } ?: return emptyMap()
                return top.associate { it.name.lowercase() to it.plays / sum }
            }
            val a = shares(mineArtists); val b = shares(theirArtists)
            val common = a.keys.intersect(b.keys)
            val artistMatch = common.sumOf { minOf(a.getValue(it), b.getValue(it)) }
            val display = mineArtists.associateBy { it.name.lowercase() }
            val shared = common.sortedByDescending { minOf(a.getValue(it), b.getValue(it)) }.take(5).map { display[it]?.name ?: it }
            val score = (100 * (0.6 * genreMatch.coerceIn(0.0, 1.0) + 0.4 * kotlin.math.sqrt(artistMatch.coerceIn(0.0, 1.0)))).toInt()
            return Compatibility(score.coerceIn(0, 100), genreMatch, artistMatch, shared, mine, theirs)
        }

        private fun key(item: RankedItem) = "${item.subtitle.orEmpty()}\u0000${item.name}"

        /** Pure – unit tested. */
        fun withRankDeltas(current: List<RankedItem>, previous: List<RankedItem>): List<RankedItem> {
            val prevRanks = HashMap<String, Int>(previous.size * 2)
            previous.forEachIndexed { i, it -> prevRanks.putIfAbsent(key(it), i + 1) }
            return current.map { item ->
                val prev = prevRanks[key(item)]
                item.copy(prevRank = prev, isNew = prev == null && previous.size < PREV_LIMIT)
            }
        }

        private const val LIMIT = 1000
        const val PREV_LIMIT = 5000
        private const val API_LIMIT = 500
        /** Last.fm stores no track durations in scrobbles – estimate for the year review. */
        const val AVG_TRACK_MINUTES = 3.5
    }
}

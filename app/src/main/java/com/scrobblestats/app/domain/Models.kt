package com.scrobblestats.app.domain

import com.scrobblestats.app.R

/** Time ranges offered in the filter chip row. */
enum class Period(val labelRes: Int, val days: Int?, val apiPeriod: String?) {
    D7(R.string.period_7d, 7, "7day"),
    D30(R.string.period_30d, 30, "1month"),
    D60(R.string.period_60d, 60, null),      // weekly chart endpoints / local history
    M3(R.string.period_3m, 90, "3month"),
    M6(R.string.period_6m, 180, "6month"),
    M9(R.string.period_9m, 270, null),       // weekly chart endpoints / local history
    M12(R.string.period_12m, 365, "12month"),
    ALL(R.string.period_all, null, "overall"),
    CUSTOM(R.string.period_custom, null, null);

    /** Inclusive start of the period in unix seconds (0 for all time). Not used for CUSTOM. */
    fun fromUts(nowSec: Long): Long = days?.let { nowSec - it * 86_400L } ?: 0L
}

/** A concrete window [fromUts, toUts) in unix seconds. */
data class TimeRange(val period: Period, val fromUts: Long, val toUts: Long) {
    val lengthSec: Long get() = toUts - fromUts
    val days: Double get() = lengthSec / 86_400.0
}

/** Accent colours (all checked for ≥ 4.5:1 contrast on the dark cards and with black button text). */
enum class AccentScheme(val labelRes: Int, val argb: Long) {
    NEON_BLUE(R.string.accent_blue, 0xFF00A8FF),
    LASTFM_RED(R.string.accent_red, 0xFFFF2A4B),
    VIOLET(R.string.accent_violet, 0xFFA78BFA),
    EMERALD(R.string.accent_emerald, 0xFF10D48E),
    ORANGE(R.string.accent_orange, 0xFFFF8A3D),
    PINK(R.string.accent_pink, 0xFFFF5CA8),
    CYAN(R.string.accent_cyan, 0xFF22D3EE),
    GOLD(R.string.accent_gold, 0xFFFFC233),
}

enum class AppLanguage(val tag: String) { SYSTEM(""), GERMAN("de"), ENGLISH("en") }

data class Credentials(val username: String, val apiKey: String)

data class UserProfile(
    val name: String,
    val realName: String?,
    val imageUrl: String?,
    val country: String?,
    val registeredUts: Long,
    val playcount: Long,
    val artistCount: Long,
    val albumCount: Long,
    val trackCount: Long,
    val url: String?,
)

data class NowPlaying(
    val track: String,
    val artist: String,
    val album: String?,
    val imageUrl: String?,
)

enum class ItemKind { ARTIST, ALBUM, TRACK }

data class RankedItem(
    val kind: ItemKind,
    val name: String,
    val subtitle: String?,   // artist for albums & tracks
    val plays: Long,
    val imageUrl: String?,
    /** Rank in the previous window of the same length, null if not comparable or not present. */
    val prevRank: Int? = null,
    /** True when comparison data exists and the item was not played in the previous window. */
    val isNew: Boolean = false,
)

data class Kpis(
    val scrobbles: Long,
    val avgPerDay: Double,
    val artists: Long,
    /** Share of artists in this period that were heard for the first time ever (0..1), null if unknown. */
    val discoveryRate: Double?,
    val newArtists: Long?,
    val albums: Long,
    val tracks: Long,
    /** Same figures for the previous window of equal length (null when not comparable). */
    val previous: KpiBase? = null,
)

data class KpiBase(val scrobbles: Long, val artists: Long, val albums: Long, val tracks: Long)

data class TimelinePoint(val startUts: Long, val count: Int)

enum class Bucket(val labelRes: Int) { DAY(R.string.bucket_day), WEEK(R.string.bucket_week), MONTH(R.string.bucket_month) }

enum class DataSource { LOCAL, API }

data class StatsSnapshot(
    val range: TimeRange,
    val source: DataSource,
    val kpis: Kpis,
    val topArtists: List<RankedItem>,
    val topAlbums: List<RankedItem>,
    val topTracks: List<RankedItem>,
    val timeline: List<TimelinePoint>,
    val bucket: Bucket,
    val hourly: IntArray,     // 0..23
    val weekday: IntArray,    // 0 = Monday .. 6 = Sunday
    val rhythmFromLocal: Boolean,
    val generatedAt: Long = System.currentTimeMillis(),
) {
    val period: Period get() = range.period
}

enum class SyncPhase { IDLE, CONNECTING, NEW_SCROBBLES, HISTORY }

data class SyncStatus(
    val running: Boolean = false,
    val phase: SyncPhase = SyncPhase.IDLE,
    val page: Int = 0,
    val localCount: Long = 0,
    val remoteTotal: Long = 0,
    val fullHistory: Boolean = false,
    val lastSyncMs: Long = 0,
    val error: String? = null,
) {
    val progress: Float
        get() = if (remoteTotal <= 0) 0f else (localCount.toFloat() / remoteTotal).coerceIn(0f, 1f)
}

data class TagWord(
    val label: String,
    val weight: Double,
    /** Share of the total tag weight (0..1). */
    val share: Double,
    /** Artists contributing most to this tag. */
    val topArtists: List<String>,
)

data class TagCloud(val words: List<TagWord>, val artistsUsed: Int, val artistsTotal: Int)

data class TagUi(
    val cloud: TagCloud? = null,
    val loading: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val error: String? = null,
)

/** Everything shown on an artist / album / track detail page. */
data class ItemDetail(
    val kind: ItemKind,
    val name: String,
    val artist: String?,
    val album: String?,
    val imageUrl: String?,
    val plays: Long,
    val firstUts: Long?,
    val lastUts: Long?,
    val playsInRange: Long,
    val timeline: List<TimelinePoint>,
    val bucket: Bucket,
    val topTracks: List<RankedItem>,
    val topAlbums: List<RankedItem>,
    val info: ItemInfo?,
)

/** Optional metadata from Last.fm (*.getInfo). */
data class ItemInfo(
    val listeners: Long?,
    val globalPlaycount: Long?,
    val tags: List<String>,
    val summary: String?,
    val url: String?,
)

/** Year in review. */
data class YearReview(
    val year: Int,
    val scrobbles: Long,
    val activeDays: Int,
    val estimatedHours: Long,
    val artists: Long,
    val tracks: Long,
    val newArtists: Long,
    val topArtists: List<RankedItem>,
    val topTracks: List<RankedItem>,
    val topAlbums: List<RankedItem>,
    val topNewArtist: String?,
    val months: IntArray,          // 0 = January
    val topGenres: List<String>,
)

/** Eight broad genres for the radar chart; fine-grained Last.fm tags are mapped onto them. */
enum class Genre(val labelRes: Int) {
    ROCK(R.string.genre_rock), METAL(R.string.genre_metal), POP(R.string.genre_pop), HIPHOP(R.string.genre_hiphop),
    ELECTRONIC(R.string.genre_electronic), INDIE(R.string.genre_indie), RNB(R.string.genre_rnb), JAZZ(R.string.genre_jazz),
}

/** Share of listening per genre (values sum to 1 when [artistsUsed] > 0). */
data class GenreProfile(val shares: Map<Genre, Double>, val artistsUsed: Int) {
    fun share(g: Genre) = shares[g] ?: 0.0
}

enum class AverageScope { WORLD, COUNTRY }

data class GenreUi(
    val mine: GenreProfile? = null,
    val average: GenreProfile? = null,
    val scope: AverageScope = AverageScope.WORLD,
    val country: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

data class Compatibility(
    val score: Int,              // 0..100
    val genreMatch: Double,      // 0..1
    val artistMatch: Double,     // 0..1
    val sharedArtists: List<String>,
    val mine: GenreProfile,
    val theirs: GenreProfile,
)

data class Milestone(val number: Long, val track: String, val artist: String, val uts: Long)

data class Streaks(
    val current: Int,
    val longest: Int,
    val longestEndUts: Long?,
    val activeDays: Int,
    val milestones: List<Milestone>,
    val nextMilestone: Long?,
    val total: Long,
)

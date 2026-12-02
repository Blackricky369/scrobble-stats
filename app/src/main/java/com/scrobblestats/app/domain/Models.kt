package com.scrobblestats.app.domain

import com.scrobblestats.app.R

/** Time ranges offered in the filter chip row. */
enum class Period(val labelRes: Int, val days: Int?, val apiPeriod: String?) {
    D7(R.string.period_7d, 7, "7day"),
    MONTH(R.string.period_month, null, null), // current calendar month – weekly chart endpoints / local history
    D30(R.string.period_30d, 30, "1month"),
    D60(R.string.period_60d, 60, null),      // weekly chart endpoints / local history
    M3(R.string.period_3m, 90, "3month"),
    M6(R.string.period_6m, 180, "6month"),
    M9(R.string.period_9m, 270, null),       // weekly chart endpoints / local history
    M12(R.string.period_12m, 365, "12month"),
    ALL(R.string.period_all, null, "overall"),
    CUSTOM(R.string.period_custom, null, null);

    /** Inclusive start of the period in unix seconds (0 for all time). Not used for CUSTOM. */
    fun fromUts(nowSec: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Long = when {
        this == MONTH -> java.time.Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate().withDayOfMonth(1).atStartOfDay(zone).toEpochSecond()
        else -> days?.let { nowSec - it * 86_400L } ?: 0L
    }

    /** Periods added in later versions – shown once even if the user picked visible periods before. */
    companion object {
        val ADDED_IN_1_5 = setOf(MONTH)
    }
}

/** A concrete window [fromUts, toUts) in unix seconds. */
data class TimeRange(val period: Period, val fromUts: Long, val toUts: Long) {
    val lengthSec: Long get() = toUts - fromUts
    val days: Double get() = lengthSec / 86_400.0
}

/**
 * Accent colours. [argb] is checked for ≥ 4.5:1 contrast on the dark cards and with black button text,
 * [lightArgb] (light mode) for ≥ 4.5:1 on white cards and with white button text.
 */
enum class AccentScheme(val labelRes: Int, val argb: Long, val lightArgb: Long) {
    NEON_BLUE(R.string.accent_blue, 0xFF00A8FF, 0xFF0068B5),
    LASTFM_RED(R.string.accent_red, 0xFFFF2A4B, 0xFFC8102E),
    VIOLET(R.string.accent_violet, 0xFFA78BFA, 0xFF6544D0),
    EMERALD(R.string.accent_emerald, 0xFF10D48E, 0xFF007A50),
    ORANGE(R.string.accent_orange, 0xFFFF8A3D, 0xFFB43C00),
    PINK(R.string.accent_pink, 0xFFFF5CA8, 0xFFB51E6E),
    CYAN(R.string.accent_cyan, 0xFF22D3EE, 0xFF00708A),
    GOLD(R.string.accent_gold, 0xFFFFC233, 0xFF8A5A00),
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
    /** API data: the curve and rhythm only use local history from this time on (null = whole range). */
    val curveFromUts: Long? = null,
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
    /** How far back the gap-free local history reaches (null = nothing yet). */
    val syncedFromUts: Long? = null,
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
    /** 1.5: genres, climbers, rediscoveries, listening time, completeness. */
    val extras: YearExtras? = null,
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

// ---------------------------------------------------------------- 1.4: friends, song infos, streaks

data class SavedFriend(val name: String, val pinned: Boolean, val lastUsed: Long)

/** Where a song info comes from – decides which request is needed to load it. */
enum class InfoGroup(val labelRes: Int) {
    DEEZER_SONG(R.string.info_group_song),
    DEEZER_ALBUM(R.string.info_group_album),
    DEEZER_ARTIST(R.string.info_group_artist),
    AUDIO(R.string.info_group_audio),
    LASTFM(R.string.info_group_lastfm),
}

/**
 * Every single info under "now playing". [needsTrackDetails]: only in Deezer's /track/{id}
 * (the search result already has duration, popularity and the explicit flag).
 */
enum class InfoField(val group: InfoGroup, val labelRes: Int, val needsTrackDetails: Boolean = false) {
    RELEASE_DATE(InfoGroup.DEEZER_SONG, R.string.info_release_date, true),
    DURATION(InfoGroup.DEEZER_SONG, R.string.info_duration),
    BPM(InfoGroup.DEEZER_SONG, R.string.info_bpm, true),
    GAIN(InfoGroup.DEEZER_SONG, R.string.info_gain, true),
    POPULARITY(InfoGroup.DEEZER_SONG, R.string.info_popularity),
    EXPLICIT(InfoGroup.DEEZER_SONG, R.string.info_explicit),
    ISRC(InfoGroup.DEEZER_SONG, R.string.info_isrc, true),
    CONTRIBUTORS(InfoGroup.DEEZER_SONG, R.string.info_contributors, true),
    TRACK_NUMBER(InfoGroup.DEEZER_SONG, R.string.info_track_number, true),
    COUNTRIES(InfoGroup.DEEZER_SONG, R.string.info_countries, true),
    LABEL(InfoGroup.DEEZER_ALBUM, R.string.info_label),
    GENRE(InfoGroup.DEEZER_ALBUM, R.string.info_genre),
    ALBUM_TYPE(InfoGroup.DEEZER_ALBUM, R.string.info_album_type),
    TRACK_COUNT(InfoGroup.DEEZER_ALBUM, R.string.info_track_count),
    ALBUM_FANS(InfoGroup.DEEZER_ALBUM, R.string.info_album_fans),
    ARTIST_FANS(InfoGroup.DEEZER_ARTIST, R.string.info_artist_fans),
    ALBUM_COUNT(InfoGroup.DEEZER_ARTIST, R.string.info_album_count),
    LOUDNESS(InfoGroup.AUDIO, R.string.info_loudness),
    PEAK(InfoGroup.AUDIO, R.string.info_peak),
    BASS(InfoGroup.AUDIO, R.string.info_bass),
    LOWEST_TONE(InfoGroup.AUDIO, R.string.info_lowest_tone),
    TAGS(InfoGroup.LASTFM, R.string.info_tags),
    YOUR_PLAYS(InfoGroup.LASTFM, R.string.info_your_plays),
    FIRST_LISTEN(InfoGroup.LASTFM, R.string.info_first_listen),
    LISTENERS(InfoGroup.LASTFM, R.string.info_listeners),
    GLOBAL_PLAYS(InfoGroup.LASTFM, R.string.info_global_plays),
    ABOUT(InfoGroup.LASTFM, R.string.info_about),
}

data class DeezerTrack(
    val id: Long,
    val title: String,
    val durationSec: Int?,
    val rank: Long?,
    val explicit: Boolean?,
    val previewUrl: String?,
    val albumId: Long?,
    val artistId: Long?,
    val coverUrl: String?,
    // from /track/{id}
    val releaseDate: String? = null,
    val bpm: Double? = null,
    val gainDb: Double? = null,
    val isrc: String? = null,
    val contributors: List<String>? = null,
    val trackPosition: Int? = null,
    val diskNumber: Int? = null,
    val countries: Int? = null,
    val detailsLoaded: Boolean = false,
)

data class DeezerAlbum(val label: String?, val genres: List<String>, val type: String?, val tracks: Int?, val fans: Long?)
data class DeezerArtist(val fans: Long?, val albums: Int?)

/** Result of analysing the 30 s preview. */
data class AudioStats(
    /** Integrated loudness (ITU-R BS.1770) in LUFS. */
    val lufs: Double?,
    /** Sample peak in dBFS (e.g. -1.0). */
    val peakDb: Double?,
    /** Share of the energy below 120 Hz (0..1). */
    val bassShare: Double?,
    /** Lowest frequency with a strong spectral peak, in Hz. */
    val lowestToneHz: Double?,
)

data class LastFmTrackInfo(
    val tags: List<String>,
    val userPlaycount: Long?,
    val listeners: Long?,
    val loved: Boolean?,
    // 1.5: everything else track.getInfo knows – shown in full when Deezer does not know the song
    val durationSec: Int? = null,
    val globalPlaycount: Long? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val imageUrl: String? = null,
    val summary: String? = null,
    val published: String? = null,
    val url: String? = null,
)

/** Everything loaded for the expandable info block under "now playing". */
data class TrackInfoUi(
    val key: String,
    val loading: Boolean = false,
    val deezer: DeezerTrack? = null,
    val album: DeezerAlbum? = null,
    val artist: DeezerArtist? = null,
    val audio: AudioStats? = null,
    val audioLoading: Boolean = false,
    val lastFm: LastFmTrackInfo? = null,
    val localPlays: Long? = null,
    val firstListenUts: Long? = null,
    val notFound: Boolean = false,
    val error: String? = null,
)

/** A media app that played something while live mode was on. [allowed]: scrobbled, [control]: buttons may control it. */
data class PlayerApp(val packageName: String, val label: String, val allowed: Boolean, val control: Boolean = true)

/** One year of "on this day". */
data class OnThisDay(val yearsAgo: Int, val dateUts: Long, val scrobbles: Long, val topTracks: List<RankedItem>)

data class DayCount(val date: java.time.LocalDate, val count: Int)

data class ArtistStreak(val artist: String, val longest: Int, val current: Int, val endDate: java.time.LocalDate?)

enum class BadgeKind { STREAK, SCROBBLES, ARTISTS, NIGHT, DAY }

data class Badge(val kind: BadgeKind, val threshold: Long, val achieved: Boolean, val progress: Long)

data class MilestoneForecast(val number: Long, val remaining: Long, val etaUts: Long?)

/** The full "streaks & milestones" page. */
data class StreakDetails(
    val streaks: Streaks,
    val days: List<DayCount>,          // last 53 weeks, oldest first, every day present
    val perDayAvg30: Double,
    val upcoming: List<MilestoneForecast>,
    val badges: List<Badge>,
    val artistStreaks: List<ArtistStreak>,
)

/** Weekly listening summary for the Sunday notification. */
data class WeekReport(
    val scrobbles: Long,
    val previous: Long,
    val topArtist: String?,
    val topTrack: String?,
    val topTrackArtist: String?,
    val newArtists: Long,
    val activeDays: Int,
)

package com.scrobblestats.app.domain

/** Time ranges offered in the filter chip row. */
enum class Period(val label: String, val days: Int?, val apiPeriod: String?) {
    D7("7 Tage", 7, "7day"),
    D30("30 Tage", 30, "1month"),
    D60("60 Tage", 60, null),      // computed via weekly chart endpoints / local history
    M3("3 Monate", 90, "3month"),
    M6("6 Monate", 180, "6month"),
    M9("9 Monate", 270, null),     // computed via weekly chart endpoints / local history
    M12("12 Monate", 365, "12month"),
    ALL("Gesamte Zeit", null, "overall");

    /** Inclusive start of the period in unix seconds (0 for all time). */
    fun fromUts(nowSec: Long): Long = days?.let { nowSec - it * 86_400L } ?: 0L
}

enum class AccentScheme { NEON_BLUE, LASTFM_RED }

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
)

data class TimelinePoint(val startUts: Long, val count: Int)

enum class Bucket(val label: String) { DAY("pro Tag"), WEEK("pro Woche"), MONTH("pro Monat") }

enum class DataSource { LOCAL, API }

data class StatsSnapshot(
    val period: Period,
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
)

data class SyncStatus(
    val running: Boolean = false,
    val phase: String = "",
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

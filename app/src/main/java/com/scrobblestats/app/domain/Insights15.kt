package com.scrobblestats.app.domain

/** 1.5 – models of the new analyses (comparison, sessions, genre development, listening time). */

/** How complete the local history is for a window (sync and data quality). */
data class Coverage(
    /** Local history covers the whole window (full history, or synced back far enough). */
    val complete: Boolean,
    /** Oldest scrobble the gap-free local history reaches back to (null = nothing synced yet). */
    val syncedFromUts: Long?,
    /** Whole history is synced. */
    val fullHistory: Boolean,
)

/** Estimated listening time. [knownPlays] plays had a known track length, the rest an average. */
data class ListeningTime(
    val seconds: Long,
    val knownPlays: Long,
    val totalPlays: Long,
    val averageSec: Int,
) {
    val knownShare: Double get() = if (totalPlays > 0) knownPlays.toDouble() / totalPlays else 0.0
    /** Precise enough to be shown without "estimated" only when most lengths are known. */
    val reliable: Boolean get() = totalPlays > 0 && knownShare >= RELIABLE_SHARE

    companion object { const val RELIABLE_SHARE = 0.8 }
}

/** Two freely chosen periods side by side. B's lists carry rank changes relative to A. */
data class PeriodComparison(
    val a: StatsSnapshot,
    val b: StatsSnapshot,
    val genresA: GenreProfile?,
    val genresB: GenreProfile?,
    /** In A's top 10 but not in B's top 50. */
    val droppedArtists: List<RankedItem>,
    val coverageA: Coverage,
    val coverageB: Coverage,
)

data class ListeningSession(
    val startUts: Long,
    /** Estimated end: start of the last track plus its (known or average) length. */
    val endUts: Long,
    val plays: Int,
    val artists: Int,
    val albums: Int,
    val topArtist: String?,
) {
    val durationSec: Long get() = endUts - startUts
}

data class SessionTrendPoint(val startUts: Long, val sessions: Int, val avgSec: Long)

data class SessionStats(
    val gapMinutes: Int,
    val sessions: Int,
    val days: Int,
    val activeDays: Int,
    val avgSec: Long,
    val medianSec: Long,
    val totalSec: Long,
    val longest: ListeningSession?,
    val avgPlays: Double,
    val avgArtists: Double,
    val avgAlbums: Double,
    /** Number of sessions starting in each hour 0..23. */
    val startHours: IntArray,
    val trend: List<SessionTrendPoint>,
    val trendBucket: Bucket,
    val lengthsKnownShare: Double,
    val coverage: Coverage,
) {
    val perDay: Double get() = if (days > 0) sessions.toDouble() / days else 0.0
    val perActiveDay: Double get() = if (activeDays > 0) sessions.toDouble() / activeDays else 0.0
    val topStartHour: Int? get() = startHours.indices.maxByOrNull { startHours[it] }?.takeIf { startHours[it] > 0 }
}

data class GenrePoint(val startUts: Long, val shares: Map<Genre, Double>, val plays: Long) {
    fun share(g: Genre) = shares[g] ?: 0.0
}

data class SubGenre(val label: String, val share: Double)

data class GenreEvolution(
    val points: List<GenrePoint>,
    val bucket: Bucket,
    /** Biggest gain / loss in share points between the first and the last third of the window. */
    val rising: Pair<Genre, Double>?,
    val falling: Pair<Genre, Double>?,
    val overall: GenreProfile,
    /** Fine-grained tags behind each broad genre (drill-down). */
    val subGenres: Map<Genre, List<SubGenre>>,
    val artistsUsed: Int,
    val coverage: Coverage,
)

/** The extras of the 1.5 year in review. */
data class YearExtras(
    val genres: GenreProfile?,
    /** Genre shares per quarter – taste development during the year. */
    val quarters: List<GenreProfile?>,
    val biggestClimber: RankedItem?,
    /** Rank of [biggestClimber] this year (1-based). */
    val climberRank: Int?,
    val biggestDiscovery: RankedItem?,
    val rediscovered: List<RankedItem>,
    val mostActiveMonth: Int?,
    val mostVariedMonth: Int?,
    val variedMonthArtists: Int,
    /** Share of the plays that went to artists heard for the first time this year. */
    val newArtistShare: Double?,
    val listening: ListeningTime,
    val coverage: Coverage,
)

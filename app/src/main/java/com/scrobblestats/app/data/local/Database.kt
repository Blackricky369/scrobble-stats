package com.scrobblestats.app.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "scrobbles",
    indices = [
        Index(value = ["uts", "artist", "track"], unique = true),
        Index(value = ["artist"]),
        Index(value = ["uts"]),
        // v3: detail pages, "your plays" of a track and the duplicate check
        Index(value = ["artist", "track"]),
        Index(value = ["artist", "album"]),
    ]
)
data class ScrobbleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uts: Long,
    val artist: String,
    val album: String,
    val track: String,
    val imageUrl: String?,
)

/** Cached Last.fm tags per artist (artist.getTopTags), weight = Last.fm tag count 0..100. */
@Entity(tableName = "artist_tags", primaryKeys = ["artist", "tag"])
data class ArtistTagEntity(val artist: String, val tag: String, val weight: Int)

/** Remembers when tags of an artist were fetched (also for artists without any tags). */
@Entity(tableName = "tag_fetch")
data class TagFetchEntity(@PrimaryKey val artist: String, val fetchedAt: Long)

/**
 * A scrobble recorded on this device that still has to be sent to Last.fm (survives restarts).
 * [status]: [STATUS_PENDING] = waiting, [STATUS_REJECTED] = Last.fm refused it (see [lastError]).
 */
@Entity(tableName = "scrobble_queue", indices = [Index(value = ["uts"])])
data class QueuedScrobble(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uts: Long,
    val artist: String,
    val track: String,
    val album: String,
    val albumArtist: String,
    val durationSec: Int,
    val player: String,
    val status: Int = STATUS_PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val STATUS_PENDING = 0
        const val STATUS_REJECTED = 1
    }
}

/** Offline cache for song infos (Deezer, Last.fm, audio analysis), one JSON document per source and track. */
@Entity(tableName = "info_cache", primaryKeys = ["source", "key"])
data class InfoCacheEntity(val source: String, val key: String, val json: String, val fetchedAt: Long)

data class NameCount(val name: String, val sub: String?, val plays: Long, val image: String?)
data class SearchHit(val name: String, val sub: String?, val plays: Long, val image: String?, val lastUts: Long)
data class ArtistDay(val artist: String, val d: String)
data class KeyCount(val k: String, val c: Int)
data class NameCountPlain(val name: String, val sub: String?, val plays: Long)

data class ItemSummary(val plays: Long, val firstUts: Long?, val lastUts: Long?)

@Dao
interface ScrobbleDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<ScrobbleEntity>): List<Long>

    @Query("SELECT COUNT(*) FROM scrobbles")
    fun observeCount(): Flow<Long>

    @Query("SELECT COUNT(*) FROM scrobbles")
    suspend fun count(): Long

    @Query("SELECT MIN(uts) FROM scrobbles")
    suspend fun oldestUts(): Long?

    @Query("SELECT MAX(uts) FROM scrobbles")
    suspend fun newestUts(): Long?

    @Query("DELETE FROM scrobbles")
    suspend fun clear()

    // ------------------------------------------------------------ aggregates over [from, to)

    @Query("SELECT COUNT(*) FROM scrobbles WHERE uts >= :from AND uts < :to")
    suspend fun countBetween(from: Long, to: Long): Long

    @Query("SELECT COUNT(DISTINCT artist) FROM scrobbles WHERE uts >= :from AND uts < :to")
    suspend fun distinctArtists(from: Long, to: Long): Long

    @Query("SELECT COUNT(*) FROM (SELECT DISTINCT artist, album FROM scrobbles WHERE uts >= :from AND uts < :to AND album != '')")
    suspend fun distinctAlbums(from: Long, to: Long): Long

    @Query("SELECT COUNT(*) FROM (SELECT DISTINCT artist, track FROM scrobbles WHERE uts >= :from AND uts < :to)")
    suspend fun distinctTracks(from: Long, to: Long): Long

    /** Artists whose very first scrobble lies inside [from, to). */
    @Query("SELECT COUNT(*) FROM (SELECT artist, MIN(uts) AS firstUts FROM scrobbles GROUP BY artist) WHERE firstUts >= :from AND firstUts < :to")
    suspend fun newArtistsBetween(from: Long, to: Long): Long

    @Query(
        """SELECT artist AS name, NULL AS sub, COUNT(*) AS plays FROM scrobbles
           WHERE artist IN (SELECT artist FROM scrobbles GROUP BY artist HAVING MIN(uts) >= :from AND MIN(uts) < :to)
           AND uts >= :from AND uts < :to GROUP BY artist ORDER BY plays DESC LIMIT :limit"""
    )
    suspend fun topNewArtists(from: Long, to: Long, limit: Int): List<NameCountPlain>

    @Query(
        """SELECT artist AS name, NULL AS sub, COUNT(*) AS plays, NULL AS image FROM scrobbles
           WHERE uts >= :from AND uts < :to GROUP BY artist ORDER BY plays DESC, name ASC LIMIT :limit"""
    )
    suspend fun topArtists(from: Long, to: Long, limit: Int): List<NameCount>

    @Query(
        """SELECT album AS name, artist AS sub, COUNT(*) AS plays, MAX(imageUrl) AS image FROM scrobbles
           WHERE uts >= :from AND uts < :to AND album != '' GROUP BY artist, album ORDER BY plays DESC, name ASC LIMIT :limit"""
    )
    suspend fun topAlbums(from: Long, to: Long, limit: Int): List<NameCount>

    @Query(
        """SELECT track AS name, artist AS sub, COUNT(*) AS plays, MAX(imageUrl) AS image FROM scrobbles
           WHERE uts >= :from AND uts < :to GROUP BY artist, track ORDER BY plays DESC, name ASC LIMIT :limit"""
    )
    suspend fun topTracks(from: Long, to: Long, limit: Int): List<NameCount>

    @Query(
        """SELECT date(uts, 'unixepoch', 'localtime') AS k, COUNT(*) AS c FROM scrobbles
           WHERE uts >= :from AND uts < :to GROUP BY k ORDER BY k"""
    )
    suspend fun perDay(from: Long, to: Long): List<KeyCount>

    @Query(
        """SELECT strftime('%H', uts, 'unixepoch', 'localtime') AS k, COUNT(*) AS c FROM scrobbles
           WHERE uts >= :from AND uts < :to GROUP BY k"""
    )
    suspend fun perHour(from: Long, to: Long): List<KeyCount>

    @Query(
        """SELECT strftime('%w', uts, 'unixepoch', 'localtime') AS k, COUNT(*) AS c FROM scrobbles
           WHERE uts >= :from AND uts < :to GROUP BY k"""
    )
    suspend fun perWeekday(from: Long, to: Long): List<KeyCount>

    @Query(
        """SELECT strftime('%m', uts, 'unixepoch', 'localtime') AS k, COUNT(*) AS c FROM scrobbles
           WHERE uts >= :from AND uts < :to GROUP BY k"""
    )
    suspend fun perMonth(from: Long, to: Long): List<KeyCount>

    @Query("SELECT MAX(imageUrl) FROM scrobbles WHERE artist = :artist AND album = :album")
    suspend fun albumImage(artist: String, album: String): String?

    /** Adds the cover to a scrobble stored without one (e.g. scrobbled by this app, later synced from Last.fm). */
    @Query("UPDATE scrobbles SET imageUrl = :url WHERE uts = :uts AND artist = :artist AND track = :track AND (imageUrl IS NULL OR imageUrl = '')")
    suspend fun fillImage(uts: Long, artist: String, track: String, url: String): Int

    /** Scrobbles without cover since [since] get the cover another scrobble of the same album already has. */
    @Query(
        """UPDATE scrobbles SET imageUrl = (SELECT MAX(s.imageUrl) FROM scrobbles s WHERE s.artist = scrobbles.artist AND s.album = scrobbles.album)
           WHERE uts >= :since AND (imageUrl IS NULL OR imageUrl = '') AND album != ''
           AND EXISTS (SELECT 1 FROM scrobbles s WHERE s.artist = scrobbles.artist AND s.album = scrobbles.album AND s.imageUrl != '')"""
    )
    suspend fun fillImagesFromAlbums(since: Long): Int

    @Query("SELECT MIN(uts) FROM scrobbles WHERE uts >= :since AND (imageUrl IS NULL OR imageUrl = '')")
    suspend fun oldestWithoutImage(since: Long): Long?

    // ------------------------------------------------------------ detail pages
    // An empty string for album / track means "any".

    @Query(
        """SELECT COUNT(*) AS plays, MIN(uts) AS firstUts, MAX(uts) AS lastUts FROM scrobbles
           WHERE artist = :artist AND (:album = '' OR album = :album) AND (:track = '' OR track = :track)"""
    )
    suspend fun itemSummary(artist: String, album: String, track: String): ItemSummary

    @Query(
        """SELECT COUNT(*) FROM scrobbles WHERE artist = :artist AND (:album = '' OR album = :album)
           AND (:track = '' OR track = :track) AND uts >= :from AND uts < :to"""
    )
    suspend fun itemCountBetween(artist: String, album: String, track: String, from: Long, to: Long): Long

    @Query(
        """SELECT date(uts, 'unixepoch', 'localtime') AS k, COUNT(*) AS c FROM scrobbles
           WHERE artist = :artist AND (:album = '' OR album = :album) AND (:track = '' OR track = :track)
           GROUP BY k ORDER BY k"""
    )
    suspend fun itemPerDay(artist: String, album: String, track: String): List<KeyCount>

    @Query(
        """SELECT track AS name, album AS sub, COUNT(*) AS plays, MAX(imageUrl) AS image FROM scrobbles
           WHERE artist = :artist AND (:album = '' OR album = :album) GROUP BY track ORDER BY plays DESC, name ASC LIMIT :limit"""
    )
    suspend fun tracksOf(artist: String, album: String, limit: Int): List<NameCount>

    @Query(
        """SELECT album AS name, artist AS sub, COUNT(*) AS plays, MAX(imageUrl) AS image FROM scrobbles
           WHERE artist = :artist AND album != '' GROUP BY album ORDER BY plays DESC, name ASC LIMIT :limit"""
    )
    suspend fun albumsOf(artist: String, limit: Int): List<NameCount>

    @Query("SELECT MAX(imageUrl) FROM scrobbles WHERE artist = :artist AND (:album = '' OR album = :album) AND (:track = '' OR track = :track)")
    suspend fun itemImage(artist: String, album: String, track: String): String?

    // ------------------------------------------------------------ export & widget

    @Query("SELECT * FROM scrobbles WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun page(afterId: Long, limit: Int): List<ScrobbleEntity>

    @Query("SELECT * FROM scrobbles ORDER BY uts DESC LIMIT 1")
    suspend fun latest(): ScrobbleEntity?

    /** The scrobble at position [offset] (0 = very first one). */
    @Query("SELECT * FROM scrobbles ORDER BY uts ASC, id ASC LIMIT 1 OFFSET :offset")
    suspend fun nth(offset: Long): ScrobbleEntity?

    // ------------------------------------------------------------ recently played & search

    @Query("SELECT * FROM scrobbles ORDER BY uts DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun recent(limit: Int, offset: Int): List<ScrobbleEntity>

    @Query("SELECT * FROM scrobbles WHERE uts >= :from AND uts < :to ORDER BY uts DESC LIMIT :limit")
    suspend fun between(from: Long, to: Long, limit: Int): List<ScrobbleEntity>

    /** [pattern] is a LIKE pattern with `\` as escape character, e.g. `%nirvana%`. */
    @Query(
        """SELECT track AS name, artist AS sub, COUNT(*) AS plays, MAX(imageUrl) AS image, MAX(uts) AS lastUts FROM scrobbles
           WHERE track LIKE :pattern ESCAPE '\' OR artist LIKE :pattern ESCAPE '\' OR album LIKE :pattern ESCAPE '\'
           GROUP BY artist, track ORDER BY plays DESC, lastUts DESC LIMIT :limit"""
    )
    suspend fun searchTracks(pattern: String, limit: Int): List<SearchHit>

    @Query(
        """SELECT artist AS name, NULL AS sub, COUNT(*) AS plays, NULL AS image, MAX(uts) AS lastUts FROM scrobbles
           WHERE artist LIKE :pattern ESCAPE '\' GROUP BY artist ORDER BY plays DESC LIMIT :limit"""
    )
    suspend fun searchArtists(pattern: String, limit: Int): List<SearchHit>

    @Query(
        """SELECT album AS name, artist AS sub, COUNT(*) AS plays, MAX(imageUrl) AS image, MAX(uts) AS lastUts FROM scrobbles
           WHERE album != '' AND (album LIKE :pattern ESCAPE '\' OR artist LIKE :pattern ESCAPE '\')
           GROUP BY artist, album ORDER BY plays DESC LIMIT :limit"""
    )
    suspend fun searchAlbums(pattern: String, limit: Int): List<SearchHit>

    /** Duplicate check for own scrobbles: same track (case-insensitive) in the time window. */
    @Query(
        """SELECT COUNT(*) FROM scrobbles WHERE uts >= :from AND uts <= :to
           AND artist = :artist COLLATE NOCASE AND track = :track COLLATE NOCASE"""
    )
    suspend fun countSimilar(artist: String, track: String, from: Long, to: Long): Int

    @Query("SELECT COUNT(DISTINCT artist) FROM scrobbles")
    suspend fun distinctArtistsTotal(): Long

    /** Days on which each of the [limit] most played artists was heard (for per-artist streaks). */
    @Query(
        """SELECT artist, date(uts, 'unixepoch', 'localtime') AS d FROM scrobbles
           WHERE artist IN (SELECT artist FROM scrobbles GROUP BY artist ORDER BY COUNT(*) DESC LIMIT :limit)
           GROUP BY artist, d ORDER BY artist, d"""
    )
    suspend fun artistDays(limit: Int): List<ArtistDay>
}

@Dao
interface QueueDao {
    @Insert
    suspend fun insert(item: QueuedScrobble): Long

    @androidx.room.Update
    suspend fun update(item: QueuedScrobble)

    @Query("SELECT * FROM scrobble_queue ORDER BY uts DESC")
    fun observeAll(): Flow<List<QueuedScrobble>>

    @Query("SELECT COUNT(*) FROM scrobble_queue WHERE status = 0")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT * FROM scrobble_queue WHERE status = 0 ORDER BY uts ASC LIMIT :limit")
    suspend fun pending(limit: Int): List<QueuedScrobble>

    @Query("SELECT * FROM scrobble_queue WHERE id = :id")
    suspend fun byId(id: Long): QueuedScrobble?

    @Query("DELETE FROM scrobble_queue WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("DELETE FROM scrobble_queue")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM scrobble_queue")
    suspend fun count(): Int

    @Query(
        """SELECT COUNT(*) FROM scrobble_queue WHERE uts >= :from AND uts <= :to
           AND artist = :artist COLLATE NOCASE AND track = :track COLLATE NOCASE"""
    )
    suspend fun countSimilar(artist: String, track: String, from: Long, to: Long): Int

    /** Keeps only the newest [max] entries. */
    @Query("DELETE FROM scrobble_queue WHERE id NOT IN (SELECT id FROM scrobble_queue ORDER BY uts DESC LIMIT :max)")
    suspend fun trimTo(max: Int)

    /** Removes refused entries that have been visible for a while. */
    @Query("DELETE FROM scrobble_queue WHERE status = 1 AND createdAt < :beforeMs")
    suspend fun deleteRejectedBefore(beforeMs: Long)
}

@Dao
interface InfoCacheDao {
    @Query("SELECT * FROM info_cache WHERE source = :source AND `key` = :key")
    suspend fun get(source: String, key: String): InfoCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: InfoCacheEntity)

    @Query("DELETE FROM info_cache WHERE fetchedAt < :beforeMs")
    suspend fun deleteBefore(beforeMs: Long)

    @Query("DELETE FROM info_cache WHERE rowid NOT IN (SELECT rowid FROM info_cache ORDER BY fetchedAt DESC LIMIT :max)")
    suspend fun trimTo(max: Int)

    @Query("SELECT COUNT(*) FROM info_cache")
    suspend fun count(): Int

    @Query("SELECT COALESCE(SUM(LENGTH(json)), 0) FROM info_cache")
    suspend fun bytes(): Long

    @Query("DELETE FROM info_cache")
    suspend fun clear()
}

@Dao
interface TagDao {
    @Query("SELECT artist FROM tag_fetch WHERE fetchedAt >= :minFetchedAt AND artist IN (:artists)")
    suspend fun freshArtists(artists: List<String>, minFetchedAt: Long): List<String>

    @Query("SELECT * FROM artist_tags WHERE artist IN (:artists)")
    suspend fun tagsFor(artists: List<String>): List<ArtistTagEntity>

    @Query("DELETE FROM artist_tags WHERE artist = :artist")
    suspend fun deleteTags(artist: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTags(tags: List<ArtistTagEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFetch(entry: TagFetchEntity)

    @Query("DELETE FROM artist_tags")
    suspend fun clearTags()

    @Query("DELETE FROM tag_fetch")
    suspend fun clearFetchLog()
}

@Database(
    entities = [ScrobbleEntity::class, ArtistTagEntity::class, TagFetchEntity::class, QueuedScrobble::class, InfoCacheEntity::class],
    version = 3, exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun scrobbleDao(): ScrobbleDao
    abstract fun tagDao(): TagDao
    abstract fun queueDao(): QueueDao
    abstract fun infoCacheDao(): InfoCacheDao

    companion object {
        /** v1 → v2: adds the tag cache tables; keeps all synced scrobbles. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `artist_tags` (`artist` TEXT NOT NULL, `tag` TEXT NOT NULL, `weight` INTEGER NOT NULL, PRIMARY KEY(`artist`, `tag`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tag_fetch` (`artist` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`artist`))")
            }
        }

        /** v2 → v3: scrobble queue, song info cache and two indices; keeps all scrobbles and tags. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `scrobble_queue` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uts` INTEGER NOT NULL, " +
                        "`artist` TEXT NOT NULL, `track` TEXT NOT NULL, `album` TEXT NOT NULL, `albumArtist` TEXT NOT NULL, " +
                        "`durationSec` INTEGER NOT NULL, `player` TEXT NOT NULL, `status` INTEGER NOT NULL, `attempts` INTEGER NOT NULL, " +
                        "`lastError` TEXT, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobble_queue_uts` ON `scrobble_queue` (`uts`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `info_cache` (`source` TEXT NOT NULL, `key` TEXT NOT NULL, `json` TEXT NOT NULL, " +
                        "`fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`source`, `key`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_artist_track` ON `scrobbles` (`artist`, `track`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_artist_album` ON `scrobbles` (`artist`, `album`)")
            }
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

        /**
         * No destructive fallback: an unknown schema must never silently wipe the history.
         * Downgrades (older app version installed over a newer one) are the only exception.
         */
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "scrobbles.db")
                .addMigrations(*MIGRATIONS)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}

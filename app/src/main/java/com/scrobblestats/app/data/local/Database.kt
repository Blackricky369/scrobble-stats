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

data class NameCount(val name: String, val sub: String?, val plays: Long, val image: String?)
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

@Database(entities = [ScrobbleEntity::class, ArtistTagEntity::class, TagFetchEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun scrobbleDao(): ScrobbleDao
    abstract fun tagDao(): TagDao

    companion object {
        /** v1 → v2: adds the tag cache tables; keeps all synced scrobbles. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `artist_tags` (`artist` TEXT NOT NULL, `tag` TEXT NOT NULL, `weight` INTEGER NOT NULL, PRIMARY KEY(`artist`, `tag`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tag_fetch` (`artist` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`artist`))")
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "scrobbles.db")
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}

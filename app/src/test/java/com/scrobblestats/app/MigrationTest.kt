package com.scrobblestats.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.local.ArtistTagEntity
import com.scrobblestats.app.data.local.InfoCacheEntity
import com.scrobblestats.app.data.local.QueuedScrobble
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Installed databases of older versions must survive the update with all scrobbles.
 * The new code is opened without any destructive fallback, so a bad migration throws.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class MigrationTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    /** Exact schema written by app version 1.0 (database version 1). */
    private fun createV1(file: File, scrobbles: Int) {
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `scrobbles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uts` INTEGER NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `track` TEXT NOT NULL, `imageUrl` TEXT)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_scrobbles_uts_artist_track` ON `scrobbles` (`uts`, `artist`, `track`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_artist` ON `scrobbles` (`artist`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_uts` ON `scrobbles` (`uts`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '1b26c378c8041f88386d0286f319ab3b')")
            repeat(scrobbles) { i -> db.execSQL("INSERT INTO scrobbles (uts, artist, album, track, imageUrl) VALUES (${1_700_000_000 + i}, 'Seether', 'Disclaimer', 'Fine Again $i', NULL)") }
            db.version = 1
        }
    }

    /** Schema of versions 1.1 – 1.3 (database version 2): v1 plus the tag cache. */
    private fun createV2(file: File, scrobbles: Int) {
        createV1(file, scrobbles)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `artist_tags` (`artist` TEXT NOT NULL, `tag` TEXT NOT NULL, `weight` INTEGER NOT NULL, PRIMARY KEY(`artist`, `tag`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `tag_fetch` (`artist` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`artist`))")
            db.execSQL("INSERT INTO artist_tags VALUES ('Seether', 'post-grunge', 100)")
            db.execSQL("INSERT INTO tag_fetch VALUES ('Seether', 1700000000000)")
            db.version = 2
        }
    }

    /** Schema of version 1.4 (database version 3): v2 plus queue, info cache and two indices. */
    private fun createV3(file: File, scrobbles: Int) {
        createV2(file, scrobbles)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `scrobble_queue` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uts` INTEGER NOT NULL, `artist` TEXT NOT NULL, `track` TEXT NOT NULL, `album` TEXT NOT NULL, `albumArtist` TEXT NOT NULL, `durationSec` INTEGER NOT NULL, `player` TEXT NOT NULL, `status` INTEGER NOT NULL, `attempts` INTEGER NOT NULL, `lastError` TEXT, `createdAt` INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobble_queue_uts` ON `scrobble_queue` (`uts`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `info_cache` (`source` TEXT NOT NULL, `key` TEXT NOT NULL, `json` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`source`, `key`))")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_artist_track` ON `scrobbles` (`artist`, `track`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_artist_album` ON `scrobbles` (`artist`, `album`)")
            db.execSQL("INSERT INTO scrobble_queue (uts, artist, track, album, albumArtist, durationSec, player, status, attempts, lastError, createdAt) VALUES (5, 'A', 'T', '', '', 200, 'p', 0, 0, NULL, 1)")
            db.execSQL("INSERT INTO info_cache VALUES ('deezer', 'a', '{}', 1)")
            db.version = 3
        }
    }

    /** Schema of the 1.5 test versions (database version 4): v3 plus track lengths and the scrobble diagnosis. */
    private fun createV4(file: File, scrobbles: Int) {
        createV3(file, scrobbles)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `track_length` (`artistKey` TEXT NOT NULL, `trackKey` TEXT NOT NULL, `seconds` INTEGER NOT NULL, `source` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`artistKey`, `trackKey`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `scrobble_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `artist` TEXT NOT NULL, `track` TEXT NOT NULL, `player` TEXT NOT NULL, `status` TEXT NOT NULL, `reason` TEXT NOT NULL, `detail` TEXT)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobble_log_at` ON `scrobble_log` (`at`)")
            // own scrobbles in the player's spelling (with cover) …
            db.execSQL("INSERT INTO scrobbles (uts, artist, album, track, imageUrl) VALUES (1800000000, 'MAPHRA', 'X', 'LIED', 'http://cover')")
            db.execSQL("INSERT INTO scrobbles (uts, artist, album, track, imageUrl) VALUES (1800000500, 'DIE ÄRZTE', '', 'Schrei nach Liebe', NULL)")
            // … and later synced from Last.fm in its spelling (without cover)
            db.execSQL("INSERT INTO scrobbles (uts, artist, album, track, imageUrl) VALUES (1800000000, 'Maphra', 'X', 'Lied', NULL)")
            db.execSQL("INSERT INTO scrobbles (uts, artist, album, track, imageUrl) VALUES (1800000500, 'Die Ärzte', '', 'Schrei nach Liebe', NULL)")
            // a different play of the same song stays
            db.execSQL("INSERT INTO scrobbles (uts, artist, album, track, imageUrl) VALUES (1800000300, 'Maphra', 'X', 'Lied', NULL)")
            db.execSQL("INSERT INTO scrobble_log (at, artist, track, player, status, reason) VALUES (1, 'A', 'T', 'p', 'SENT', 'OK')")
            db.version = 4
        }
    }

    @Test fun v4ToV5RemovesCaseDuplicates() = runBlocking {
        val file = fresh("migration-v4.db")
        createV4(file, 300)
        val room = open(file)
        val dao = room.scrobbleDao()
        assertEquals(303L, dao.count())
        val maphra = dao.atTimes(listOf(1800000000L)).single()
        assertEquals("Maphra", maphra.artist)   // the synced (later) spelling stays …
        assertEquals("Lied", maphra.track)
        assertEquals("http://cover", maphra.imageUrl) // … and gets the cover of the removed copy
        assertEquals("Die Ärzte", dao.atTimes(listOf(1800000500L)).single().artist)
        // grouping and lookups ignore case from now on
        val top = dao.topArtists(0, Long.MAX_VALUE, 10)
        assertEquals(2L, top.single { it.name.equals("maphra", true) }.plays)
        assertEquals(3L, dao.distinctArtistsTotal()) // Seether, Maphra, Die Ärzte
        // the unique index now catches different spellings of the same play
        assertEquals(listOf(-1L), dao.insertAll(listOf(com.scrobblestats.app.data.local.ScrobbleEntity(uts = 1800000000, artist = "MAPHRA", album = "X", track = "LIED", imageUrl = null))))
        assertEquals(303L, dao.count())
        assertEquals(1, room.queueDao().count())
        assertEquals(1, room.tagDao().tagsFor(listOf("Seether")).size)
        assertEquals(1, room.scrobbleLogDao().observe(10).first().size)
        room.close()
        open(file).apply { assertEquals(303L, scrobbleDao().count()); close() }
        Unit
    }

    @Test fun v3ToV4KeepsEverything() = runBlocking {
        val file = fresh("migration-v3.db")
        createV3(file, 1200)
        val room = open(file)
        assertEquals(1200L, room.scrobbleDao().count())
        assertEquals(1, room.queueDao().count())
        assertEquals(1, room.infoCacheDao().count())
        assertEquals(1, room.tagDao().tagsFor(listOf("Seether")).size)
        // new tables work
        room.trackLengthDao().put(com.scrobblestats.app.data.local.TrackLengthEntity("seether", "fine again 3", 263, "deezer", 1))
        assertEquals(263, room.trackLengthDao().get("seether", "fine again 3")?.seconds)
        assertEquals(1, room.trackLengthDao().forRange(0, Long.MAX_VALUE).size)
        room.scrobbleLogDao().insert(com.scrobblestats.app.data.local.ScrobbleLogEntry(at = 1, artist = "A", track = "T", player = "p", status = "SENT", reason = "OK"))
        room.close()
        open(file).apply { assertEquals(1200L, scrobbleDao().count()); close() }
        Unit
    }

    private fun open(file: File) = Room.databaseBuilder(ctx, AppDatabase::class.java, file.absolutePath)
        .addMigrations(*AppDatabase.MIGRATIONS).allowMainThreadQueries().build()

    private fun fresh(name: String) = ctx.getDatabasePath(name).apply { parentFile?.mkdirs(); delete() }

    @Test fun v1ToV3KeepsScrobbles() = runBlocking {
        val file = fresh("migration-v1.db")
        createV1(file, 3)
        val room = open(file)
        assertEquals(3L, room.scrobbleDao().count())
        room.tagDao().insertTags(listOf(ArtistTagEntity("Seether", "post-grunge", 100)))
        assertEquals(1, room.tagDao().tagsFor(listOf("Seether")).size)
        room.close()
    }

    @Test fun v2ToV3KeepsScrobblesAndTags() = runBlocking {
        val file = fresh("migration-v2.db")
        createV2(file, 2500)
        val room = open(file)
        assertEquals(2500L, room.scrobbleDao().count())
        assertEquals("post-grunge", room.tagDao().tagsFor(listOf("Seether")).single().tag)
        // the new tables work
        room.queueDao().insert(QueuedScrobble(uts = 1, artist = "A", track = "T", album = "", albumArtist = "", durationSec = 200, player = "p"))
        assertEquals(1, room.queueDao().count())
        room.infoCacheDao().put(InfoCacheEntity("deezer", "a\u0000t", "{}", 1))
        assertEquals(1, room.infoCacheDao().count())
        // the new indices exist and are used by the duplicate check
        val plan = room.openHelper.readableDatabase.query(
            "EXPLAIN QUERY PLAN SELECT COUNT(*) FROM scrobbles WHERE artist = 'Seether' AND track = 'Fine Again 7'"
        ).use { c -> buildString { while (c.moveToNext()) append(c.getString(3)) } }
        assertTrue(plan, plan.contains("index_scrobbles_artist_track"))
        assertEquals(1, room.scrobbleDao().countSimilar("seether", "fine again 7", 0, Long.MAX_VALUE))
        room.close()
        // and a second open (already v3) is fine as well
        open(file).apply { assertEquals(2500L, scrobbleDao().count()); close() }
        Unit
    }
}

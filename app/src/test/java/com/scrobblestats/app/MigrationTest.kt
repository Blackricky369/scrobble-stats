package com.scrobblestats.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.local.ArtistTagEntity
import com.scrobblestats.app.data.local.InfoCacheEntity
import com.scrobblestats.app.data.local.QueuedScrobble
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

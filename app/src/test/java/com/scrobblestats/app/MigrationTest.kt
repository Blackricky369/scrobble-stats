package com.scrobblestats.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.local.ArtistTagEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An installed 1.0 database (schema v1) must survive the update with all scrobbles. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class MigrationTest {
    @Test fun v1ToV2KeepsScrobbles() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val file = ctx.getDatabasePath("migration-test.db").apply { parentFile?.mkdirs(); delete() }
        // exact schema written by app version 1.0
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `scrobbles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uts` INTEGER NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `track` TEXT NOT NULL, `imageUrl` TEXT)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_scrobbles_uts_artist_track` ON `scrobbles` (`uts`, `artist`, `track`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_artist` ON `scrobbles` (`artist`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_uts` ON `scrobbles` (`uts`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '1b26c378c8041f88386d0286f319ab3b')")
            repeat(3) { i -> db.execSQL("INSERT INTO scrobbles (uts, artist, album, track, imageUrl) VALUES (${1_700_000_000 + i}, 'Seether', 'Disclaimer', 'Fine Again $i', NULL)") }
            db.version = 1
        }
        // open with the new code – no destructive fallback, so a bad migration would throw
        val room = Room.databaseBuilder(ctx, AppDatabase::class.java, file.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_1_2).allowMainThreadQueries().build()
        assertEquals(3L, room.scrobbleDao().count())
        room.tagDao().insertTags(listOf(ArtistTagEntity("Seether", "post-grunge", 100)))
        assertEquals(1, room.tagDao().tagsFor(listOf("Seether")).size)
        room.close()
    }
}

package com.scrobblestats.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.data.StatsRepository
import com.scrobblestats.app.data.SyncEngine
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.data.TagRepository
import com.scrobblestats.app.domain.DataSource
import com.scrobblestats.app.domain.Period
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end: real sync engine + real Room database (Robolectric SQLite) + live Last.fm API.
 * Verifies the complete history is mirrored and that local statistics match Last.fm.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SyncAndStatsTest {

    @Test fun fullSyncThenLocalStatsMatchApi() = runBlocking {
        val creds = TestCreds.require()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.scrobbleDao()
        val settings = SettingsRepository(ctx)
        settings.resetSync()
        val client = LastFmClient(OkHttpClient())
        val engine = SyncEngine(settings, client, dao) { creds }

        val t0 = System.currentTimeMillis()
        assertTrue("sync failed: ${engine.status.value.error}", engine.sync())
        val markers = settings.currentMarkers()
        val profile = client.userInfo(creds.apiKey, creds.username)
        println("synced ${dao.count()} scrobbles in ${System.currentTimeMillis() - t0} ms; remote playcount=${profile.playcount}; full=${markers.fullHistory}")
        assertTrue(markers.fullHistory)
        assertEquals(profile.playcount, dao.count())

        // second sync = incremental, must not duplicate
        assertTrue(engine.sync())
        assertEquals(profile.playcount, dao.count())

        val stats = StatsRepository(dao, client, settings)
        for (p in Period.entries) {
            val s = stats.load(p, creds, profile)
            assertEquals(DataSource.LOCAL, s.source)
            assertEquals("timeline sum ${p}", s.kpis.scrobbles, s.timeline.sumOf { it.count }.toLong())
            assertEquals("hourly sum ${p}", s.kpis.scrobbles, s.hourly.sum().toLong())
            assertEquals("weekday sum ${p}", s.kpis.scrobbles, s.weekday.sum().toLong())
            assertEquals("artist sum ${p}", s.kpis.scrobbles, s.topArtists.sumOf { it.plays })
            println("$p: ${s.kpis} bucket=${s.bucket} points=${s.timeline.size} top=${s.topArtists.take(3).map { it.name + "=" + it.plays }}")
        }
        val all = stats.load(Period.ALL, creds, profile)
        assertEquals(profile.artistCount, all.kpis.artists)
        assertEquals(profile.trackCount, all.kpis.tracks)

        // 60 days: local mirror vs Last.fm weekly chart endpoint for the same window
        val now = System.currentTimeMillis() / 1000
        val from = now - 60 * 86_400L
        val local = dao.topArtists(from, 100).associate { it.name to it.plays }
        val remote = client.weeklyArtistChart(creds.apiKey, creds.username, from, now).associate { it.name to it.plays }
        println("60d local=${local.entries.take(5)} remote=${remote.entries.take(5)}")
        assertEquals(remote, local)

        // tag cloud from the real top artists: built, cached, and free of artist-name tags
        val tagRepo = TagRepository(db, client)
        val snapshot = stats.load(Period.ALL, creds, profile)
        val t1 = System.currentTimeMillis()
        val cloud = tagRepo.cloud(creds.apiKey, snapshot.topArtists)
        val fetchMs = System.currentTimeMillis() - t1
        val t2 = System.currentTimeMillis()
        val cached = tagRepo.cloud(creds.apiKey, snapshot.topArtists)
        println("tag cloud: ${cloud.words.size} words from ${cloud.artistsUsed}/${cloud.artistsTotal} artists, fetch ${fetchMs} ms, cached ${System.currentTimeMillis() - t2} ms")
        println("top tags: ${cloud.words.take(12).map { it.label + "=" + "%.1f".format(it.weight) }}")
        assertTrue(cloud.words.size >= 10)
        assertEquals(cloud.words.map { it.label }, cached.words.map { it.label })
        val artistKeys = snapshot.topArtists.map { TagRepository.normalize(it.name) }.toSet()
        assertTrue(cloud.words.none { TagRepository.normalize(it.label) in artistKeys })
        assertTrue(cloud.words.zipWithNext().all { (a, b) -> a.weight >= b.weight })
        db.close()
    }
}

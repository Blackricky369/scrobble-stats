package com.scrobblestats.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scrobblestats.app.data.ExportFormat
import com.scrobblestats.app.data.Exporter
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.data.StatsRepository
import com.scrobblestats.app.data.SyncEngine
import com.scrobblestats.app.data.TagRepository
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.domain.DataSource
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.TimeRange
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringWriter
import java.time.LocalDate
import java.time.ZoneId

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
        val engine = SyncEngine(settings, client, dao, credentials = { creds })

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
        for (p in Period.entries.filter { it != Period.CUSTOM }) {
            val s = stats.load(stats.rangeFor(p), creds, profile)
            assertEquals(DataSource.LOCAL, s.source)
            assertEquals("timeline sum $p", s.kpis.scrobbles, s.timeline.sumOf { it.count }.toLong())
            assertEquals("hourly sum $p", s.kpis.scrobbles, s.hourly.sum().toLong())
            assertEquals("weekday sum $p", s.kpis.scrobbles, s.weekday.sum().toLong())
            assertEquals("artist sum $p", s.kpis.scrobbles, s.topArtists.sumOf { it.plays })
            // comparison with the previous window of the same length
            val hasEarlierData = dao.oldestUts()!! < s.range.fromUts
            if (p != Period.ALL && hasEarlierData) {
                val prev = s.kpis.previous
                assertNotNull("prev $p", prev)
                val (pf, pt) = stats.previousWindow(s.range) // "this month": same days of the previous month
                assertEquals("prev $p", dao.countBetween(pf, pt), prev!!.scrobbles)
            } else {
                assertTrue("no comparison for $p", s.kpis.previous == null && s.topArtists.none { it.isNew || it.prevRank != null })
            }
            println("$p: ${s.kpis.scrobbles} (prev ${s.kpis.previous?.scrobbles}) bucket=${s.bucket} points=${s.timeline.size} top=${s.topArtists.take(3).map { "${it.name}=${it.plays} prev#${it.prevRank} new=${it.isNew}" }}")
        }
        val all = stats.load(stats.rangeFor(Period.ALL), creds, profile)
        assertEquals(profile.artistCount, all.kpis.artists)
        assertEquals(profile.trackCount, all.kpis.tracks)
        assertTrue(all.topArtists.all { it.prevRank == null && !it.isNew })

        // custom range: the last 14 days must equal the sum of two 7-day halves
        val now = System.currentTimeMillis() / 1000
        val c = stats.load(TimeRange(Period.CUSTOM, now - 14 * 86_400L, now + 1), creds, profile)
        val h1 = dao.countBetween(now - 14 * 86_400L, now - 7 * 86_400L)
        val h2 = dao.countBetween(now - 7 * 86_400L, now + 1)
        assertEquals(h1 + h2, c.kpis.scrobbles)
        assertEquals(c.kpis.scrobbles, c.timeline.sumOf { it.count }.toLong())

        // 60 days: local mirror vs Last.fm weekly chart endpoint for the same window
        val from = now - 60 * 86_400L
        val local = dao.topArtists(from, now + 1, 100).associate { it.name to it.plays }
        val remote = client.weeklyArtistChart(creds.apiKey, creds.username, from, now).associate { it.name to it.plays }
        assertEquals(remote, local)

        // detail page of the top artist matches the ranking
        val top = all.topArtists.first()
        val d = stats.detail(ItemKind.ARTIST, top.name, null, stats.rangeFor(Period.ALL), creds.apiKey, creds.username, "en")
        println("detail ${top.name}: plays=${d.plays} first=${d.firstUts} tracks=${d.topTracks.size} albums=${d.topAlbums.size} info=${d.info?.listeners} tags=${d.info?.tags} bio=${d.info?.summary?.take(80)}")
        assertEquals(top.plays, d.plays)
        assertEquals(top.plays, d.timeline.sumOf { it.count }.toLong())
        assertEquals(top.plays, d.topTracks.sumOf { it.plays })
        assertNotNull(d.info)
        val album = all.topAlbums.first()
        val da = stats.detail(ItemKind.ALBUM, album.name, album.subtitle, stats.rangeFor(Period.ALL), creds.apiKey, creds.username, "de")
        assertEquals(album.plays, da.plays)
        assertEquals(album.plays, da.topTracks.sumOf { it.plays })

        // year in review
        val years = stats.availableYears()
        val year = LocalDate.now(ZoneId.systemDefault()).year
        assertEquals(year, years.first())
        val r = stats.yearReview(year)
        println("review $year: ${r.scrobbles} scrobbles, ${r.activeDays} days, ${r.estimatedHours} h, new=${r.newArtists} topNew=${r.topNewArtist} months=${r.months.toList()}")
        assertEquals(r.scrobbles, r.months.sum().toLong())
        assertTrue(r.topArtists.isNotEmpty() && r.activeDays > 0)

        // export: every scrobble exactly once
        val csv = StringWriter().also { Exporter(dao).write(it, ExportFormat.CSV) }.toString()
        assertEquals(dao.count() + 1, csv.trimEnd('\n').lines().size.toLong())
        val json = StringWriter().also { Exporter(dao).write(it, ExportFormat.JSON) }.toString()
        assertEquals(dao.count(), kotlinx.serialization.json.Json.parseToJsonElement(json).let { (it as kotlinx.serialization.json.JsonArray).size }.toLong())

        // tag cloud from the real top artists: built, cached, and free of artist-name tags
        val tagRepo = TagRepository(db, client)
        val cloud = tagRepo.cloud(creds.apiKey, all.topArtists)
        val cached = tagRepo.cloud(creds.apiKey, all.topArtists)
        println("top tags: ${cloud.words.take(10).map { it.label }}")
        assertTrue(cloud.words.size >= 10)
        assertEquals(cloud.words.map { it.label }, cached.words.map { it.label })
        val artistKeys = all.topArtists.map { TagRepository.normalize(it.name) }.toSet()
        assertTrue(cloud.words.none { TagRepository.normalize(it.label) in artistKeys })
        db.close()
    }
}

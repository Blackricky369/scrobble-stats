package com.scrobblestats.app

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.scrobblestats.app.data.ArtSources
import com.scrobblestats.app.data.ArtworkRepository
import com.scrobblestats.app.data.StatsRepository
import com.scrobblestats.app.data.TrackInfoRepository
import com.scrobblestats.app.data.remote.ItunesClient
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.data.remote.MusicBrainzClient
import com.scrobblestats.app.domain.LastFmTrackInfo
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.TimeRange
import com.scrobblestats.app.widget.WidgetColors
import com.scrobblestats.app.widget.WidgetUpdater
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** Logic of the 1.5 fixes (part A). */
class Release15LogicTest {
    private val zone = ZoneId.of("Europe/Berlin")

    @Test fun thisMonthStartsOnTheFirst() {
        val now = LocalDate.of(2026, 12, 2).atTime(15, 30).atZone(zone).toEpochSecond()
        val from = Period.MONTH.fromUts(now, zone)
        assertEquals(LocalDate.of(2026, 12, 1).atStartOfDay(zone).toEpochSecond(), from)
        // other periods are unchanged
        assertEquals(now - 7 * 86_400L, Period.D7.fromUts(now, zone))
    }

    @Test fun thisMonthComparesWithTheSameDaysOfLastMonth() {
        val from = LocalDate.of(2026, 3, 1).atStartOfDay(zone).toEpochSecond()
        val to = LocalDate.of(2026, 3, 3).atStartOfDay(zone).toEpochSecond()
        val (pFrom, pTo) = StatsRepository.previousWindow(TimeRange(Period.MONTH, from, to), zone)
        assertEquals(LocalDate.of(2026, 2, 1).atStartOfDay(zone).toEpochSecond(), pFrom)
        assertEquals(pFrom + (to - from), pTo)
        // 31 days of a long month never reach into the current month
        val longFrom = LocalDate.of(2026, 3, 1).atStartOfDay(zone).toEpochSecond()
        val longTo = LocalDate.of(2026, 4, 1).atStartOfDay(zone).toEpochSecond()
        val (_, lTo) = StatsRepository.previousWindow(TimeRange(Period.MONTH, longFrom, longTo), zone)
        assertEquals(longFrom, lTo)
        // rolling periods: same length right before
        val (rFrom, rTo) = StatsRepository.previousWindow(TimeRange(Period.D7, 1000, 2000), zone)
        assertEquals(0L to 1000L, rFrom to rTo)
    }

    @Test fun imageFallbackSwitchesBetweenBothLastFmHosts() {
        assertEquals(LastFmImageFallback.OLD_HOST, LastFmImageFallback.alternateHost("lastfm-img.freetls.fastly.net"))
        assertEquals(LastFmImageFallback.NEW_HOST, LastFmImageFallback.alternateHost("lastfm.freetls.fastly.net"))
        assertNull(LastFmImageFallback.alternateHost("e-cdns-images.dzcdn.net"))
        assertTrue(LastFmImageFallback.shouldRetry(404))
        assertTrue(LastFmImageFallback.shouldRetry(503))
        assertFalse(LastFmImageFallback.shouldRetry(200))
        assertFalse(LastFmImageFallback.shouldRetry(304))
    }

    @Test fun allowlistKnowsTheOptionalCoverHosts() {
        listOf(
            "lastfm.freetls.fastly.net", "lastfm-img.freetls.fastly.net", "itunes.apple.com", "is1-ssl.mzstatic.com",
            "musicbrainz.org", "coverartarchive.org", "ia800505.us.archive.org",
        ).forEach { assertTrue(it, HostAllowlist.isAllowed(it)) }
        listOf("apple.com", "evil-musicbrainz.org", "example.com", "fastly.net").forEach { assertFalse(it, HostAllowlist.isAllowed(it)) }
    }

    @Test fun picturesOfSwitchedOffSourcesAreNotUsed() {
        val onlyItunes = ArtSources(deezer = false, itunes = true, musicBrainz = false)
        assertFalse(ArtworkRepository.usable("https://e-cdns-images.dzcdn.net/images/cover/x/250x250-000000-80-0-0.jpg", onlyItunes))
        assertTrue(ArtworkRepository.usable("https://is1-ssl.mzstatic.com/image/thumb/a/300x300bb.jpg", onlyItunes))
        assertFalse(ArtworkRepository.usable("https://coverartarchive.org/release/x/1-250.jpg", onlyItunes))
        assertTrue(ArtworkRepository.usable("", onlyItunes))
        assertTrue(ArtworkRepository.usable("https://lastfm.freetls.fastly.net/i/u/300x300/a.jpg", ArtSources(false, false, false)))
    }

    @Test fun itunesMatching() {
        assertEquals("https://is1.mzstatic.com/a/300x300bb.jpg", ItunesClient.bigger("https://is1.mzstatic.com/a/100x100bb.jpg"))
        val hits = listOf(
            Triple("Other Band", "Fallen", "x"),
            Triple("Evanescence", "Fallen (Deluxe Edition)", "deluxe"),
            Triple("Evanescence", "Fallen", "right"),
        )
        assertEquals("right", ItunesClient.pickAlbum(hits, "Evanescence", "Fallen"))
        assertNull(ItunesClient.pickAlbum(hits, "Nobody", "Fallen"))
        assertEquals("t", ItunesClient.pickTrack(listOf(Triple("Seether & Amy Lee", "Broken", "t")), "Seether", "Broken"))
    }

    @Test fun musicBrainzMatching() {
        val groups = listOf(
            Triple("Someone Else", "Fallen", "a"),
            Triple("Evanescence", "Fallen", "b"),
            Triple("Evanescence", "Fallen!", "c"),
        )
        assertEquals(listOf("b", "c"), MusicBrainzClient.candidates(groups, "Evanescence", "Fallen"))
        assertTrue(MusicBrainzClient.candidates(groups, "Nobody", "Fallen").isEmpty())
    }

    @Test fun lastFmTrackInfoKeepsEverything() {
        val o = Json.parseToJsonElement(
            """{"name":"Song","url":"https://www.last.fm/music/A/_/Song","duration":"215000","listeners":"1200","playcount":"5400",
               "album":{"artist":"A","title":"Album","image":[{"#text":"https://lastfm.freetls.fastly.net/i/u/34s/x.png","size":"small"},{"#text":"https://lastfm.freetls.fastly.net/i/u/300x300/x.png","size":"extralarge"}]},
               "toptags":{"tag":[{"name":"rock"}]},"userplaycount":"7","userloved":"1",
               "wiki":{"published":"12 Mar 2009, 10:00","summary":"Nice song. <a href=\"x\">Read more on Last.fm</a>"}}"""
        ) as JsonObject
        val info = LastFmClient.parseTrackInfo(o)
        assertEquals(215, info.durationSec)
        assertEquals(5400L, info.globalPlaycount)
        assertEquals("Album", info.album)
        assertEquals("https://lastfm.freetls.fastly.net/i/u/300x300/x.png", info.imageUrl)
        assertEquals("Nice song.", info.summary)
        assertEquals(true, info.loved)
        // cache round trip, also old cache entries without the new fields
        assertEquals(info, TrackInfoRepository.decodeLastFm(TrackInfoRepository.encodeLastFm(info)))
        assertEquals(LastFmTrackInfo(listOf("a"), 1, 2, false), TrackInfoRepository.decodeLastFm("""{"tags":["a"],"plays":1,"listeners":2,"loved":false}"""))
    }
}

/** The view's rectangle lies inside each parent up to [root] (nothing clipped or pushed out). */
private fun fullyVisible(v: View, root: View): Boolean {
    var left = 0; var top = 0
    var cur: View = v
    while (true) {
        left += cur.left; top += cur.top
        val parent = cur.parent as? ViewGroup ?: return false
        if (left < 0 || top < 0 || left + v.width > parent.width || top + v.height > parent.height) return false
        if (parent === root) return true
        cur = parent
    }
}

/** Widget: in every size the controls stay inside the widget, even with long German texts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "de-xhdpi")
class WidgetSizesTest {
    @Test fun controlsStayReachableInEverySize() {
        Locale.setDefault(Locale.GERMANY)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val density = ctx.resources.displayMetrics.density
        WidgetUpdater.WIDGET_SIZES.forEach { (wDp, hDp, layout) ->
            listOf(true, false).forEach { light ->
                val views = WidgetUpdater.buildViews(
                    ctx, "Zuletzt gehört", "Ein sehr langer Songtitel, der niemals in eine Zeile passt (Remastered 2026)",
                    "Ein Künstler mit einem wirklich langen Namen", 12_345, 0xFF00A8FF.toInt(),
                    if (light) WidgetColors.LIGHT else WidgetColors.DARK, playing = true, layout = layout,
                )
                val parent = android.widget.FrameLayout(ctx)
                val root = views.apply(ctx, parent)
                val w = (wDp * density).toInt(); val h = (hDp * density).toInt()
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, w, h)
                listOf(R.id.widget_prev, R.id.widget_play, R.id.widget_next).forEach { id ->
                    val v = root.findViewById<View>(id)
                    assertEquals("visible $wDp×$hDp", View.VISIBLE, v.visibility)
                    assertTrue("button fully inside every parent at $wDp×$hDp", fullyVisible(v, root))
                    assertTrue("button big enough $wDp×$hDp", v.height >= (32 * density).toInt())
                }
                // texts stay on one line
                listOf(R.id.widget_label, R.id.widget_title, R.id.widget_subtitle).forEach { id ->
                    val t = root.findViewById<android.widget.TextView>(id)
                    assertTrue("single line", t.lineCount <= 1)
                }
            }
        }
    }
}

/** Logic of the 1.5 analyses (part B). */
class Release15InsightsTest {
    private fun row(uts: Long, artist: String = "A", album: String = "X", track: String = "t$uts") =
        com.scrobblestats.app.data.local.SessionRow(uts, artist, album, track)

    @Test fun sessionsSplitAtLongPauses() {
        // 3 tracks back to back (200 s each), then 40 min break, then 2 tracks
        val rows = listOf(row(0), row(200), row(400, "B"), row(400 + 200 + 2400, "C", "Y"), row(3200, "C", "Y"))
        val s = com.scrobblestats.app.data.InsightsRepository.buildSessions(rows, 30 * 60L) { 200 }
        assertEquals(2, s.size)
        assertEquals(3, s[0].plays)
        assertEquals(600L, s[0].durationSec)       // 0 … 400 + 200
        assertEquals(2, s[0].artists)
        assertEquals("A", s[0].topArtist)
        assertEquals(2, s[1].plays)
        assertEquals(1, s[1].albums)
        // with a 60 min gap everything is one session
        assertEquals(1, com.scrobblestats.app.data.InsightsRepository.buildSessions(rows, 60 * 60L) { 200 }.size)
        assertTrue(com.scrobblestats.app.data.InsightsRepository.buildSessions(emptyList(), 60) { 200 }.isEmpty())
    }

    @Test fun listeningTimeUsesKnownLengths() {
        val known = mapOf("a\u0000x" to com.scrobblestats.app.data.local.TrackLengthEntity("a", "x", 100, "player", 0))
        val t = com.scrobblestats.app.data.InsightsRepository.listeningTime(listOf(Triple("a", "x", 3L), Triple("b", "y", 1L)), known)
        assertEquals(4L, t.totalPlays)
        assertEquals(3L, t.knownPlays)
        assertEquals(3 * 100L + com.scrobblestats.app.data.InsightsRepository.DEFAULT_LENGTH_SEC, t.seconds)
        assertFalse(t.reliable) // 75 % < 80 %
        val all = com.scrobblestats.app.data.InsightsRepository.listeningTime(listOf(Triple("a", "x", 5L)), known)
        assertTrue(all.reliable)
        assertEquals(500L, all.seconds)
    }

    @Test fun climberAndRediscoveries() {
        val list = listOf(
            com.scrobblestats.app.domain.RankedItem(com.scrobblestats.app.domain.ItemKind.ARTIST, "A", null, 50, null, prevRank = 1),
            com.scrobblestats.app.domain.RankedItem(com.scrobblestats.app.domain.ItemKind.ARTIST, "B", null, 40, null, prevRank = 30),
            com.scrobblestats.app.domain.RankedItem(com.scrobblestats.app.domain.ItemKind.ARTIST, "C", null, 30, null, prevRank = 5),
            com.scrobblestats.app.domain.RankedItem(com.scrobblestats.app.domain.ItemKind.ARTIST, "D", null, 20, null, isNew = true),
        )
        assertEquals("B", com.scrobblestats.app.data.InsightsRepository.biggestClimber(list)?.name)
        assertEquals(listOf("D"), com.scrobblestats.app.data.InsightsRepository.rediscovered(list, setOf("a", "b", "c"), setOf("d", "a")).map { it.name })
    }

    @Test fun genreTrendFindsGainAndLoss() {
        val g = com.scrobblestats.app.domain.Genre.entries
        fun p(rock: Double, pop: Double) = com.scrobblestats.app.domain.GenrePoint(0, mapOf(com.scrobblestats.app.domain.Genre.ROCK to rock, com.scrobblestats.app.domain.Genre.POP to pop), 10)
        val (up, down) = com.scrobblestats.app.data.InsightsRepository.trendOf(listOf(p(0.8, 0.2), p(0.6, 0.4), p(0.3, 0.7)))
        assertEquals(com.scrobblestats.app.domain.Genre.POP, up?.first)
        assertEquals(com.scrobblestats.app.domain.Genre.ROCK, down?.first)
        assertEquals(0.5, up!!.second, 1e-9)
        assertTrue(g.isNotEmpty())
        assertNull(com.scrobblestats.app.data.InsightsRepository.trendOf(listOf(p(1.0, 0.0))).first)
    }

    @Test fun subGenresBelongToTheirGenre() {
        val tags = mapOf(
            "Seether" to listOf(
                com.scrobblestats.app.data.local.ArtistTagEntity("Seether", "post-grunge", 100),
                com.scrobblestats.app.data.local.ArtistTagEntity("Seether", "alternative rock", 60),
                com.scrobblestats.app.data.local.ArtistTagEntity("Seether", "seen live", 90),
            ),
            "Nightwish" to listOf(com.scrobblestats.app.data.local.ArtistTagEntity("Nightwish", "symphonic metal", 100)),
        )
        val subs = com.scrobblestats.app.data.TagRepository.subGenres(tags, mapOf("Seether" to 10L, "Nightwish" to 5L))
        val rock = subs[com.scrobblestats.app.domain.Genre.ROCK].orEmpty()
        assertEquals("post-grunge", rock.first().label)
        assertEquals(1.0, rock.sumOf { it.share }, 1e-9)
        assertEquals("symphonic metal", subs[com.scrobblestats.app.domain.Genre.METAL]?.single()?.label)
        assertTrue(subs.values.flatten().none { it.label == "seen live" })
    }

    @Test fun comparePresetsAreValid() {
        val zone = ZoneId.of("Europe/Berlin")
        val presets = com.scrobblestats.app.ui.screens.comparePresets(zone, LocalDate.of(2026, 12, 2))
        assertTrue(presets.size >= 5)
        presets.forEach { (_, p) ->
            assertTrue(p.first.fromUts < p.first.toUts)
            assertTrue(p.second.fromUts < p.second.toUts)
        }
        // "same period one year earlier"
        val r = TimeRange(Period.CUSTOM, LocalDate.of(2026, 1, 1).atStartOfDay(zone).toEpochSecond(), LocalDate.of(2026, 4, 1).atStartOfDay(zone).toEpochSecond())
        val a = CompareUi.shiftYears(r, -1, zone)
        assertEquals(LocalDate.of(2025, 1, 1).atStartOfDay(zone).toEpochSecond(), a.fromUts)
        assertEquals(LocalDate.of(2025, 4, 1).atStartOfDay(zone).toEpochSecond(), a.toUts)
    }
}

/** Notifications and the player cover store (1.5 follow-up). */
class Release15ReportsTest {
    @Test fun weeklyReportCoversTheWeekThatEnded() {
        val sunday = LocalDate.of(2026, 11, 29)
        assertEquals(LocalDate.of(2026, 11, 23), com.scrobblestats.app.data.Reports.reportWeekStart(sunday))
        // late on Monday (Doze): still last week, not the new empty one
        assertEquals(LocalDate.of(2026, 11, 23), com.scrobblestats.app.data.Reports.reportWeekStart(LocalDate.of(2026, 11, 30)))
        assertEquals(LocalDate.of(2026, 11, 23), com.scrobblestats.app.data.Reports.reportWeekStart(LocalDate.of(2026, 12, 5)))
    }

    @Test fun currentStreakFromLocalDays() {
        val today = LocalDate.of(2026, 12, 2)
        val days = setOf(today.minusDays(1), today.minusDays(2), today.minusDays(3), today.minusDays(5))
        assertEquals(3, com.scrobblestats.app.data.Reports.currentStreak(days, today))
        assertEquals(4, com.scrobblestats.app.data.Reports.currentStreak(days + today, today))
        assertEquals(0, com.scrobblestats.app.data.Reports.currentStreak(setOf(today.minusDays(2)), today))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlayerArtStoreTest {
    @Test fun storesAndFindsPlayerCovers() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dir = java.io.File(ctx.cacheDir, "player_art_test").apply { deleteRecursively() }
        val store = com.scrobblestats.app.data.PlayerArtStore(dir)
        val bmp = android.graphics.Bitmap.createBitmap(600, 600, android.graphics.Bitmap.Config.ARGB_8888)
        store.save(bmp, com.scrobblestats.app.data.PlayerArtStore.keysFor("YT Artist", "", "Only On YouTube"))
        // the track key, also found through an album key that carries the track (Recent rows)
        assertTrue(store.local(com.scrobblestats.app.data.ArtKey.Track("yt artist", "only on youtube")) != null)
        assertTrue(store.local(com.scrobblestats.app.data.ArtKey.forScrobble("YT Artist", "Some Album", "Only On YouTube")) != null)
        assertNull(store.local(com.scrobblestats.app.data.ArtKey.Track("YT Artist", "Other")))
        // Last.fm corrected the name → the cover follows
        store.copy(com.scrobblestats.app.data.ArtKey.Track("YT Artist", "Only On YouTube"), com.scrobblestats.app.data.ArtKey.Track("YT Artist", "Only on YouTube (Live)"))
        assertTrue(store.local(com.scrobblestats.app.data.ArtKey.Track("YT Artist", "Only on YouTube (Live)")) != null)
        // the album key alone works when the player sends an album
        store.save(bmp, com.scrobblestats.app.data.PlayerArtStore.keysFor("A", "Album", "T"))
        assertTrue(store.local(com.scrobblestats.app.data.ArtKey.Album("a", "album")) != null)
        assertTrue(dir.listFiles()!!.all { it.length() in 1..200_000 })
    }
}

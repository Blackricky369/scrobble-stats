package com.scrobblestats.app

import androidx.compose.ui.graphics.Color
import com.scrobblestats.app.data.Reports
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.data.StatsRepository
import com.scrobblestats.app.data.TrackInfoRepository
import com.scrobblestats.app.data.remote.DeezerClient
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.domain.AudioStats
import com.scrobblestats.app.domain.BadgeKind
import com.scrobblestats.app.domain.DeezerAlbum
import com.scrobblestats.app.domain.DeezerArtist
import com.scrobblestats.app.domain.DeezerTrack
import com.scrobblestats.app.domain.LastFmTrackInfo
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.SavedFriend
import com.scrobblestats.app.ui.components.nextSelection
import com.scrobblestats.app.ui.screens.heatLevel
import com.scrobblestats.app.ui.theme.DarkPalette
import com.scrobblestats.app.ui.theme.LightPalette
import com.scrobblestats.app.ui.theme.contrastRatio
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Pure logic of the 1.4 features. */
class FeatureLogicTest {

    @Test fun radarAxisCanBeDeselected() {
        assertEquals(3, nextSelection(null, 3))
        assertNull("tapping the selected axis again clears it", nextSelection(3, 3))
        assertEquals(5, nextSelection(3, 5))
    }

    @Test fun accentContrastInBothThemes() {
        AccentScheme.entries.forEach { a ->
            val dark = Color(a.argb)
            val light = Color(a.lightArgb)
            assertTrue("$a dark vs card", contrastRatio(dark, DarkPalette.card) >= 4.5)
            assertTrue("$a dark with black text", contrastRatio(dark, DarkPalette.onAccent) >= 4.5)
            assertTrue("$a light vs white card ${contrastRatio(light, LightPalette.card)}", contrastRatio(light, LightPalette.card) >= 4.5)
            assertTrue("$a light vs light background", contrastRatio(light, LightPalette.background) >= 4.5)
            assertTrue("$a light with white text", contrastRatio(light, LightPalette.onAccent) >= 4.5)
        }
        assertTrue(contrastRatio(LightPalette.textSecondary, LightPalette.card) >= 4.5)
        assertTrue(contrastRatio(LightPalette.textMuted, LightPalette.card) >= 4.5)
        assertTrue(contrastRatio(LightPalette.textPrimary, LightPalette.background) >= 7)
    }

    @Test fun lastFmImageFallback() {
        assertEquals("lastfm.freetls.fastly.net", LastFmImageFallback.alternateHost("lastfm-img.freetls.fastly.net"))
        assertEquals("lastfm-img.freetls.fastly.net", LastFmImageFallback.alternateHost("LASTFM.freetls.fastly.net"))
        assertNull(LastFmImageFallback.alternateHost("cdn-images.dzcdn.net"))
        // the retried host must pass the allowlist too
        assertTrue(HostAllowlist.isAllowed(LastFmImageFallback.alternateHost("lastfm-img.freetls.fastly.net")!!))
    }

    @Test fun hostAllowlist() {
        listOf(
            "ws.audioscrobbler.com", "lastfm.freetls.fastly.net", "lastfm-img.freetls.fastly.net", "lastfm-img2.akamaized.net",
            "www.last.fm", "api.deezer.com", "cdnt-preview.dzcdn.net", "e-cdns-images.dzcdn.net", "cdn-images.dzcdn.net",
        ).forEach { assertTrue(it, HostAllowlist.isAllowed(it)) }
        listOf(
            "evil.com", "last.fm.evil.com", "deezer.com.attacker.net", "fastly.net", "notdeezer.com",
            "evil.freetls.fastly.net", "lastfm-img.freetls.fastly.net.evil.com", "x.lastfm.freetls.fastly.net.evil.com", "evil.akamaized.net",
        )
            .forEach { assertFalse(it, HostAllowlist.isAllowed(it)) }
    }

    @Test fun scrobbleResponseParsing() {
        val many = Json.parseToJsonElement(
            """{"scrobble":[{"artist":{"corrected":"1","#text":"Seether"},"track":{"corrected":"0","#text":"Fine Again"},"album":{"#text":"Disclaimer"},"ignoredMessage":{"code":"0","#text":""}},
               {"artist":{"#text":"X"},"track":{"#text":"Y"},"ignoredMessage":{"code":"3","#text":"Timestamp too old"}}],"@attr":{"accepted":1,"ignored":1}}"""
        ) as JsonObject
        val r = LastFmClient.parseScrobbleResults(many, 2)
        assertTrue(r[0].accepted); assertEquals("Seether", r[0].artist); assertEquals("Disclaimer", r[0].album)
        assertFalse(r[1].accepted); assertEquals(3, r[1].ignoredCode); assertEquals("Timestamp too old", r[1].ignoredMessage)
        // a single scrobble comes back as an object, not as an array
        val one = Json.parseToJsonElement("""{"scrobble":{"artist":{"#text":"A"},"track":{"#text":"B"},"ignoredMessage":{"code":"0","#text":""}},"@attr":{"accepted":1}}""") as JsonObject
        assertTrue(LastFmClient.parseScrobbleResults(one, 1).single().accepted)
        // missing entries count as not accepted
        assertFalse(LastFmClient.parseScrobbleResults(one, 2)[1].accepted)
    }

    @Test fun deezerMatching() {
        fun t(title: String) = DeezerTrack(1, title, 200, 1, false, null, 1, 1, null)
        val cands = listOf(t("Fine Again (Live)") to "Seether", t("Fine Again") to "Seether", t("Fine Again") to "Other")
        assertEquals("Fine Again", DeezerClient.bestMatch(cands, "Seether", "Fine Again")!!.title)
        assertEquals("Fine Again", DeezerClient.bestMatch(listOf(t("Fine Again") to "Seether"), "SEETHER", "fine again - remastered 2011".substringBefore(" - "))!!.title)
        assertNull("other artist is rejected", DeezerClient.bestMatch(listOf(t("Fine Again") to "Somebody"), "Seether", "Fine Again"))
        assertEquals("beyonce", DeezerClient.normalize("Beyoncé"))
    }

    @Test fun deezerPictures() {
        val pic = "https://cdn-images.dzcdn.net/images/artist/0f18e85dd5af1b78ce0bd3e3e3783d94/250x250-000000-80-0-0.jpg"
        val none = "https://cdn-images.dzcdn.net/images/artist//250x250-000000-80-0-0.jpg"
        assertEquals(pic, DeezerClient.pickArtistPicture(listOf("Shinedown" to "x", "Seether" to pic), "seether"))
        assertNull("similar name is no match", DeezerClient.pickArtistPicture(listOf("Seether Tribute Band" to pic), "Seether"))
        assertNull("placeholder picture", DeezerClient.pickArtistPicture(listOf("Seether" to none), "Seether"))
        assertEquals(pic, DeezerClient.pickArtistPicture(listOf("Beyoncé" to pic), "Beyonce"))
        val cover = "https://cdn-images.dzcdn.net/images/cover/1e8/250x250-000000-80-0-0.jpg"
        val deluxe = "https://cdn-images.dzcdn.net/images/cover/910/250x250-000000-80-0-0.jpg"
        val albums = listOf(Triple("Linkin Park", "From Zero (Deluxe Edition)", deluxe), Triple("Linkin Park", "From Zero", cover))
        assertEquals("exact title first", cover, DeezerClient.pickAlbumCover(albums, "Linkin Park", "From Zero"))
        assertEquals(deluxe, DeezerClient.pickAlbumCover(albums, "linkin park", "From Zero (Deluxe Edition)"))
        assertNull("other artist", DeezerClient.pickAlbumCover(listOf(Triple("Someone", "From Zero", cover)), "Linkin Park", "From Zero"))
        assertEquals(
            "https://cdn-images.dzcdn.net/images/cover/abc/250x250-000000-80-0-0.jpg",
            com.scrobblestats.app.data.ArtworkRepository.smallCover("https://cdn-images.dzcdn.net/images/cover/abc/1000x1000-000000-80-0-0.jpg"),
        )
        assertEquals(com.scrobblestats.app.data.ArtKey.Artist("Seether").id, com.scrobblestats.app.data.ArtKey.Artist(" SEETHER ").id)
        assertTrue(com.scrobblestats.app.data.ArtKey.forScrobble("A", "", "T") is com.scrobblestats.app.data.ArtKey.Track)
        assertEquals("under pressure", DeezerClient.normalize("Under Pressure (feat. David Bowie)"))
    }

    @Test fun infoCacheRoundTrip() {
        val e = TrackInfoRepository.DeezerEntry(
            true,
            DeezerTrack(42, "T", 201, 900_000, true, "https://cdnt-preview.dzcdn.net/x.mp3", 7, 8, "https://e-cdns-images.dzcdn.net/c.jpg",
                "2001-02-03", 120.5, -7.3, "USABC0100001", listOf("A (Composer)", "B"), 3, 1, 180, true),
            DeezerAlbum("Label", listOf("Rock", "Alternative"), "album", 12, 3456),
            DeezerArtist(99_000, 15),
        )
        assertEquals(e, TrackInfoRepository.decodeDeezer(TrackInfoRepository.encodeDeezer(e)))
        val notFound = TrackInfoRepository.DeezerEntry(false, null, null, null)
        assertEquals(notFound, TrackInfoRepository.decodeDeezer(TrackInfoRepository.encodeDeezer(notFound)))
        val a = AudioStats(-8.25, -0.4, 0.31, 41.2)
        assertEquals(a, TrackInfoRepository.decodeAudio(TrackInfoRepository.encodeAudio(a)))
        val l = LastFmTrackInfo(listOf("rock", "grunge"), 12, 3_000_000, true)
        assertEquals(l, TrackInfoRepository.decodeLastFm(TrackInfoRepository.encodeLastFm(l)))
        assertNull(TrackInfoRepository.decodeAudio("not json"))
    }

    @Test fun friendsList() {
        val now = 1_000L
        val many = (1..30).map { SavedFriend("u$it", pinned = it == 1, lastUsed = now + it) }
        val trimmed = SettingsRepository.trimFriends(many)
        assertEquals(SettingsRepository.MAX_FRIENDS + 1, trimmed.size)          // 20 recent + pinned one
        assertTrue(trimmed.any { it.name == "u1" && it.pinned })                // oldest, but pinned
        assertFalse(trimmed.any { it.name == "u2" })                             // oldest unpinned dropped
        val round = SettingsRepository.decodeFriends(SettingsRepository.encodeFriends(trimmed))
        assertEquals(trimmed, round)
        assertTrue(SettingsRepository.decodeFriends("garbage").isEmpty())
    }

    @Test fun visiblePeriodsNeverEmpty() {
        assertEquals(Period.entries.toSet(), SettingsRepository.parsePeriods(null))
        assertEquals(Period.entries.toSet(), SettingsRepository.parsePeriods(setOf("NOPE")))
        assertEquals(setOf(Period.D7, Period.ALL), SettingsRepository.parsePeriods(setOf("D7", "ALL", "X")))
    }

    @Test fun badgesAndArtistStreaks() {
        val b = StatsRepository.badges(longest = 31, total = 12_000, artists = 150, nightPlays = 99, bestDay = 130)
        assertTrue(b.first { it.kind == BadgeKind.STREAK && it.threshold == 30L }.achieved)
        assertFalse(b.first { it.kind == BadgeKind.STREAK && it.threshold == 100L }.achieved)
        assertTrue(b.first { it.kind == BadgeKind.SCROBBLES && it.threshold == 10_000L }.achieved)
        assertFalse(b.first { it.kind == BadgeKind.NIGHT }.achieved)
        assertTrue(b.first { it.kind == BadgeKind.DAY }.achieved)

        val today = LocalDate.of(2026, 11, 29)
        val rows = listOf(
            "A" to "2026-11-27", "A" to "2026-11-28", "A" to "2026-11-29",
            "B" to "2026-01-01", "B" to "2026-01-02", "B" to "2026-01-03", "B" to "2026-01-04",
            "C" to "2026-05-05",
        )
        val s = StatsRepository.artistStreaks(rows, today)
        assertEquals(listOf("B", "A"), s.map { it.artist })   // single days are not a streak
        assertEquals(4, s[0].longest); assertEquals(0, s[0].current)
        assertEquals(3, s[1].current); assertEquals(today, s[1].endDate)
    }

    @Test fun heatmapLevels() {
        assertEquals(0, heatLevel(0, 100))
        assertEquals(1, heatLevel(1, 100))
        assertEquals(4, heatLevel(100, 100))
        assertEquals(2, heatLevel(30, 100))
    }

    @Test fun notificationTimes() {
        val evening = LocalTime.of(20, 0)
        assertEquals(Duration.ofHours(2), Reports.delayUntil(LocalDateTime.of(2026, 11, 29, 18, 0), evening))
        assertEquals(Duration.ofHours(23), Reports.delayUntil(LocalDateTime.of(2026, 11, 29, 21, 0), evening))
        // 2026-11-29 is a Sunday
        assertEquals(Duration.ofHours(1), Reports.delayUntilSunday(LocalDateTime.of(2026, 11, 29, 17, 0), LocalTime.of(18, 0)))
        assertEquals(Duration.ofDays(7).minusHours(1), Reports.delayUntilSunday(LocalDateTime.of(2026, 11, 29, 19, 0), LocalTime.of(18, 0)))
        assertEquals(Duration.ofDays(4), Reports.delayUntilSunday(LocalDateTime.of(2026, 11, 25, 18, 0), LocalTime.of(18, 0)))
    }
}

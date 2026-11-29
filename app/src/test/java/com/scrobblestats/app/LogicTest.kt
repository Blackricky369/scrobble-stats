package com.scrobblestats.app

import com.scrobblestats.app.data.Exporter
import com.scrobblestats.app.data.StatsRepository
import com.scrobblestats.app.data.local.ScrobbleEntity
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.ui.components.deltaText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LogicTest {
    private fun item(name: String, artist: String? = null, plays: Long = 1) = RankedItem(ItemKind.TRACK, name, artist, plays, null)

    @Test fun rankDeltas() {
        val prev = listOf(item("A", "x"), item("B", "x"), item("C", "x"))
        val cur = listOf(item("C", "x"), item("A", "x"), item("D", "x"), item("B", "y"))
        val r = StatsRepository.withRankDeltas(cur, prev)
        assertEquals(3, r[0].prevRank)          // C moved 3 -> 1
        assertEquals(1, r[1].prevRank)          // A moved 1 -> 2
        assertTrue(r[2].isNew); assertNull(r[2].prevRank)
        assertTrue("same title, other artist is a different item", r[3].isNew)
    }

    @Test fun deltaFormatting() {
        Locale.setDefault(Locale.ENGLISH)
        assertEquals("▲ 50.0%" to true, deltaText(150, 100))
        assertEquals("▼ 25.0%" to false, deltaText(75, 100))
        assertNull(deltaText(10, 0))
        assertNull(deltaText(10, null))
        Locale.setDefault(Locale.GERMANY)
        assertTrue(deltaText(150, 100)!!.first.startsWith("▲ 50,0"))
    }

    @Test fun csvAndJsonEscaping() {
        val s = ScrobbleEntity(1, 1_700_000_000, "Sigur Rós", "Takk, \"live\"", "Line\nBreak", null)
        assertEquals("1700000000,2023-11-14T22:13:20Z,Sigur Rós,\"Takk, \"\"live\"\"\",\"Line\nBreak\"\n", Exporter.csvLine(s))
        val o = Json.parseToJsonElement(Exporter.jsonObject(s)).jsonObject
        assertEquals("Takk, \"live\"", o["album"]!!.jsonPrimitive.content)
        assertEquals("Line\nBreak", o["track"]!!.jsonPrimitive.content)
    }

    @Test fun summaryCleanup() {
        val raw = "Seether is a rock band &amp; more.  <a href=\"https://www.last.fm/music/Seether\">Read more on Last.fm</a>"
        assertEquals("Seether is a rock band & more.", LastFmClient.cleanSummary(raw))
        assertFalse(LastFmClient.cleanSummary("<b>x</b>").contains("<"))
    }
}

class SyncPlanTest {
    @Test fun windowsCoverEverythingWithoutGaps() {
        val w = com.scrobblestats.app.data.planWindows(registeredUts = 1_000_000, upper = 9_000_000)
        assertEquals(8, w.size)
        assertEquals(0L, w.first().from)
        assertEquals(9_000_000L, w.last().upper)
        w.zipWithNext().forEach { (a, b) -> assertEquals("contiguous", a.upper + 1, b.from) }
        assertTrue(w.all { it.cursor == it.upper && !it.done })
    }

    @Test fun completeFromFollowsNewestUnfinishedSlice() {
        val w = com.scrobblestats.app.data.planWindows(1_000_000, 9_000_000).toMutableList()
        // nothing loaded yet: complete only above the newest slice's cursor (= upper)
        assertEquals(9_000_001L, com.scrobblestats.app.data.completeFrom(w))
        // newest slice half done
        w[7] = w[7].copy(cursor = 8_500_000)
        assertEquals(8_500_001L, com.scrobblestats.app.data.completeFrom(w))
        // newest done, an OLD slice done too – the gap in between limits the range
        w[7] = w[7].copy(done = true); w[0] = w[0].copy(done = true)
        assertEquals(w[6].cursor + 1, com.scrobblestats.app.data.completeFrom(w))
        // all done
        for (i in w.indices) w[i] = w[i].copy(done = true)
        assertEquals(0L, com.scrobblestats.app.data.completeFrom(w))
    }

    @Test fun planSurvivesSaving() {
        val w = com.scrobblestats.app.data.planWindows(1_000_000, 9_000_000).mapIndexed { i, x -> if (i % 2 == 0) x.copy(done = true, cursor = x.from) else x }
        assertEquals(w, com.scrobblestats.app.data.decodePlan(com.scrobblestats.app.data.encodePlan(w)))
        assertNull(com.scrobblestats.app.data.decodePlan("garbage"))
    }
}

class InsightsTest {
    private fun tag(a: String, t: String, w: Int) = com.scrobblestats.app.data.local.ArtistTagEntity(a, t, w)

    @Test fun genreMapping() {
        fun g(t: String) = com.scrobblestats.app.data.TagRepository.genreOf(com.scrobblestats.app.data.TagRepository.normalize(t))
        assertEquals(com.scrobblestats.app.domain.Genre.METAL, g("Nu Metal"))
        assertEquals(com.scrobblestats.app.domain.Genre.ROCK, g("alternative rock"))
        assertEquals(com.scrobblestats.app.domain.Genre.ROCK, g("Grunge"))
        assertEquals(com.scrobblestats.app.domain.Genre.ROCK, g("pop punk"))
        assertEquals(com.scrobblestats.app.domain.Genre.POP, g("synthpop"))
        assertEquals(com.scrobblestats.app.domain.Genre.HIPHOP, g("Hip-Hop"))
        assertEquals(com.scrobblestats.app.domain.Genre.RNB, g("neo-soul"))
        assertEquals(com.scrobblestats.app.domain.Genre.ELECTRONIC, g("Drum and Bass"))
        assertEquals(com.scrobblestats.app.domain.Genre.INDIE, g("indie"))
        assertEquals(com.scrobblestats.app.domain.Genre.JAZZ, g("Classical"))
        assertNull(g("female vocalists")); assertNull(g("german")); assertNull(g("seen live"))
    }

    @Test fun profileSplitsArtistsAcrossGenres() {
        val tags = mapOf(
            "A" to listOf(tag("A", "rock", 100), tag("A", "metal", 100), tag("A", "german", 100)),
            "B" to listOf(tag("B", "pop", 100)),
            "C" to listOf(tag("C", "seen live", 100)),
        )
        val p = com.scrobblestats.app.data.TagRepository.profile(tags, mapOf("A" to 300L, "B" to 100L, "C" to 50L))
        assertEquals(2, p.artistsUsed)
        assertEquals(0.375, p.share(com.scrobblestats.app.domain.Genre.ROCK), 1e-9)   // 150 of 400
        assertEquals(0.375, p.share(com.scrobblestats.app.domain.Genre.METAL), 1e-9)
        assertEquals(0.25, p.share(com.scrobblestats.app.domain.Genre.POP), 1e-9)
        assertEquals(1.0, p.shares.values.sum(), 1e-9)
    }

    @Test fun compatibilityScores() {
        fun ri(n: String, p: Long) = RankedItem(ItemKind.ARTIST, n, null, p, null)
        val g = com.scrobblestats.app.domain.GenreProfile(mapOf(com.scrobblestats.app.domain.Genre.ROCK to 1.0), 1)
        val same = StatsRepository.compatibility(listOf(ri("A", 10), ri("B", 10)), listOf(ri("a", 5), ri("b", 5)), g, g)!!
        assertEquals(100, same.score); assertEquals(listOf("A", "B"), same.sharedArtists.sorted())
        val other = com.scrobblestats.app.domain.GenreProfile(mapOf(com.scrobblestats.app.domain.Genre.POP to 1.0), 1)
        val none = StatsRepository.compatibility(listOf(ri("A", 10)), listOf(ri("Z", 10)), g, other)!!
        assertEquals(0, none.score); assertTrue(none.sharedArtists.isEmpty())
    }

    @Test fun compatibilityNeedsData() {
        fun ri(n: String, p: Long) = RankedItem(ItemKind.ARTIST, n, null, p, null)
        val g = com.scrobblestats.app.domain.GenreProfile(mapOf(com.scrobblestats.app.domain.Genre.ROCK to 1.0), 1)
        val empty = com.scrobblestats.app.domain.GenreProfile(emptyMap(), 0)
        // friend with 0 scrobbles used to show 30 % (empty genre profile = 50 % genre match)
        assertNull(StatsRepository.compatibility(listOf(ri("A", 100)), emptyList(), g, empty))
        assertNull("too few scrobbles", StatsRepository.compatibility(listOf(ri("A", 100)), listOf(ri("A", 3)), g, g))
        assertNull("no genre tags", StatsRepository.compatibility(listOf(ri("A", 100)), listOf(ri("A", 30)), g, empty))
        assertNull("own side empty", StatsRepository.compatibility(emptyList(), listOf(ri("A", 30)), empty, g))
    }

    @Test fun streaks() {
        val today = java.time.LocalDate.of(2026, 11, 28)
        val days = sortedSetOf(today.minusDays(10), today.minusDays(9), today.minusDays(8), today.minusDays(7), today.minusDays(1), today)
        val (current, longest, end) = StatsRepository.streakStats(days, today)
        assertEquals(2, current); assertEquals(4, longest); assertEquals(today.minusDays(7), end)
        // streak still counts when today has no scrobble yet
        assertEquals(1, StatsRepository.streakStats(sortedSetOf(today.minusDays(1)), today).first)
        assertEquals(0, StatsRepository.streakStats(sortedSetOf(today.minusDays(3)), today).first)
    }
}

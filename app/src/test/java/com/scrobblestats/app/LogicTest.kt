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

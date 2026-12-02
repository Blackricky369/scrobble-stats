package com.scrobblestats.app

import com.scrobblestats.app.scrobble.PlaybackTracker
import com.scrobblestats.app.scrobble.PlaybackTracker.Event
import com.scrobblestats.app.scrobble.ScrobbleRules
import com.scrobblestats.app.scrobble.TrackMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrobbleRulesTest {
    private fun meta(track: String = "Song", durationMs: Long = 200_000) = TrackMeta("Artist", track, "Album", "", durationMs)

    @Test fun lastFmThreshold() {
        assertNull("30 s or less is never scrobbled", ScrobbleRules.thresholdMs(30_000))
        assertEquals(15_500L, ScrobbleRules.thresholdMs(31_000))
        assertEquals(100_000L, ScrobbleRules.thresholdMs(200_000))      // half
        assertEquals(240_000L, ScrobbleRules.thresholdMs(20 * 60_000))  // 4 minutes cap
        assertEquals(240_000L, ScrobbleRules.thresholdMs(0))           // unknown length
    }

    @Test fun tooOld() {
        val now = 2_000_000_000L
        assertTrue(ScrobbleRules.isTooOld(now - 15 * 86_400, now))
        assertTrue(!ScrobbleRules.isTooOld(now - 13 * 86_400, now))
    }

    @Test fun cleansTypicalSpellings() {
        assertEquals("Hey Jude", ScrobbleRules.cleanTitle("Hey Jude - Remastered 2015"))
        assertEquals("Hey Jude", ScrobbleRules.cleanTitle("Hey Jude (Remastered 2009)"))
        assertEquals("Hey Jude", ScrobbleRules.cleanTitle("Hey Jude [2011 Remaster]"))
        assertEquals("Under Pressure", ScrobbleRules.cleanTitle("Under Pressure (feat. David Bowie)"))
        assertEquals("Under Pressure", ScrobbleRules.cleanTitle("Under Pressure - feat. David Bowie"))
        assertEquals("Song", ScrobbleRules.cleanTitle("Song (Explicit)"))
        assertEquals("Remaster", ScrobbleRules.cleanTitle("Remaster"))       // never empty
        assertEquals("Live (Acoustic)", ScrobbleRules.cleanTitle("Live (Acoustic)")) // other brackets stay
        assertEquals("Queen", ScrobbleRules.cleanArtist("Queen feat. David Bowie"))
        assertEquals("Queen", ScrobbleRules.cleanArtist("Queen, ft. David Bowie"))
        assertEquals("Seether", ScrobbleRules.cleanArtist("Seether - Topic"))
        assertEquals("Evanescence", ScrobbleRules.cleanArtist("EvanescenceVEVO"))
        assertEquals("Abbey Road", ScrobbleRules.cleanAlbum("Abbey Road (Remastered)"))
        val c = ScrobbleRules.correct(TrackMeta("A ft. B", "T (Remastered 2001)", "Al", "A ft. B", 100))
        assertEquals(TrackMeta("A", "T", "Al", "A", 100), c)
    }

    @Test fun scrobblesAfterHalfTheTrackAndReportsNowPlaying() {
        val t = PlaybackTracker("player")
        val start = 1_000_000L
        val e1 = t.update(meta(), playing = true, positionMs = 0, nowMs = start)
        assertEquals(listOf(Event.NowPlaying(meta())), e1)
        assertEquals(100_000L, t.msUntilThreshold(start))
        assertTrue(t.tick(start + 99_000).isEmpty())
        val e2 = t.tick(start + 100_000)
        assertEquals(1, e2.size)
        val s = e2[0] as Event.Scrobble
        assertEquals(start / 1000, s.startedAtSec)
        assertTrue("only once per play", t.tick(start + 150_000).isEmpty())
    }

    @Test fun pausesDoNotCount() {
        val t = PlaybackTracker("p")
        t.update(meta(), true, 0, 0)
        t.update(meta(), false, 60_000, 60_000)          // 60 s played, paused
        assertNull(t.msUntilThreshold(500_000))          // nothing scheduled while paused
        assertTrue(t.tick(500_000).isEmpty())
        t.update(meta(), true, 60_000, 500_000)          // resume
        assertEquals(40_000L, t.msUntilThreshold(500_000))
        assertTrue(t.tick(540_000).single() is Event.Scrobble)
    }

    @Test fun skippedTrackIsNotScrobbledButNextOneIs() {
        val t = PlaybackTracker("p")
        t.update(meta("A"), true, 0, 0)
        val e = t.update(meta("B"), true, 0, 50_000)     // skipped after 50 s
        assertEquals(listOf(Event.NotCounted(meta("A"), 50_000, 100_000, "p"), Event.NowPlaying(meta("B"))), e)
        val e2 = t.update(meta("C"), true, 0, 160_000)    // B played 110 s → counts on switch
        assertTrue(e2[0] is Event.Scrobble && (e2[0] as Event.Scrobble).meta.track == "B")
        assertTrue(e2[1] is Event.NowPlaying)
    }

    @Test fun repeatOneScrobblesAgain() {
        val t = PlaybackTracker("p")
        t.update(meta(), true, 0, 0)
        t.update(meta(), true, 150_000, 150_000)          // past threshold
        assertTrue(t.tick(150_000).isEmpty())             // already scrobbled in update
        val again = t.update(meta(), true, 1_000, 201_000) // position jumped back: new play
        assertTrue(again.any { it is Event.NowPlaying })
        assertTrue(t.tick(301_000).single() is Event.Scrobble)
    }

    @Test fun shortTracksNeverCount() {
        val t = PlaybackTracker("p")
        t.update(meta(durationMs = 25_000), true, 0, 0)
        assertTrue(t.tick(600_000).isEmpty())
        assertNull(t.msUntilThreshold(0))
    }

    @Test fun lateDurationIsPickedUp() {
        val t = PlaybackTracker("p")
        t.update(meta(durationMs = 0), true, 0, 0)
        assertEquals(240_000L, t.msUntilThreshold(0))
        t.update(meta(durationMs = 120_000), true, 1_000, 1_000)
        assertEquals(59_000L, t.msUntilThreshold(1_000))
    }

    /** Typical player: next title arrives while buffering, playback starts a moment later. */
    @Test fun titleChangeWhileBufferingStillReportsNowPlayingAndScrobbles() {
        val t = PlaybackTracker("p")
        t.update(meta("A"), true, 0, 0)
        val atEnd = t.update(meta("A"), false, 200_000, 200_000)          // end of A: state leaves PLAYING
        assertTrue(atEnd.single() is Event.Scrobble)                       // A counted
        val buffering = t.update(meta("B"), false, 0, 200_500)             // B announced while buffering
        assertTrue("no now playing before it plays", buffering.none { it is Event.NowPlaying })
        val starts = t.update(meta("B"), true, 0, 201_000)                 // B starts
        assertEquals(listOf(Event.NowPlaying(meta("B"))), starts)
        assertTrue(t.update(meta("B"), true, 500, 201_500).isEmpty())     // only once
        val s = t.tick(301_000).single() as Event.Scrobble
        assertEquals("timestamp = start of playback", 201L, s.startedAtSec)
    }

    @Test fun trackStartedPausedReportsOnPlay() {
        val t = PlaybackTracker("p")
        assertTrue(t.update(meta(), false, 0, 0).isEmpty())
        assertEquals(listOf(Event.NowPlaying(meta())), t.update(meta(), true, 0, 10_000))
    }
}

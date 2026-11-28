package com.scrobblestats.app

import androidx.compose.ui.geometry.Rect
import com.scrobblestats.app.data.TagRepository
import com.scrobblestats.app.data.local.ArtistTagEntity
import com.scrobblestats.app.ui.components.placeWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TagAndLayoutTest {
    @Test fun tagWeightingMergesVariantsAndFilters() {
        val tags = mapOf(
            "Seether" to listOf(
                ArtistTagEntity("Seether", "post-grunge", 100), ArtistTagEntity("Seether", "Post Grunge", 40),
                ArtistTagEntity("Seether", "seen live", 90), ArtistTagEntity("Seether", "rock", 80),
                ArtistTagEntity("Seether", "south african", 5),
            ),
            "Nirvana" to listOf(
                ArtistTagEntity("Nirvana", "Grunge", 100), ArtistTagEntity("Nirvana", "rock", 60),
                ArtistTagEntity("Nirvana", "Seether", 30),
            ),
        )
        val cloud = TagRepository.compute(tags, mapOf("Seether" to 100L, "Nirvana" to 50L), setOf("seether", "nirvana"), 2)
        val byKey = cloud.words.associateBy { TagRepository.normalize(it.label) }
        // variants merged per artist (max, not sum): post grunge = 100 plays × 1.0
        assertEquals(100.0, byKey.getValue("post grunge").weight, 1e-9)
        assertEquals("post-grunge", byKey.getValue("post grunge").label)
        // rock = 100×0.8 + 50×0.6
        assertEquals(110.0, byKey.getValue("rock").weight, 1e-9)
        assertEquals(listOf("Seether", "Nirvana"), byKey.getValue("rock").topArtists)
        assertFalse("blocklist", "seen live" in byKey)
        assertFalse("below min weight", "south african" in byKey)
        assertFalse("artist names", "seether" in byKey)
        assertEquals(1.0, cloud.words.sumOf { it.share }, 1e-9)
        assertEquals("rock", cloud.words.first().label)
    }

    @Test fun umlautSpellingsMatchArtistNames() {
        assertEquals(TagRepository.normalize("Böhse Onkelz"), TagRepository.normalize("Boehse-Onkelz"))
    }

    @Test fun wordsNeverOverlapAndStayInside() {
        val rnd = Random(7)
        val sizes = List(60) { i -> (40f + rnd.nextFloat() * 260f) * (1f - i / 90f) to (20f + 50f * (1f - i / 60f)) }
        val w = 1000f; val h = 1150f
        val spots = placeWords(sizes, w, h, 4f)
        val rects = spots.mapIndexedNotNull { i, o -> o?.let { Rect(it.x, it.y, it.x + sizes[i].first, it.y + sizes[i].second) } }
        println("placed ${rects.size}/${sizes.size}")
        assertTrue(rects.size >= 50)
        rects.forEach { assertTrue(it.left >= 0 && it.top >= 0 && it.right <= w && it.bottom <= h) }
        for (i in rects.indices) for (j in i + 1 until rects.size) assertFalse("overlap $i/$j", rects[i].overlaps(rects[j]))
    }
}

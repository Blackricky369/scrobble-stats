package com.scrobblestats.app

import com.scrobblestats.app.data.local.ScrobbleDedup
import com.scrobblestats.app.data.local.ScrobbleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Own scrobbles in the player's spelling must not be counted a second time after the sync. */
class ScrobbleDedupTest {
    private fun row(id: Long, uts: Long, artist: String, track: String, album: String = "", image: String? = null) =
        ScrobbleEntity(id, uts, artist, album, track, image)

    @Test fun syncReplacesOwnSpellingWithLastFms() {
        val own = row(1, 100, "MAPHRA", "LIED", "Album", "http://own")
        val remote = row(0, 100, "Maphra", "Lied", "Album", null)
        val plan = ScrobbleDedup.reconcile(listOf(remote), listOf(own))
        assertTrue(plan.deleteIds.isEmpty())
        assertEquals(listOf(ScrobbleDedup.Rewrite(1, "Maphra", "Album", "Lied", "http://own")), plan.rewrites)
    }

    @Test fun syncRemovesUnicodeVariantKeepsLastFmRow() {
        // NOCASE only folds ASCII: "ÄRZTE" and "Ärzte" both got inserted
        val own = row(1, 100, "DIE ÄRZTE", "Lied", image = "http://own")
        val synced = row(2, 100, "Die Ärzte", "Lied")
        val plan = ScrobbleDedup.reconcile(listOf(synced.copy(id = 0)), listOf(own, synced))
        assertEquals(listOf(1L), plan.deleteIds)
        assertEquals(listOf(ScrobbleDedup.Rewrite(2, "Die Ärzte", "", "Lied", "http://own")), plan.rewrites)
    }

    @Test fun nothingToDoForIdenticalRowsOrOtherPlays() {
        val stored = listOf(row(1, 100, "Maphra", "Lied", image = "x"), row(2, 101, "Maphra", "Lied"), row(3, 100, "Linkin Park", "Numb"))
        val remote = listOf(row(0, 100, "Maphra", "Lied", image = "y"), row(0, 100, "Linkin Park", "Numb"))
        assertTrue(ScrobbleDedup.reconcile(remote, stored).isEmpty)
        assertTrue(ScrobbleDedup.cleanup(stored).isEmpty)
    }

    @Test fun cleanupKeepsNewestRowAndItsCover() {
        val rows = listOf(row(5, 100, "MAPHRA", "LIED", image = "http://own"), row(9, 100, "Maphra", "Lied"), row(7, 200, "A", "B"))
        val plan = ScrobbleDedup.cleanup(rows)
        assertEquals(listOf(5L), plan.deleteIds)
        assertEquals(listOf(ScrobbleDedup.Rewrite(9, "Maphra", "", "Lied", "http://own")), plan.rewrites)
    }
}

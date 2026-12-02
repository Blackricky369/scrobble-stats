package com.scrobblestats.app.data.local

import java.util.Locale

/**
 * Keeps one row per scrobble when the same play exists in different spellings – e.g. an own scrobble
 * stored with the player's "MAPHRA" and the synced Last.fm copy "Maphra" (same time, same names ignoring case).
 * Pure logic, used by the v4 → v5 migration and by every sync page.
 */
object ScrobbleDedup {
    data class Rewrite(val id: Long, val artist: String, val album: String, val track: String, val imageUrl: String?)
    data class Plan(val deleteIds: List<Long>, val rewrites: List<Rewrite>) {
        val isEmpty get() = deleteIds.isEmpty() && rewrites.isEmpty()
    }

    /** Same play: same second, same artist and track ignoring case (full Unicode, unlike SQLite's NOCASE). */
    fun key(uts: Long, artist: String, track: String) =
        Triple(uts, artist.trim().lowercase(Locale.ROOT), track.trim().lowercase(Locale.ROOT))

    private fun ScrobbleEntity.key() = key(uts, artist, track)
    private fun String?.blank() = isNullOrBlank()

    /** Stored rows only: the newest row (= the synced one) of each group stays and keeps a cover if any row had one. */
    fun cleanup(rows: List<ScrobbleEntity>): Plan {
        val deletes = ArrayList<Long>()
        val rewrites = ArrayList<Rewrite>()
        rows.groupBy { it.key() }.values.filter { it.size > 1 }.forEach { group ->
            val keep = group.maxBy { it.id }
            deletes += group.filter { it.id != keep.id }.map { it.id }
            if (keep.imageUrl.blank()) {
                group.firstOrNull { !it.imageUrl.blank() }?.let { rewrites += Rewrite(keep.id, keep.artist, keep.album, keep.track, it.imageUrl) }
            }
        }
        return Plan(deletes, rewrites)
    }

    /**
     * After a sync page was inserted: [remote] are Last.fm's entries, [stored] all rows at their times.
     * Last.fm is the reference – one row per play stays, in Last.fm's spelling, with a cover if known.
     */
    fun reconcile(remote: List<ScrobbleEntity>, stored: List<ScrobbleEntity>): Plan {
        val byKey = stored.groupBy { it.key() }
        val deletes = ArrayList<Long>()
        val rewrites = ArrayList<Rewrite>()
        remote.distinctBy { it.key() }.forEach { e ->
            val group = byKey[e.key()].orEmpty()
            if (group.isEmpty()) return@forEach
            val keep = group.firstOrNull { it.artist == e.artist && it.track == e.track } ?: group.maxBy { it.id }
            deletes += group.filter { it.id != keep.id }.map { it.id }
            val image = keep.imageUrl.takeUnless { it.blank() }
                ?: e.imageUrl.takeUnless { it.blank() }
                ?: group.firstOrNull { !it.imageUrl.blank() }?.imageUrl
                ?: keep.imageUrl
            if (keep.artist != e.artist || keep.album != e.album || keep.track != e.track || keep.imageUrl != image) {
                rewrites += Rewrite(keep.id, e.artist, e.album, e.track, image)
            }
        }
        return Plan(deletes, rewrites)
    }
}

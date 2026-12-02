package com.scrobblestats.app.data

import android.graphics.Bitmap
import androidx.core.graphics.scale
import androidx.core.net.toUri
import com.scrobblestats.app.ErrorLog
import java.io.File
import java.security.MessageDigest

/**
 * Covers the player apps put into their media sessions (seen by live mode), kept on the device.
 * Songs only on YouTube Music & co. have no cover on Last.fm or Deezer – with this store
 * "Recent", rankings and detail pages show the same cover as "now playing". Local, no internet.
 */
class PlayerArtStore(private val dir: File) {

    private fun fileFor(id: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, "$hash.jpg")
    }

    /** File URI of a stored cover for [key] (an album key also tries its track), or null. */
    fun local(key: ArtKey): String? {
        val ids = buildList {
            add(key.id)
            if (key is ArtKey.Album && key.track != null) add(ArtKey.Track(key.artist, key.track).id)
        }
        return ids.firstNotNullOfOrNull { id -> fileFor(id).takeIf { it.isFile && it.length() > 0 } }?.toUri()?.toString()
    }

    /** Stores [bitmap] under every key (track, album, raw and corrected names). */
    fun save(bitmap: Bitmap, keys: Collection<ArtKey>) {
        if (keys.isEmpty()) return
        runCatching {
            dir.mkdirs()
            val files = keys.map { fileFor(it.id) }.distinct()
            if (files.all { it.isFile }) { files.forEach { it.setLastModified(System.currentTimeMillis()) }; return }
            val max = maxOf(bitmap.width, bitmap.height)
            val scaled = if (max > MAX_PX) bitmap.scale(bitmap.width * MAX_PX / max, bitmap.height * MAX_PX / max) else bitmap
            val first = files.first()
            val tmp = File(dir, first.name + ".tmp")
            tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (scaled !== bitmap) scaled.recycle()
            files.forEach { f -> tmp.copyTo(f, overwrite = true) }
            tmp.delete()
        }.onFailure { ErrorLog.log("art", "player cover not stored", it) }
    }

    /** Last.fm corrected the names of a scrobble: the cover follows. */
    fun copy(from: ArtKey, to: ArtKey) {
        if (from.id == to.id) return
        runCatching {
            val src = fileFor(from.id).takeIf { it.isFile } ?: return
            val dst = fileFor(to.id)
            if (!dst.isFile) src.copyTo(dst)
        }
    }

    fun bytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    /** Keeps the most recently used [MAX_FILES] covers. */
    fun cleanUp() {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(MAX_FILES).forEach { it.delete() }
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    companion object {
        private const val MAX_PX = 300
        const val MAX_FILES = 4000

        /** Keys a played track is stored under (track and album, with the names as given). */
        fun keysFor(artist: String, album: String, track: String): List<ArtKey> = buildList {
            if (artist.isNotBlank() && track.isNotBlank()) add(ArtKey.Track(artist, track))
            if (artist.isNotBlank() && album.isNotBlank()) add(ArtKey.Album(artist, album))
        }
    }
}

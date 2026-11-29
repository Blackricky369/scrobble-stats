package com.scrobblestats.app

import com.scrobblestats.app.data.remote.DeezerClient
import com.scrobblestats.app.data.remote.LastFmClient
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Live check of the song info sources (runs only together with the other live tests). */
class DeezerLiveTest {
    private val http = OkHttpClient.Builder().addInterceptor(HostAllowlist()).build()
    private val deezer = DeezerClient(http)

    @Test fun songAlbumArtistAndPreview() = runBlocking {
        TestCreds.require()
        val t = deezer.findTrack("Seether", "Fine Again")
        assertNotNull(t); t!!
        assertEquals("Fine Again", t.title)
        assertTrue((t.durationSec ?: 0) > 200)
        val d = deezer.trackDetails(t)
        println("deezer: $d")
        assertTrue(d.detailsLoaded)
        assertNotNull(d.isrc)
        assertNotNull(d.releaseDate)
        assertTrue(d.contributors.orEmpty().isNotEmpty())
        val album = deezer.album(d.albumId!!)
        println("album: $album")
        assertTrue((album.tracks ?: 0) > 5)
        val artist = deezer.artist(d.artistId!!)
        println("artist: $artist")
        assertTrue((artist.fans ?: 0) > 1000)
        d.previewUrl?.let { url ->
            val f = File.createTempFile("preview", ".mp3")
            deezer.downloadPreview(url, f)
            assertTrue("preview size ${f.length()}", f.length() > 100_000)
            f.delete()
        }
        assertNull("nonsense is not matched", deezer.findTrack("Qxqzzv Nobody", "Zzqv Nothing 123"))
    }

    @Test fun lastFmTrackInfo() = runBlocking {
        val creds = TestCreds.require()
        val info = LastFmClient(http).trackInfo(creds.apiKey, "Seether", "Fine Again", creds.username)
        println("last.fm: $info")
        assertNotNull(info)
        assertTrue((info!!.listeners ?: 0) > 1000)
        assertTrue(info.tags.isNotEmpty())
    }
}

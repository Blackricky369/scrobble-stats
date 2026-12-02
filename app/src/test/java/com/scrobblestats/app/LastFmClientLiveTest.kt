package com.scrobblestats.app

import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.data.remote.LastFmException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Hits the real Last.fm API to verify the defensive JSON parsing. */
class LastFmClientLiveTest {
    private val client = LastFmClient(OkHttpClient())
    private val key get() = TestCreds.require().apiKey
    private val user get() = TestCreds.require().username

    @Test fun userInfo() = runBlocking {
        val p = client.userInfo(key, user)
        println("profile: $p")
        assertTrue(user.equals(p.name, ignoreCase = true))
        assertTrue(p.registeredUts > 1_000_000_000)
        assertTrue(p.playcount > 0)
    }

    @Test fun recentTracksAndCharts() = runBlocking {
        val page = client.recentTracks(key, user, limit = 200)
        println("recent: total=${page.total} pages=${page.totalPages} first=${page.tracks.firstOrNull()}")
        assertTrue(page.tracks.isNotEmpty())
        assertTrue(page.tracks.filter { !it.nowPlaying }.all { it.uts != null && it.artist.isNotBlank() })

        val artists = client.topArtists(key, user, "1month", 50)
        val albums = client.topAlbums(key, user, "overall", 50)
        val tracks = client.topTracks(key, user, "7day", 50)
        println("top artists 1month: total=${artists.total} ${artists.items.take(3)}")
        println("top albums overall: ${albums.items.take(2)}")
        println("top tracks 7day: ${tracks.items.take(2)}")
        assertTrue(albums.items.isNotEmpty() && albums.items.first().subtitle != null)

        val now = System.currentTimeMillis() / 1000
        val weekly = client.weeklyArtistChart(key, user, now - 60 * 86400L, now)
        val weeklyAlbums = client.weeklyAlbumChart(key, user, now - 270 * 86400L, now)
        println("weekly 60d artists: ${weekly.take(3)}; 9m albums: ${weeklyAlbums.size}")
        assertTrue(weekly.isNotEmpty())
        println("now playing: ${client.nowPlaying(key, user)}")
        println("count 30d: ${client.scrobbleCount(key, user, now - 30 * 86400L, now)}")
        val tags = client.artistTopTags(key, artists.items.first().name)
        println("tags of ${artists.items.first().name}: ${tags.take(6)}")
        assertTrue(tags.isNotEmpty())
        assertTrue(client.artistTopTags(key, "zzzz-no-such-artist-qqq-123456").isEmpty())
    }

    /**
     * Last.fm moved its images to a new CDN host once (lastfm-img.freetls.fastly.net) and the app
     * blocked all covers. Every image host the API hands out must pass the app's allowlist – and load.
     */
    @Test fun imageHostsAreAllowed() = runBlocking {
        val urls = buildList {
            addAll(client.recentTracks(key, user, limit = 50).tracks.mapNotNull { it.imageUrl })
            addAll(client.topAlbums(key, user, "overall", 20).items.mapNotNull { it.imageUrl })
            client.userInfo(key, "rj").imageUrl?.let { add(it) } // profile picture
        }
        println("image hosts: ${urls.map { it.toHttpUrl().host }.toSet()}")
        assertTrue("no image URLs at all", urls.isNotEmpty())
        urls.forEach { u ->
            val host = u.toHttpUrl().host
            assertTrue("blocked image host $host ($u)", HostAllowlist.isAllowed(host))
        }
        val http = OkHttpClient.Builder().addInterceptor(HostAllowlist()).build()
        http.newCall(okhttp3.Request.Builder().url(urls.first()).build()).execute().use { res ->
            assertEquals(200, res.code)
            assertTrue(res.header("Content-Type").orEmpty().startsWith("image/"))
        }
    }

    /** Both Last.fm image hosts are allowed and serve images; the fallback finds an image on either. */
    @Test fun bothImageHostsWork() = runBlocking {
        val url = client.topAlbums(key, user, "overall", 20).items.firstNotNullOfOrNull { it.imageUrl }
            ?: client.recentTracks(key, user, limit = 50).tracks.firstNotNullOfOrNull { it.imageUrl }
            ?: return@runBlocking
        val path = url.toHttpUrl().encodedPath
        val plain = OkHttpClient.Builder().addInterceptor(HostAllowlist()).build()
        val codes = listOf(LastFmImageFallback.NEW_HOST, LastFmImageFallback.OLD_HOST).associateWith { host ->
            plain.newCall(okhttp3.Request.Builder().url("https://$host$path").build()).execute().use { it.code }
        }
        println("image $path per host: $codes")
        assertTrue("no Last.fm image host answers", codes.values.any { it == 200 })
        // with the fallback every host gives the picture
        val withFallback = OkHttpClient.Builder().addInterceptor(HostAllowlist()).addInterceptor(LastFmImageFallback()).build()
        listOf(LastFmImageFallback.NEW_HOST, LastFmImageFallback.OLD_HOST).forEach { host ->
            withFallback.newCall(okhttp3.Request.Builder().url("https://$host$path").build()).execute().use { res ->
                assertEquals("via $host", 200, res.code)
                assertTrue(res.header("Content-Type").orEmpty().startsWith("image/"))
            }
        }
    }

    @Test fun unknownUserGivesError() = runBlocking {
        try {
            client.userInfo(key, "this-user-should-not-exist-xyz-123456")
            fail("expected error")
        } catch (e: LastFmException) {
            println("error: ${e.code} ${e.message}")
            assertEquals(6, e.code)
        }
    }

    @Test fun invalidKeyGivesError() = runBlocking {
        try {
            client.userInfo("0".repeat(32), user)
            fail("expected error")
        } catch (e: LastFmException) {
            println("error: ${e.code} ${e.message}")
            assertEquals(10, e.code)
        }
    }
}

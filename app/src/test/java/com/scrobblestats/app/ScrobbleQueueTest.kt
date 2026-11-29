package com.scrobblestats.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.local.QueuedScrobble
import com.scrobblestats.app.data.local.ScrobbleEntity
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.data.remote.RateLimiter
import com.scrobblestats.app.scrobble.ScrobbleRepository
import com.scrobblestats.app.scrobble.SubmitOutcome
import com.scrobblestats.app.scrobble.TrackMeta
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.URLDecoder

/** Offline queue: duplicates, batches, refused and too old scrobbles, dead zones – against a fake Last.fm. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ScrobbleQueueTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val now = System.currentTimeMillis() / 1000

    /** Fake Last.fm: records every call, answers track.scrobble and user.getRecentTracks. */
    private class FakeLastFm {
        val calls = mutableListOf<Map<String, String>>()
        var offline = false
        var remoteRecent: List<Triple<String, String, Long>> = emptyList()
        var ignoreTrack: String? = null

        val client = OkHttpClient.Builder().addInterceptor { chain ->
            if (offline) throw IOException("no network")
            val req = chain.request()
            val raw = if (req.method == "POST") Buffer().also { req.body!!.writeTo(it) }.readUtf8() else req.url.encodedQuery.orEmpty()
            val params = raw.split("&").filter { it.contains("=") }.associate {
                URLDecoder.decode(it.substringBefore("="), "UTF-8") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
            }
            calls += params
            val body = when (params["method"]) {
                "track.scrobble" -> {
                    val n = params.keys.count { it.startsWith("artist[") }
                    val items = (0 until n).joinToString(",") { i ->
                        val code = if (params["track[$i]"] == ignoreTrack) 1 else 0
                        """{"artist":{"#text":"${params["artist[$i]"]}"},"track":{"#text":"${params["track[$i]"]}"},"album":{"#text":"${params["album[$i]"].orEmpty()}"},"ignoredMessage":{"code":"$code","#text":"${if (code == 1) "Artist ignored" else ""}"}}"""
                    }
                    """{"scrobbles":{"scrobble":[$items],"@attr":{"accepted":$n}}}"""
                }
                "user.getrecenttracks" -> {
                    val t = remoteRecent.joinToString(",") { (a, tr, uts) -> """{"artist":{"#text":"$a"},"name":"$tr","album":{"#text":""},"date":{"uts":"$uts"}}""" }
                    """{"recenttracks":{"track":[$t],"@attr":{"page":"1","totalPages":"1","total":"${remoteRecent.size}"}}}"""
                }
                "track.updateNowPlaying" -> """{"nowplaying":{}}"""
                else -> """{"error":3,"message":"Invalid method"}"""
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
    }

    private fun setup(fake: FakeLastFm, session: Boolean = true): Pair<AppDatabase, ScrobbleRepository> {
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val client = LastFmClient(fake.client, limiter = RateLimiter(0))
        val repo = ScrobbleRepository(SettingsRepository(ctx), client, db, sessionProvider = {
            if (session) ScrobbleRepository.Session("me", "k".repeat(32), "secret", "sk") else null
        })
        return db to repo
    }

    private fun meta(track: String, artist: String = "Seether") = TrackMeta(artist, track, "Album", "", 240_000)

    @Test fun enqueueDetectsDuplicates() = runBlocking {
        val (db, repo) = setup(FakeLastFm())
        assertTrue(repo.enqueue(meta("Fine Again"), now - 300, "p"))
        assertFalse("same play reported twice", repo.enqueue(meta("Fine Again"), now - 290, "p2"))
        assertFalse("case-insensitive", repo.enqueue(meta("FINE AGAIN"), now - 310, "p"))
        assertTrue("repeat one: next play of the same song", repo.enqueue(meta("Fine Again"), now - 300 + 240, "p"))
        // already in the synced history (the player scrobbled by itself)
        db.scrobbleDao().insertAll(listOf(ScrobbleEntity(uts = now - 1000, artist = "Seether", album = "", track = "Broken", imageUrl = null)))
        assertFalse(repo.enqueue(meta("Broken"), now - 1010, "p"))
        assertEquals(2, db.queueDao().count())
    }

    @Test fun submitsInBatchesAndHandlesRefusals() = runBlocking {
        val fake = FakeLastFm().apply { ignoreTrack = "Ignored" }
        val (db, repo) = setup(fake)
        repeat(60) { i -> repo.enqueue(meta("Song $i", artist = "Artist $i"), now - 3600 + i * 30, "p") }
        repo.enqueue(meta("Ignored", artist = "Bot"), now - 100, "p")
        repo.enqueue(meta("Ancient"), now - 20 * 86_400, "p")   // older than 14 days
        assertEquals(SubmitOutcome.DONE, repo.submitPending(now))
        val scrobbleCalls = fake.calls.filter { it["method"] == "track.scrobble" }
        assertEquals("61 fresh scrobbles → 2 requests (50 + 11)", 2, scrobbleCalls.size)
        assertTrue(scrobbleCalls.all { it["sk"] == "sk" && it["api_sig"]?.length == 32 })
        val left = db.queueDao().observeAll().first()
        assertEquals(listOf("Ancient", "Ignored"), left.map { it.track }.sorted())
        assertTrue(left.all { it.status == QueuedScrobble.STATUS_REJECTED })
        assertEquals(ScrobbleRepository.TOO_OLD, left.first { it.track == "Ancient" }.lastError)
        // accepted scrobbles appear in the local history right away
        assertEquals(60L, db.scrobbleDao().count())
    }

    @Test fun skipsWhatLastFmAlreadyHas() = runBlocking {
        val fake = FakeLastFm().apply { remoteRecent = listOf(Triple("Seether", "Fine Again", now - 595)) }
        val (db, repo) = setup(fake)
        repo.enqueue(meta("Fine Again"), now - 600, "p")
        repo.enqueue(meta("Remedy"), now - 300, "p")
        assertEquals(SubmitOutcome.DONE, repo.submitPending(now))
        val sent = fake.calls.filter { it["method"] == "track.scrobble" }.single()
        assertEquals("Remedy", sent["track[0]"])
        assertEquals(null, sent["track[1]"])
        assertEquals(0, db.queueDao().count())
    }

    @Test fun deadZoneKeepsEverythingForLater() = runBlocking {
        val fake = FakeLastFm().apply { offline = true }
        val (db, repo) = setup(fake)
        repo.enqueue(meta("Offline"), now - 60, "p")
        assertEquals(SubmitOutcome.RETRY, repo.submitPending(now))
        assertEquals(1, db.queueDao().count())
        fake.offline = false
        assertEquals(SubmitOutcome.DONE, repo.submitPending(now))
        assertEquals(0, db.queueDao().count())
    }

    @Test fun noSessionSendsNothing() = runBlocking {
        val fake = FakeLastFm()
        val (db, repo) = setup(fake, session = false)
        repo.enqueue(meta("X"), now - 60, "p")
        assertEquals(SubmitOutcome.NO_SESSION, repo.submitPending(now))
        assertTrue(fake.calls.isEmpty())
        assertEquals(1, db.queueDao().count())
    }

    @Test fun queueIsCapped() = runBlocking {
        val (db, repo) = setup(FakeLastFm())
        repeat(ScrobbleRepository.MAX_QUEUE + 25) { i -> repo.enqueue(meta("S$i", "A$i"), now - 86_400 + i, "p") }
        assertEquals(ScrobbleRepository.MAX_QUEUE, db.queueDao().count())
        // the oldest entries were dropped
        assertTrue(db.queueDao().pending(1).single().track == "S25")
    }

    @Test fun editResetsRefusal() = runBlocking {
        val fake = FakeLastFm().apply { ignoreTrack = "Typo" }
        val (db, repo) = setup(fake)
        repo.enqueue(meta("Typo"), now - 60, "p")
        repo.submitPending(now)
        val refused = db.queueDao().observeAll().first().single()
        assertEquals(QueuedScrobble.STATUS_REJECTED, refused.status)
        repo.update(refused.copy(track = "Fixed"))
        assertEquals(SubmitOutcome.DONE, repo.submitPending(now))
        assertEquals(0, db.queueDao().count())
        assertEquals("Fixed", fake.calls.last { it["method"] == "track.scrobble" }["track[0]"])
    }
}

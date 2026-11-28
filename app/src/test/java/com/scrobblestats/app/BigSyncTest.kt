package com.scrobblestats.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.data.SyncEngine
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.domain.Credentials
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Parallel history sync against a large public account (set bigUser=… in lastfm.properties).
 * Interrupts the sync on purpose, resumes it and checks that every scrobble arrives exactly once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class BigSyncTest {
    @Test fun parallelSyncIsCompleteAndResumable() = runBlocking {
        val big = System.getProperty("lastfm.bigUser")
        assumeTrue("no big test account configured", !big.isNullOrBlank())
        val creds = Credentials(big!!, TestCreds.require().apiKey)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        val dao = db.scrobbleDao()
        val settings = SettingsRepository(ctx).also { it.resetSync() }
        val client = LastFmClient(OkHttpClient())
        val before = client.userInfo(creds.apiKey, creds.username).playcount

        // 1st run: interrupted after 40 s (app closed / network lost)
        val t0 = System.currentTimeMillis()
        val r1 = withTimeoutOrNull(40_000) { SyncEngine(settings, client, dao, credentials = { creds }).sync() }
        val afterFirst = dao.count()
        val plan = settings.backfillPlan()
        val markers = settings.currentMarkers()
        println("interrupted=${r1 == null} after 40 s: $afterFirst scrobbles, gap-free from ${markers.oldestUts}, plan saved=${plan != null}")
        assertTrue(r1 == null && plan != null && afterFirst > 0)
        // everything newer than the gap-free point must really be complete
        val checkFrom = markers.oldestUts
        val remoteSince = client.scrobbleCount(creds.apiKey, creds.username, checkFrom, System.currentTimeMillis() / 1000)
        val localSince = dao.countBetween(checkFrom, System.currentTimeMillis() / 1000 + 1)
        println("gap-free part: local=$localSince remote=$remoteSince")
        assertTrue("local data newer than the gap-free point must be complete", localSince >= remoteSince)

        // 2nd run: resumes the persisted plan
        val t1 = System.currentTimeMillis()
        val engine = SyncEngine(settings, client, dao, credentials = { creds })
        assertTrue("sync failed: ${engine.status.value.error}", engine.sync())
        val total = dao.count()
        val after = client.userInfo(creds.apiKey, creds.username).playcount
        val seconds = (System.currentTimeMillis() - t0) / 1000
        println("complete: $total scrobbles (remote $before..$after) in ${seconds}s total, resume took ${(System.currentTimeMillis() - t1) / 1000}s, ≈${total / seconds.coerceAtLeast(1)} scrobbles/s")
        assertTrue(settings.currentMarkers().fullHistory)
        // Last.fm can contain true duplicates (same second, artist and track – e.g. 6 of 203,307 for
        // RuyAmaro, verified independently). The database stores those once on purpose, so allow 0.01 %.
        val tolerance = maxOf(10L, before / 10_000)
        assertTrue("count $total not within ${before - tolerance}..$after", total in (before - tolerance)..after)
        assertEquals(null, settings.backfillPlan())
        db.close()
    }
}

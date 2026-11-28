package com.scrobblestats.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.data.StatsRepository
import com.scrobblestats.app.data.SyncEngine
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.data.TagRepository
import com.scrobblestats.app.domain.TagCloud
import com.scrobblestats.app.domain.TagUi
import coil3.asImage
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.domain.UserProfile
import com.scrobblestats.app.ui.components.PeriodChips
import com.scrobblestats.app.ui.screens.AnalysisScreen
import com.scrobblestats.app.ui.screens.OverviewScreen
import com.scrobblestats.app.ui.screens.RankingsScreen
import com.scrobblestats.app.ui.screens.SetupScreen
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.ScrobbleTheme
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the real screens with live-synced data to PNGs (build/screenshots). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h2000dp-xhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    companion object {
        private var profile: UserProfile? = null
        private val snapshots = HashMap<Period, StatsSnapshot>()
        private val clouds = HashMap<Period, TagCloud>()
        private val covers = HashMap<String, android.graphics.Bitmap>()
    }

    private val creds get() = TestCreds.require()

    private fun ensureData() = runBlocking {
        if (snapshots.isNotEmpty()) return@runBlocking
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(ctx).also { it.resetSync() }
        val client = LastFmClient(OkHttpClient())
        SyncEngine(settings, client, db.scrobbleDao()) { creds }.sync()
        profile = client.userInfo(creds.apiKey, creds.username)
        val repo = StatsRepository(db.scrobbleDao(), client, settings)
        listOf(Period.D30, Period.D60, Period.ALL).forEach { snapshots[it] = repo.load(it, creds, profile) }
        val tagRepo = TagRepository(db, client)
        clouds[Period.ALL] = tagRepo.cloud(creds.apiKey, snapshots.getValue(Period.ALL).topArtists)
        // Download cover art up front: Coil can't fetch over the network inside the frozen test clock.
        val http = OkHttpClient()
        snapshots.values.flatMap { it.topAlbums.take(15) }.mapNotNull { it.imageUrl }.distinct().forEach { url ->
            runCatching {
                http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r ->
                    android.graphics.BitmapFactory.decodeStream(r.body.byteStream())?.let { covers[url] = it }
                }
            }
        }
    }

    /** Image loader that answers from the pre-downloaded covers synchronously (memory cache). */
    private fun installCoverLoader() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val loader = coil3.ImageLoader.Builder(ctx).build()
        covers.forEach { (url, bmp) ->
            loader.memoryCache?.set(coil3.memory.MemoryCache.Key(url), coil3.memory.MemoryCache.Value(bmp.asImage()))
        }
        coil3.SingletonImageLoader.setUnsafe(loader)
    }

    private fun shot(name: String, accent: AccentScheme = AccentScheme.NEON_BLUE, content: @Composable () -> Unit) {
        installCoverLoader()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ScrobbleTheme(accent) { Box(Modifier.fillMaxSize().background(Amoled.Background)) { content() } }
        }
        compose.mainClock.advanceTimeBy(3_000)
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun overviewBlue() {
        ensureData()
        val np = NowPlaying("The Other Side", "Evanescence", "Evanescence (Deluxe Version)", null)
        shot("1_overview_30d_blue") {
            Column {
                PeriodChips(Period.D30, {})
                OverviewScreen(creds.username, profile, np, Period.D30, snapshots[Period.D30])
            }
        }
    }

    @Test fun analysisRed() {
        ensureData()
        shot("2_analysis_alltime_red", AccentScheme.LASTFM_RED) {
            Column { PeriodChips(Period.ALL, {}); AnalysisScreen(Period.ALL, snapshots[Period.ALL], TagUi(cloud = clouds[Period.ALL])) }
        }
    }

    @Test fun rankings60d() {
        ensureData()
        shot("3_rankings_60d") { RankingsScreen(snapshots[Period.D60]) }
    }

    @Test fun setup() {
        shot("4_setup") { SetupScreen(SetupState(), AccentScheme.NEON_BLUE, {}, { _, _, _, _ -> }) }
    }
}

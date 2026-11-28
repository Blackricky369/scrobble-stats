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
import coil3.asImage
import com.github.takahirom.roborazzi.captureRoboImage
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.data.StatsRepository
import com.scrobblestats.app.data.SyncEngine
import com.scrobblestats.app.data.TagRepository
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.domain.AppLanguage
import com.scrobblestats.app.domain.ItemDetail
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.domain.SyncStatus
import com.scrobblestats.app.domain.TagCloud
import com.scrobblestats.app.domain.TagUi
import com.scrobblestats.app.domain.UserProfile
import com.scrobblestats.app.domain.YearReview
import com.scrobblestats.app.ui.components.PeriodChips
import com.scrobblestats.app.ui.screens.AnalysisScreen
import com.scrobblestats.app.ui.screens.DetailScreen
import com.scrobblestats.app.ui.screens.FriendScreen
import com.scrobblestats.app.widget.WidgetUpdater
import com.scrobblestats.app.ui.screens.OverviewScreen
import com.scrobblestats.app.ui.screens.RankingsScreen
import com.scrobblestats.app.ui.screens.ReviewScreen
import com.scrobblestats.app.ui.screens.SettingsScreen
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
import java.time.LocalDate
import java.util.Locale

/** Renders the real screens with live-synced data to PNGs (build/screenshots), in German and English. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h2000dp-xhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    companion object {
        private var profile: UserProfile? = null
        private val snapshots = HashMap<Period, StatsSnapshot>()
        private var cloud: TagCloud? = null
        private var detail: ItemDetail? = null
        private var review: YearReview? = null
        private val covers = HashMap<String, android.graphics.Bitmap>()
    }

    private val creds get() = TestCreds.require()

    private fun ensureData() = runBlocking {
        if (snapshots.isNotEmpty()) return@runBlocking
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(ctx).also { it.resetSync() }
        val client = LastFmClient(OkHttpClient())
        SyncEngine(settings, client, db.scrobbleDao(), credentials = { creds }).sync()
        profile = client.userInfo(creds.apiKey, creds.username)
        val repo = StatsRepository(db.scrobbleDao(), client, settings)
        listOf(Period.D7, Period.D30, Period.ALL).forEach { snapshots[it] = repo.load(repo.rangeFor(it), creds, profile) }
        val all = snapshots.getValue(Period.ALL)
        cloud = TagRepository(db, client).cloud(creds.apiKey, all.topArtists)
        val top = all.topArtists.first()
        detail = repo.detail(ItemKind.ARTIST, top.name, null, repo.rangeFor(Period.D30), creds.apiKey, creds.username, "en")
        val r = repo.yearReview(LocalDate.now().year)
        review = r.copy(topArtists = r.topArtists.take(5), topGenres = cloud!!.words.take(5).map { it.label })
        // Download cover art up front: Coil can't fetch over the network inside the frozen test clock.
        val http = OkHttpClient()
        (snapshots.values.flatMap { it.topAlbums.take(15) } + detail!!.topAlbums.take(12))
            .mapNotNull { it.imageUrl }.distinct().forEach { url ->
                runCatching {
                    http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { res ->
                        android.graphics.BitmapFactory.decodeStream(res.body.byteStream())?.let { covers[url] = it }
                    }
                }
            }
    }

    private fun installCoverLoader() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val loader = coil3.ImageLoader.Builder(ctx).build()
        covers.forEach { (url, bmp) -> loader.memoryCache?.set(coil3.memory.MemoryCache.Key(url), coil3.memory.MemoryCache.Value(bmp.asImage())) }
        coil3.SingletonImageLoader.setUnsafe(loader)
    }

    private fun shot(name: String, locale: Locale, accent: AccentScheme = AccentScheme.NEON_BLUE, content: @Composable () -> Unit) {
        Locale.setDefault(locale)
        installCoverLoader()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ScrobbleTheme(accent) { Box(Modifier.fillMaxSize().background(Amoled.Background)) { content() } }
        }
        compose.mainClock.advanceTimeBy(3_000)
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    private val np = NowPlaying("The Other Side", "Evanescence", "Evanescence (Deluxe Version)", null)

    @Test @Config(qualifiers = "+de") fun overviewDe() { ensureData()
        shot("de_1_overview", Locale.GERMANY) { Column { PeriodChips(Period.D30, {}, onCustom = {}); OverviewScreen(creds.username, profile, np, Period.D30, null, snapshots[Period.D30], {}, {}) } }
    }
    @Test @Config(qualifiers = "+en") fun overviewEn() { ensureData()
        shot("en_1_overview", Locale.US) { Column { PeriodChips(Period.D30, {}, onCustom = {}); OverviewScreen(creds.username, profile, np, Period.D30, null, snapshots[Period.D30], {}, {}) } }
    }
    @Test @Config(qualifiers = "+de") fun analysisDe() { ensureData()
        shot("de_2_analysis", Locale.GERMANY, AccentScheme.LASTFM_RED) { Column { PeriodChips(Period.ALL, {}, onCustom = {}); AnalysisScreen(Period.ALL, null, snapshots[Period.ALL], TagUi(cloud = cloud), {}) } }
    }
    @Test @Config(qualifiers = "+en") fun analysisEn() { ensureData()
        shot("en_2_analysis", Locale.US, AccentScheme.LASTFM_RED) { Column { PeriodChips(Period.ALL, {}, onCustom = {}); AnalysisScreen(Period.ALL, null, snapshots[Period.ALL], TagUi(cloud = cloud), {}) } }
    }
    @Test @Config(qualifiers = "+de") fun rankingsDe() { ensureData()
        shot("de_3_rankings", Locale.GERMANY) { RankingsScreen(snapshots[Period.D7]) {} }
    }
    @Test @Config(qualifiers = "+en") fun rankingsEn() { ensureData()
        shot("en_3_rankings", Locale.US) { RankingsScreen(snapshots[Period.D7]) {} }
    }
    @Test @Config(qualifiers = "+en") fun detailEn() { ensureData()
        shot("en_4_detail", Locale.US) { DetailScreen(DetailUi(DetailKey(ItemKind.ARTIST, detail!!.name, null), detail), "30 days", {}, {}) }
    }
    @Test @Config(qualifiers = "+de") fun detailDe() { ensureData()
        shot("de_4_detail", Locale.GERMANY) { DetailScreen(DetailUi(DetailKey(ItemKind.ARTIST, detail!!.name, null), detail), "30 Tage", {}, {}) }
    }
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun reviewEn() { ensureData()
        shot("en_5_review", Locale.US) { ReviewScreen(ReviewUi(listOf(review!!.year), review!!.year, review), {}, {}, {}) }
    }
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun reviewDe() { ensureData()
        shot("de_5_review", Locale.GERMANY) { ReviewScreen(ReviewUi(listOf(review!!.year), review!!.year, review), {}, {}, {}) }
    }
    @Test @Config(qualifiers = "+en") fun settingsEn() { ensureData()
        shot("en_6_settings", Locale.US) {
            SettingsScreen(creds.username, SyncStatus(localCount = 585, remoteTotal = 585, fullHistory = true, lastSyncMs = System.currentTimeMillis()),
                true, null, false, SessionUi(), AccentScheme.NEON_BLUE, AppLanguage.ENGLISH,
                {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {})
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h1000dp-xhdpi") fun friendEn() { ensureData()
        val stats = runBlocking {
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
            val repo = StatsRepository(db.scrobbleDao(), LastFmClient(OkHttpClient()), SettingsRepository(ctx))
            repo.load(repo.rangeFor(Period.D30), creds, profile, useLocal = false)
        }
        assert(stats.hourly.sum() == 0 && !stats.rhythmFromLocal)
        shot("en_8_friend", Locale.US) { FriendScreen(FriendUi(creds.username, profile, Period.D30, mapOf(Period.D30 to stats), loading = false), {}, {}) }
    }
    @Test @Config(qualifiers = "de-w400dp-h300dp-xhdpi") fun widgetDe() {
        Locale.setDefault(Locale.GERMANY)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val views = WidgetUpdater.buildViews(ctx, "Läuft gerade", "The Other Side", "Evanescence", 23, 0xFF00A8FF.toInt())
        val parent = android.widget.FrameLayout(ctx)
        val v = views.apply(ctx, parent)
        v.layoutParams = android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, (110 * ctx.resources.displayMetrics.density).toInt())
        parent.addView(v)
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        activity.setContentView(parent)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        v.captureRoboImage("build/screenshots/de_9_widget.png")
    }
    @Test @Config(qualifiers = "+en") fun setupEn() {
        shot("en_7_setup", Locale.US) { SetupScreen(SetupState(), AccentScheme.NEON_BLUE, {}, { _, _, _, _ -> }) }
    }
    @Test @Config(qualifiers = "+de") fun setupDe() {
        shot("de_7_setup", Locale.GERMANY) { SetupScreen(SetupState(), AccentScheme.NEON_BLUE, {}, { _, _, _, _ -> }) }
    }
}

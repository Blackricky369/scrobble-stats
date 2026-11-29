package com.scrobblestats.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.scrobblestats.app.ui.screens.SyncIntervalRow
import com.scrobblestats.app.ui.screens.AppearanceExtras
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
        private var genreUi: com.scrobblestats.app.domain.GenreUi? = null
        private var compat: com.scrobblestats.app.domain.Compatibility? = null
        private var streaks: com.scrobblestats.app.domain.Streaks? = null
        private var streakDetails: com.scrobblestats.app.domain.StreakDetails? = null
        private var recentItems: List<com.scrobblestats.app.data.local.ScrobbleEntity> = emptyList()
        private var onThisDay: List<com.scrobblestats.app.domain.OnThisDay> = emptyList()
        private var searchResult: com.scrobblestats.app.ui.screens.SearchResults? = null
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
        val tagRepo = TagRepository(db, client)
        val mine = tagRepo.genreProfile(creds.apiKey, all.topArtists.map { it.name to it.plays })
        val world = tagRepo.averageProfile(creds.apiKey, null)
        genreUi = com.scrobblestats.app.domain.GenreUi(mine, world, com.scrobblestats.app.domain.AverageScope.WORLD, profile?.country)
        println("genre mine=${mine.shares.mapValues { "%.3f".format(it.value) }} world=${world.shares.mapValues { "%.3f".format(it.value) }} used=${mine.artistsUsed}/${world.artistsUsed}")
        val bigUser = System.getProperty("lastfm.bigUser")
        if (!bigUser.isNullOrBlank()) {
            val theirs = client.topArtists(creds.apiKey, bigUser, "overall", 200).items
            compat = StatsRepository.compatibility(all.topArtists, theirs, mine, tagRepo.genreProfile(creds.apiKey, theirs.map { it.name to it.plays }))
            println("compat with $bigUser: ${compat!!.score} genre=${compat!!.genreMatch} artist=${compat!!.artistMatch} shared=${compat!!.sharedArtists}")
        }
        streaks = repo.streaks()
        println("streaks: $streaks")
        streakDetails = repo.streakDetails()
        println("streak details: badges=${streakDetails?.badges} artistStreaks=${streakDetails?.artistStreaks?.take(3)} upcoming=${streakDetails?.upcoming}")
        recentItems = repo.recent(60, 0)
        onThisDay = repo.onThisDay()
        println("on this day: ${onThisDay.map { it.yearsAgo to it.scrobbles }}")
        val q = all.topArtists.first().name.take(4)
        val (sa, sb, st) = repo.search(q)
        searchResult = com.scrobblestats.app.ui.screens.SearchResults(q, sa, sb, st)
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

    private fun shot(name: String, locale: Locale, accent: AccentScheme = AccentScheme.NEON_BLUE, light: Boolean = false, content: @Composable () -> Unit) {
        Locale.setDefault(locale)
        installCoverLoader()
        Amoled.use(light)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ScrobbleTheme(accent, light) { Box(Modifier.fillMaxSize().background(Amoled.Background)) { content() } }
        }
        compose.mainClock.advanceTimeBy(3_000)
        val file = java.io.File("build/screenshots/$name.png").canonicalFile.also { it.parentFile?.mkdirs() }
        compose.onRoot().captureRoboImage(file.path)
    }

    /** Store image: caption on top, the real app screen below in a rounded "phone" frame. */
    private fun showcase(name: String, title: String, subtitle: String, accent: AccentScheme = AccentScheme.NEON_BLUE, content: @Composable () -> Unit) {
        shot("../showcase/$name", Locale.US, accent) {
            val color = androidx.compose.ui.graphics.Color(accent.argb)
            Column(
                Modifier.fillMaxSize()
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to color.copy(alpha = 0.38f), 0.45f to Amoled.Background))
                    .padding(start = 22.dp, end = 22.dp, top = 34.dp)
            ) {
                androidx.compose.material3.Text(title, color = androidx.compose.ui.graphics.Color.White, fontSize = 30.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Black, lineHeight = 34.sp)
                androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
                androidx.compose.material3.Text(subtitle, color = Amoled.TextSecondary, fontSize = 16.sp, lineHeight = 21.sp)
                androidx.compose.foundation.layout.Spacer(Modifier.height(22.dp))
                androidx.compose.material3.Surface(
                    Modifier.fillMaxWidth().weight(1f),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
                    color = Amoled.Background,
                    border = androidx.compose.foundation.BorderStroke(1.5.dp, color.copy(alpha = 0.45f)),
                ) { Box(Modifier.padding(top = 10.dp)) { content() } }
            }
        }
    }

    private val np = NowPlaying("The Other Side", "Evanescence", "Evanescence (Deluxe Version)", null)

    @Test @Config(qualifiers = "+de") fun overviewDe() { ensureData()
        shot("de_1_overview", Locale.GERMANY) { Column { PeriodChips(Period.D30, {}, onCustom = {}); OverviewScreen(creds.username, profile, np, Period.D30, null, snapshots[Period.D30], {}, {}, streaks = streaks) } }
    }
    @Test @Config(qualifiers = "+en") fun overviewEn() { ensureData()
        shot("en_1_overview", Locale.US) { Column { PeriodChips(Period.D30, {}, onCustom = {}); OverviewScreen(creds.username, profile, np, Period.D30, null, snapshots[Period.D30], {}, {}, streaks = streaks) } }
    }
    @Test @Config(qualifiers = "+de") fun analysisDe() { ensureData()
        shot("de_2_analysis", Locale.GERMANY, AccentScheme.LASTFM_RED) { Column { PeriodChips(Period.ALL, {}, onCustom = {}); AnalysisScreen(Period.ALL, null, snapshots[Period.ALL], TagUi(cloud = cloud), {}, genreUi) } }
    }
    @Test @Config(qualifiers = "+en") fun analysisEn() { ensureData()
        shot("en_2_analysis", Locale.US, AccentScheme.LASTFM_RED) { Column { PeriodChips(Period.ALL, {}, onCustom = {}); AnalysisScreen(Period.ALL, null, snapshots[Period.ALL], TagUi(cloud = cloud), {}, genreUi) } }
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
                {}, {}, {}, {}, {}, {}, { _, _, _ -> }, { _, _ -> }, {}, {}, {})
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h2000dp-xhdpi") fun friendEn() { ensureData()
        val stats = runBlocking {
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
            val repo = StatsRepository(db.scrobbleDao(), LastFmClient(OkHttpClient()), SettingsRepository(ctx))
            repo.load(repo.rangeFor(Period.D30), creds, profile, useLocal = false)
        }
        assert(stats.hourly.sum() == 0 && !stats.rhythmFromLocal)
        shot("en_8_friend", Locale.US) { FriendScreen(FriendUi(creds.username, compat, false, profile, Period.D30, mapOf(Period.D30 to stats), loading = false), {}, {}) }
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
    @Test @Config(qualifiers = "en-w400dp-h300dp-xhdpi") fun widgetEn() {
        Locale.setDefault(Locale.US)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val views = WidgetUpdater.buildViews(ctx, "Now playing", "The Other Side", "Evanescence", 23, 0xFF00A8FF.toInt())
        val parent = android.widget.FrameLayout(ctx)
        val v = views.apply(ctx, parent)
        v.layoutParams = android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, (110 * ctx.resources.displayMetrics.density).toInt())
        parent.addView(v)
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        activity.setContentView(parent)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        v.captureRoboImage("build/screenshots/en_9_widget.png")
    }
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeImages() { ensureData()
        val d30 = snapshots.getValue(Period.D30); val all = snapshots.getValue(Period.ALL)
        showcase("1", "Your Last.fm stats,\nbeautifully", "Private, offline, no Google services") {
            Column { PeriodChips(Period.D30, {}, onCustom = {}); OverviewScreen(creds.username, profile, np, Period.D30, null, d30, {}, {}) }
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeImages2() { ensureData()
        val d30 = snapshots.getValue(Period.D30)
        showcase("2", "Your top artists\nat a glance", "Bubble size = plays · tap for details") {
            Column {
                PeriodChips(Period.D30, {}, onCustom = {})
                Column(Modifier.padding(horizontal = 16.dp)) {
                    com.scrobblestats.app.ui.components.AppCard {
                        com.scrobblestats.app.ui.components.SectionTitle("Top artists", "Bubble size = number of plays · 30 days")
                        com.scrobblestats.app.ui.components.BubbleChart(d30.topArtists)
                    }
                }
            }
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeImages3() { ensureData()
        showcase("3", "Discover\nyour genres", "A tag cloud weighted by what you really play", AccentScheme.LASTFM_RED) {
            Column { PeriodChips(Period.ALL, {}, onCustom = {}); AnalysisScreen(Period.ALL, null, snapshots[Period.ALL], TagUi(cloud = cloud), {}) }
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeImages4() { ensureData()
        showcase("4", "See what's\non the rise", "Rankings with movements compared to the previous period") {
            RankingsScreen(snapshots[Period.D7]) {}
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeImages5() { ensureData()
        showcase("5", "Dive into\nevery artist", "History, first & last play, top tracks, Last.fm info") {
            DetailScreen(DetailUi(DetailKey(ItemKind.ARTIST, detail!!.name, null), detail), "30 days", {}, {})
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeImages6() { ensureData()
        showcase("6", "Your year\nin review", "Swipe through your year and share it", AccentScheme.LASTFM_RED) {
            ReviewScreen(ReviewUi(listOf(review!!.year), review!!.year, review), {}, {}, {})
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeImages7() { ensureData()
        showcase("7", "All your albums,\nall your covers", "Top albums with play counts") {
            Column {
                PeriodChips(Period.ALL, {}, onCustom = {})
                Column(Modifier.padding(horizontal = 16.dp)) {
                    com.scrobblestats.app.ui.components.AppCard {
                        com.scrobblestats.app.ui.components.SectionTitle("Top albums", "Cover grid · All time")
                        com.scrobblestats.app.ui.components.AlbumGrid(snapshots.getValue(Period.ALL).topAlbums, max = 18)
                    }
                }
            }
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeImages8() { ensureData()
        val stats = runBlocking {
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
            val repo = StatsRepository(db.scrobbleDao(), LastFmClient(OkHttpClient()), SettingsRepository(ctx))
            repo.load(repo.rangeFor(Period.D30), creds, profile, useLocal = false)
        }
        showcase("8", "Peek at your\nfriends' stats", "Any public Last.fm profile – nothing is stored", AccentScheme.LASTFM_RED) {
            FriendScreen(FriendUi(creds.username, compat, false, profile, Period.D30, mapOf(Period.D30 to stats), loading = false), {}, {})
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeImages9() { ensureData()
        showcase("9", "How do you compare\nto everyone else?", "Your genre profile vs. the average listener", AccentScheme.VIOLET) {
            Column(Modifier.padding(horizontal = 6.dp)) {
                com.scrobblestats.app.ui.components.GenreCard(genreUi, "All time") {}
            }
        }
    }
    @Test @Config(qualifiers = "+en") fun setupEn() {
        shot("en_7_setup", Locale.US) { SetupScreen(SetupState(), { _, _, _, _, _ -> }) }
    }
    @Test @Config(qualifiers = "+de") fun setupDe() {
        shot("de_7_setup", Locale.GERMANY) { SetupScreen(SetupState(), { _, _, _, _, _ -> }) }
    }

    // ------------------------------------------------------------------ 1.4

    private val sampleInfo = com.scrobblestats.app.domain.TrackInfoUi(
        key = "k",
        deezer = com.scrobblestats.app.domain.DeezerTrack(
            1, "The Other Side", 254, 612_345, false, "x", 1, 1, null, "2011-10-07", 140.0, -9.1, "USWU31100453",
            listOf("Amy Lee (Composer)", "Will Hunt", "Terry Balsamo"), 7, 1, 210, true,
        ),
        album = com.scrobblestats.app.domain.DeezerAlbum("Wind-up", listOf("Rock", "Alternative"), "album", 16, 48_210),
        artist = com.scrobblestats.app.domain.DeezerArtist(6_543_210, 42),
        audio = com.scrobblestats.app.domain.AudioStats(-7.8, -0.3, 0.27, 41.4),
        lastFm = com.scrobblestats.app.domain.LastFmTrackInfo(listOf("gothic metal", "rock", "female vocalists", "alternative"), 87, 812_000, true),
        localPlays = 85, firstListenUts = 1_420_070_400,
    )

    @Composable
    private fun overviewWithCard(light: Boolean) {
        Column {
            PeriodChips(Period.D30, {}, onCustom = {}, visible = setOf(Period.D7, Period.D30, Period.M12, Period.ALL))
            OverviewScreen(
                creds.username, profile, np, Period.D30, null, snapshots[Period.D30], {}, {}, streaks = streaks,
                nowPlayingSlot = {
                    com.scrobblestats.app.ui.components.NowPlayingCard(
                        np,
                        com.scrobblestats.app.ui.components.NowPlayingUi(
                            live = com.scrobblestats.app.widget.LivePlayback(np, "org.example.player", true, true, true),
                            loved = true, canLove = true, expanded = true, info = sampleInfo,
                        ),
                        com.scrobblestats.app.ui.components.NowPlayingActions(),
                    )
                },
                onOpenStreaks = {},
            )
        }
    }

    @Test @Config(qualifiers = "de-w400dp-h2600dp-xhdpi") fun nowPlayingDe() { ensureData()
        shot("de_10_nowplaying", Locale.GERMANY) { overviewWithCard(false) }
    }
    @Test @Config(qualifiers = "en-w400dp-h2600dp-xhdpi") fun nowPlayingLightEn() { ensureData()
        shot("en_10_nowplaying_light", Locale.US, AccentScheme.EMERALD, light = true) { overviewWithCard(true) }
    }
    @Test @Config(qualifiers = "+de") fun recentDe() { ensureData()
        val queued = listOf(com.scrobblestats.app.data.local.QueuedScrobble(1, System.currentTimeMillis() / 1000 - 120, "Seether", "Fine Again", "Disclaimer", "", 244, "org.example"))
        shot("de_11_recent", Locale.GERMANY) {
            com.scrobblestats.app.ui.screens.RecentScreen(
                com.scrobblestats.app.ui.screens.RecentUi(recentItems, true, false, onThisDay = onThisDay, queued = queued), {}, {}, {}, {},
            )
        }
    }
    @Test @Config(qualifiers = "+en") fun searchEn() { ensureData()
        shot("en_12_search", Locale.US, light = true) {
            com.scrobblestats.app.ui.screens.RecentScreen(com.scrobblestats.app.ui.screens.RecentUi(query = searchResult!!.query, results = searchResult), {}, {}, {}, {})
        }
    }
    @Test @Config(qualifiers = "de-w400dp-h2600dp-xhdpi") fun streaksDe() { ensureData()
        shot("de_13_streaks", Locale.GERMANY, AccentScheme.ORANGE) {
            com.scrobblestats.app.ui.screens.StreaksScreen(com.scrobblestats.app.ui.screens.StreaksUi(streakDetails, false), true, {}, {}, {})
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h2600dp-xhdpi") fun streaksLightEn() { ensureData()
        shot("en_13_streaks_light", Locale.US, AccentScheme.VIOLET, light = true) {
            com.scrobblestats.app.ui.screens.StreaksScreen(com.scrobblestats.app.ui.screens.StreaksUi(streakDetails, false), false, {}, {}, {})
        }
    }

    @Composable
    private fun fullSettings(light: Boolean) {
        val players = listOf(
            com.scrobblestats.app.domain.PlayerApp("org.example.music", "Music", true),
            com.scrobblestats.app.domain.PlayerApp("org.example.podcasts", "Podcasts", false),
        )
        SettingsScreen(creds.username, SyncStatus(localCount = 585, remoteTotal = 585, fullHistory = true, lastSyncMs = System.currentTimeMillis()),
            true, creds.username, true, SessionUi(), AccentScheme.NEON_BLUE, AppLanguage.GERMAN,
            {}, {}, {}, {}, {}, {}, { _, _, _ -> }, { _, _ -> }, {}, {}, {},
            syncExtra = { SyncIntervalRow(3, true) {} },
            appearanceExtra = { AppearanceExtras(light, {}, setOf(Period.D7, Period.D30, Period.ALL)) {} },
            afterSync = {
                com.scrobblestats.app.ui.screens.ScrobbleCard(com.scrobblestats.app.ui.screens.ScrobbleSettingsUi(true, true, true, players, 3), {}, {}, {}, {})
                com.scrobblestats.app.ui.screens.InfoFieldsCard(setOf(com.scrobblestats.app.domain.InfoField.ISRC), true, {}) {}
                com.scrobblestats.app.ui.screens.NotificationsCard(true, false, {}, {})
            },
            beforePrivacy = {
                com.scrobblestats.app.ui.screens.BackupCard({}, {})
                com.scrobblestats.app.ui.screens.StorageCard(com.scrobblestats.app.data.StorageInfo(48_000_000, 203_301, 3, 120, 240_000, 35_000_000, 4_000_000, 2_048), {}, {})
            },
        )
    }

    @Test @Config(qualifiers = "de-w400dp-h4200dp-xhdpi") fun settingsFullDe() { ensureData()
        shot("de_14_settings", Locale.GERMANY) { fullSettings(false) }
    }
    @Test @Config(qualifiers = "en-w400dp-h4200dp-xhdpi") fun settingsFullLightEn() { ensureData()
        shot("en_14_settings_light", Locale.US, light = true) { fullSettings(true) }
    }
    @Test @Config(qualifiers = "+de") fun queueDe() {
        val now = System.currentTimeMillis() / 1000
        val items = listOf(
            com.scrobblestats.app.data.local.QueuedScrobble(1, now - 300, "Seether", "Fine Again", "Disclaimer", "", 244, "p"),
            com.scrobblestats.app.data.local.QueuedScrobble(2, now - 900, "Evanescence", "Bring Me To Life", "Fallen", "", 236, "p"),
            com.scrobblestats.app.data.local.QueuedScrobble(3, now - 20 * 86_400, "Placebo", "Running Up That Hill", "", "", 296, "p",
                status = com.scrobblestats.app.data.local.QueuedScrobble.STATUS_REJECTED, lastError = com.scrobblestats.app.scrobble.ScrobbleRepository.TOO_OLD),
        )
        shot("de_15_queue", Locale.GERMANY) { com.scrobblestats.app.ui.screens.QueueScreen(items, com.scrobblestats.app.scrobble.ScrobbleStatus(), {}, {}, {}, {}) }
    }
    @Test @Config(qualifiers = "+de") fun infoFieldsDe() {
        shot("de_16_infofields", Locale.GERMANY) {
            com.scrobblestats.app.ui.screens.InfoFieldsScreen(setOf(com.scrobblestats.app.domain.InfoField.ISRC, com.scrobblestats.app.domain.InfoField.COUNTRIES), {}, { _, _ -> }, { _, _ -> })
        }
    }

    private fun widgetShot(name: String, locale: Locale, layout: Int, heightDp: Int, colors: com.scrobblestats.app.widget.WidgetColors, accent: Int, playing: Boolean?) {
        Locale.setDefault(locale)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val label = if (locale == Locale.GERMANY) "Läuft gerade" else "Now playing"
        val views = WidgetUpdater.buildViews(ctx, label, "The Other Side", "Evanescence", 23, accent, colors, playing, layout)
        val parent = android.widget.FrameLayout(ctx)
        val v = views.apply(ctx, parent)
        v.layoutParams = android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, (heightDp * ctx.resources.displayMetrics.density).toInt())
        parent.addView(v)
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        activity.setContentView(parent)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        v.captureRoboImage("build/screenshots/$name.png")
    }

    @Test @Config(qualifiers = "de-w400dp-h300dp-xhdpi") fun widgetControlsDe() =
        widgetShot("de_17_widget_controls", Locale.GERMANY, R.layout.widget_scrobbles, 76, com.scrobblestats.app.widget.WidgetColors.DARK, 0xFF00A8FF.toInt(), true)
    @Test @Config(qualifiers = "de-w400dp-h300dp-xhdpi") fun widgetTallDe() =
        widgetShot("de_18_widget_tall", Locale.GERMANY, R.layout.widget_scrobbles_tall, 140, com.scrobblestats.app.widget.WidgetColors.DARK, 0xFF00A8FF.toInt(), false)
    @Test @Config(qualifiers = "en-w400dp-h300dp-xhdpi") fun widgetTallLightEn() =
        widgetShot("en_18_widget_tall_light", Locale.US, R.layout.widget_scrobbles_tall, 140, com.scrobblestats.app.widget.WidgetColors.LIGHT, AccentScheme.NEON_BLUE.lightArgb.toInt(), true)
}

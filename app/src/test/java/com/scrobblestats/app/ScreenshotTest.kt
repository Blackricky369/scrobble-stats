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
        /** Artist pictures / missing covers, resolved once on Deezer (memory cache → no network while rendering). */
        private var art: com.scrobblestats.app.data.ArtworkRepository? = null
        // 1.5
        private var comparison: com.scrobblestats.app.domain.PeriodComparison? = null
        private var compareA: com.scrobblestats.app.domain.TimeRange? = null
        private var compareB: com.scrobblestats.app.domain.TimeRange? = null
        private var sessions: com.scrobblestats.app.domain.SessionStats? = null
        private var evolution: com.scrobblestats.app.domain.GenreEvolution? = null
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
        val insights = com.scrobblestats.app.data.InsightsRepository(db, repo, TagRepository(db, client), settings)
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
        // 1.5 analyses on the live-synced history
        compareB = repo.rangeFor(Period.D30)
        compareA = com.scrobblestats.app.CompareUi.shiftYears(compareB!!, -1, java.time.ZoneId.systemDefault())
        comparison = insights.compare(compareA!!, compareB!!, creds, profile, withGenres = true)
        sessions = insights.sessions(repo.rangeFor(Period.M12), 30)
        evolution = insights.genreEvolution(repo.rangeFor(Period.ALL), creds.apiKey)
        println("sessions: ${sessions?.sessions} avg=${sessions?.avgSec}s longest=${sessions?.longest}; evolution points=${evolution?.points?.size} rising=${evolution?.rising} falling=${evolution?.falling}")
        recentItems = repo.recent(60, 0)
        onThisDay = repo.onThisDay()
        println("on this day: ${onThisDay.map { it.yearsAgo to it.scrobbles }}")
        val q = all.topArtists.first().name.take(4)
        val (sa, sb, st) = repo.search(q)
        searchResult = com.scrobblestats.app.ui.screens.SearchResults(q, sa, sb, st)
        val r = repo.yearReview(LocalDate.now().year)
        val extras = insights.yearExtras(LocalDate.now().year, creds.apiKey, withGenres = true)
        println("year extras: climber=${extras.biggestClimber?.name} rediscovered=${extras.rediscovered.map { it.name }} listening=${extras.listening} coverage=${extras.coverage}")
        review = r.copy(topArtists = r.topArtists.take(5), topGenres = cloud!!.words.take(5).map { it.label }, extras = extras)
        // Artist pictures and covers Last.fm lacks come from Deezer – resolve them now, like the app does lazily.
        val artRepo = com.scrobblestats.app.data.ArtworkRepository(db.infoCacheDao(), com.scrobblestats.app.data.remote.DeezerClient(OkHttpClient()), sources = { com.scrobblestats.app.data.ArtSources(true, false, false) })
        val keys = buildList {
            snapshots.values.forEach { snap -> snap.topArtists.take(25).forEach { add(com.scrobblestats.app.data.ArtKey.Artist(it.name)) } }
            add(com.scrobblestats.app.data.ArtKey.Artist(detail!!.name))
            review!!.topArtists.forEach { add(com.scrobblestats.app.data.ArtKey.Artist(it.name)) }
            recentItems.filter { it.imageUrl.isNullOrBlank() }.forEach { add(com.scrobblestats.app.data.ArtKey.forScrobble(it.artist, it.album, it.track)) }
            add(com.scrobblestats.app.data.ArtKey.forScrobble(np.artist, np.album, np.track))
        }.distinctBy { it.id }
        val artUrls = keys.mapNotNull { artRepo.resolve(it) }
        art = artRepo
        println("artwork: ${artUrls.size} of ${keys.size} resolved on Deezer")
        // Download cover art up front: Coil can't fetch over the network inside the frozen test clock.
        val http = OkHttpClient.Builder().addInterceptor(LastFmImageFallback()).build()
        (snapshots.values.flatMap { it.topAlbums.take(18) + it.topTracks.take(12) } + detail!!.topAlbums.take(12) + review!!.topTracks.take(5) + review!!.topAlbums.take(5))
            .mapNotNull { it.imageUrl }.plus(recentItems.take(40).mapNotNull { it.imageUrl }).plus(artUrls).distinct().forEach { url ->
                runCatching {
                    http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { res ->
                        val bytes = res.body.bytes()
                        // Robolectric's native decoder can't read progressive JPEGs (real Android can) – fall back to ImageIO
                        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: decodeWithImageIo(bytes)
                        if (bmp != null) covers[url] = bmp else println("cover not decoded (${res.code}, ${bytes.size} B): $url")
                    }
                }
            }
    }

    private fun decodeWithImageIo(bytes: ByteArray): android.graphics.Bitmap? = runCatching {
        val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes)) ?: return null
        val px = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        android.graphics.Bitmap.createBitmap(px, img.width, img.height, android.graphics.Bitmap.Config.ARGB_8888)
    }.onFailure { println("ImageIO failed: $it") }.getOrNull()

    private fun installCoverLoader() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        // big enough for every preloaded cover and artist picture – a small LRU dropped random ones
        val loader = coil3.ImageLoader.Builder(ctx)
            .memoryCache { coil3.memory.MemoryCache.Builder().maxSizeBytes(1024L * 1024 * 1024).build() }
            .build()
        covers.forEach { (url, bmp) -> loader.memoryCache?.set(coil3.memory.MemoryCache.Key(url), coil3.memory.MemoryCache.Value(bmp.asImage())) }
        coil3.SingletonImageLoader.setUnsafe(loader)
    }

    private fun shot(name: String, locale: Locale, accent: AccentScheme = AccentScheme.NEON_BLUE, light: Boolean = false, content: @Composable () -> Unit) {
        Locale.setDefault(locale)
        installCoverLoader()
        Amoled.use(light)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(com.scrobblestats.app.ui.components.LocalArtwork provides art) {
                ScrobbleTheme(accent, light) { Box(Modifier.fillMaxSize().background(Amoled.Background)) { content() } }
            }
        }
        compose.mainClock.advanceTimeBy(3_000)
        val file = java.io.File("build/screenshots/$name.png").canonicalFile.also { it.parentFile?.mkdirs() }
        compose.onRoot().captureRoboImage(file.path)
    }

    /** Store image: caption on top, the real app screen below in a rounded "phone" frame. */
    private fun showcase(name: String, title: String, subtitle: String, accent: AccentScheme = AccentScheme.NEON_BLUE, locale: Locale = Locale.US, content: @Composable () -> Unit) {
        val dir = if (locale.language == "de") "de-DE" else "en-US"
        shot("../showcase/$dir/$name", locale, accent) {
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
    // ------------------------------------------------------------------ 1.5 screens
    @Test @Config(qualifiers = "de-w400dp-h2400dp-xhdpi") fun compareDe() { ensureData()
        shot("de_20_periods", Locale.GERMANY) {
            com.scrobblestats.app.ui.screens.CompareScreen(com.scrobblestats.app.CompareUi(compareA, compareB, comparison), {}, { _, _ -> }, {}, {}, {}, {})
        }
    }
    @Test @Config(qualifiers = "en-w400dp-h2400dp-xhdpi") fun compareEn() { ensureData()
        shot("en_20_periods", Locale.US) {
            com.scrobblestats.app.ui.screens.CompareScreen(com.scrobblestats.app.CompareUi(compareA, compareB, comparison), {}, { _, _ -> }, {}, {}, {}, {})
        }
    }
    @Test @Config(qualifiers = "de-w400dp-h2000dp-xhdpi") fun sessionsDe() { ensureData()
        shot("de_21_sessions", Locale.GERMANY) {
            com.scrobblestats.app.ui.screens.SessionsScreen(com.scrobblestats.app.SessionsUi(Period.M12, 30, sessions), null, Period.entries.toSet(), {}, {}, {})
        }
    }
    @Test @Config(qualifiers = "de-w400dp-h2000dp-xhdpi") fun genreEvolutionDe() { ensureData()
        shot("de_22_genres", Locale.GERMANY) {
            com.scrobblestats.app.ui.screens.GenreEvolutionScreen(com.scrobblestats.app.GenreEvoUi(Period.ALL, evolution), {}, {}, {})
        }
    }
    @Test @Config(qualifiers = "de-w400dp-h1400dp-xhdpi") fun diagnosisDe() {
        val now = System.currentTimeMillis()
        fun e(i: Long, st: String, r: String, d: String? = null) = com.scrobblestats.app.data.local.ScrobbleLogEntry(i, now - i * 240_000, "Evanescence", "Track $i", "com.aspiro.tidal", st, r, d)
        shot("de_23_diagnosis", Locale.GERMANY) {
            com.scrobblestats.app.ui.screens.DiagnosisScreen(listOf(
                e(1, "SENT", "OK"), e(2, "QUEUED", "WAITING_NETWORK"), e(3, "DUPLICATE", "ALREADY_SCROBBLED"),
                e(4, "SKIPPED", "NOT_LONG_ENOUGH", "42/120"), e(5, "REJECTED", "SERVER_REJECTED", "Track ignored"),
                e(6, "SKIPPED", "PLAYER_NOT_ALLOWED"), e(7, "SENT", "OK", "→ Evanescence – Bring Me to Life"),
            ), {}, {})
        }
    }
    @Test @Config(qualifiers = "de-w400dp-h900dp-xhdpi") fun shareArtistDe() { ensureData()
        shot("de_24_share", Locale.GERMANY) {
            com.scrobblestats.app.ui.screens.ShareScreen(com.scrobblestats.app.ui.screens.ShareContent.Artist(detail!!, "30 Tage", genreUi?.mine), {})
        }
    }
    @Test @Config(qualifiers = "de-w400dp-h900dp-xhdpi") fun sharePeriodDe() { ensureData()
        shot("de_25_share_period", Locale.GERMANY) {
            com.scrobblestats.app.ui.screens.ShareScreen(com.scrobblestats.app.ui.screens.ShareContent.Period(snapshots.getValue(Period.D30), "30 Tage"), {})
        }
    }
    @Test @Config(qualifiers = "de-w400dp-h1600dp-xhdpi") fun recentFilterDe() { ensureData()
        val f = com.scrobblestats.app.ui.screens.HistoryFilter(artist = snapshots.getValue(Period.ALL).topArtists.first().name, byCount = true)
        val grouped = snapshots.getValue(Period.ALL).topTracks.filter { it.subtitle == f.artist }.take(15)
        shot("de_26_history_filter", Locale.GERMANY) {
            com.scrobblestats.app.ui.screens.RecentScreen(com.scrobblestats.app.ui.screens.RecentUi(filter = f, grouped = grouped, filteredCount = grouped.sumOf { it.plays }), {}, {}, {}, {})
        }
    }
    @Test @Config(qualifiers = "de-w400dp-h1400dp-xhdpi") fun settings15De() {
        shot("de_27_settings_15", Locale.GERMANY) {
            Column(Modifier.padding(16.dp)) {
                com.scrobblestats.app.ui.screens.PictureSourcesCard(com.scrobblestats.app.data.ArtSources(true, true, false), {}, {}, {})
                androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
                com.scrobblestats.app.ui.screens.FeaturesCard(setOf(com.scrobblestats.app.data.DashCard.DISTRIBUTION), true, true, true, {}, {}, {}, {})
                androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
                com.scrobblestats.app.ui.screens.NotificationsCard(true, false, {}, {}, true, {})
                com.scrobblestats.app.ui.screens.DonateRow()
            }
        }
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
    // ------------------------------------------------------------------ store images (EN + DE)

    /** Caption (title, subtitle) per store image in English and German. */
    private fun caption(n: Int, de: Boolean): Pair<String, String> = when (n) {
        1 -> if (de) "Deine Last.fm-Statistiken,\nwunderschön" to "Nur Statistiken oder auch scrobbeln · privat, offline"
             else "Your Last.fm stats,\nbeautifully" to "Statistics only or with scrobbling · private, offline"
        2 -> if (de) "Scrobbeln & sehen,\nwas gerade läuft" to "„Läuft gerade“, ♥, Steuerung und Song-Infos"
             else "Scrobble & see\nwhat's playing" to "Now playing, ♥, controls and song infos"
        3 -> if (de) "Sieh, wer\ngerade aufsteigt" to "Ranglisten mit Künstlerbildern und Rangänderungen"
             else "See what's\non the rise" to "Rankings with artist pictures and rank changes"
        4 -> if (de) "Zuletzt gehört –\nmit Covern" to "Suche in der ganzen Historie · Heute vor X Jahren"
             else "Recently played,\nwith covers" to "Search your whole history · on this day"
        5 -> if (de) "Tauch ein in\njeden Künstler" to "Verlauf, erstes & letztes Hören, Top-Songs"
             else "Dive into\nevery artist" to "History, first & last play, top tracks"
        6 -> if (de) "All deine Alben,\nall deine Cover" to "Top-Alben mit Plays"
             else "All your albums,\nall your covers" to "Top albums with play counts"
        7 -> if (de) "Wie hörst du im\nVergleich zu allen?" to "Dein Genre-Profil vs. Durchschnitt"
             else "How do you compare\nto everyone else?" to "Your genre profile vs. the average listener"
        8 -> if (de) "Bleib dran –\ndeine Hör-Serien" to "Kalender, Abzeichen, Meilensteine"
             else "Keep your\nstreak alive" to "Calendar, badges and milestones"
        9 -> if (de) "Dein Jahr\nim Rückblick" to "Durchwischen und teilen"
             else "Your year\nin review" to "Swipe through your year and share it"
        else -> if (de) "In zwei Minuten\nstartklar" to "Schritt-für-Schritt-Anleitung, Deutsch & Englisch"
             else "Ready in\ntwo minutes" to "Step-by-step setup guide, English & German"
    }

    private fun store(n: Int, de: Boolean) {
        ensureData()
        val locale = if (de) Locale.GERMANY else Locale.US
        val (title, sub) = caption(n, de)
        val accent = when (n) { 2, 9 -> AccentScheme.LASTFM_RED; 7 -> AccentScheme.VIOLET; 8 -> AccentScheme.ORANGE; else -> AccentScheme.NEON_BLUE }
        showcase("$n", title, sub, accent, locale) {
            when (n) {
                1 -> Column { PeriodChips(Period.D30, {}, onCustom = {}); OverviewScreen(creds.username, profile, np, Period.D30, null, snapshots[Period.D30], {}, {}, streaks = streaks) }
                2 -> overviewWithCard(false)
                3 -> RankingsScreen(snapshots[Period.D30]) {}
                4 -> com.scrobblestats.app.ui.screens.RecentScreen(com.scrobblestats.app.ui.screens.RecentUi(recentItems, true, false, onThisDay = onThisDay), {}, {}, {}, {})
                5 -> DetailScreen(DetailUi(DetailKey(ItemKind.ARTIST, detail!!.name, null), detail), if (de) "30 Tage" else "30 days", {}, {})
                6 -> Column {
                    PeriodChips(Period.ALL, {}, onCustom = {})
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        com.scrobblestats.app.ui.components.AppCard {
                            com.scrobblestats.app.ui.components.SectionTitle(if (de) "Top-Alben" else "Top albums", if (de) "Cover-Raster · Gesamte Zeit" else "Cover grid · All time")
                            com.scrobblestats.app.ui.components.AlbumGrid(snapshots.getValue(Period.ALL).topAlbums, max = 18)
                        }
                    }
                }
                7 -> Column(Modifier.padding(horizontal = 6.dp)) { com.scrobblestats.app.ui.components.GenreCard(genreUi, if (de) "Gesamte Zeit" else "All time", {}) }
                8 -> com.scrobblestats.app.ui.screens.StreaksScreen(com.scrobblestats.app.ui.screens.StreaksUi(streakDetails, false), true, {}, {}, {})
                9 -> ReviewScreen(ReviewUi(listOf(review!!.year), review!!.year, review), {}, {}, {})
                else -> SetupScreen(SetupState(), { _, _, _, _, _ -> }, language = if (de) AppLanguage.GERMAN else AppLanguage.ENGLISH)
            }
        }
    }

    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeEn1() = store(1, false)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeEn2() = store(2, false)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeEn3() = store(3, false)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeEn4() = store(4, false)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeEn5() = store(5, false)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeEn6() = store(6, false)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeEn7() = store(7, false)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeEn8() = store(8, false)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeEn9() = store(9, false)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun storeEn10() = store(10, false)
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun storeDe1() = store(1, true)
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun storeDe2() = store(2, true)
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun storeDe3() = store(3, true)
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun storeDe4() = store(4, true)
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun storeDe5() = store(5, true)
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun storeDe6() = store(6, true)
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun storeDe7() = store(7, true)
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun storeDe8() = store(8, true)
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun storeDe9() = store(9, true)
    @Test @Config(qualifiers = "de-w400dp-h860dp-xhdpi") fun storeDe10() = store(10, true)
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
                com.scrobblestats.app.ui.screens.InfoFieldsCard(setOf(com.scrobblestats.app.domain.InfoField.ISRC)) {}
                com.scrobblestats.app.ui.screens.PictureSourcesCard(com.scrobblestats.app.data.ArtSources(true, false, false), {}, {}, {})
                com.scrobblestats.app.ui.screens.FeaturesCard(emptySet(), true, true, true, {}, {}, {}, {})
                com.scrobblestats.app.ui.screens.NotificationsCard(true, false, {}, {}, false, {})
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

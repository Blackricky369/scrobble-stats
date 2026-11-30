package com.scrobblestats.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scrobblestats.app.data.ExportFormat
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.domain.SyncStatus
import com.scrobblestats.app.ui.components.Equalizer
import com.scrobblestats.app.ui.components.PeriodChips
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.periodLabel
import com.scrobblestats.app.ui.screens.AnalysisScreen
import com.scrobblestats.app.ui.screens.DetailScreen
import com.scrobblestats.app.ui.screens.FriendScreen
import com.scrobblestats.app.ui.screens.OverviewScreen
import com.scrobblestats.app.ui.screens.RankingsScreen
import com.scrobblestats.app.ui.screens.ReviewScreen
import com.scrobblestats.app.ui.screens.SettingsScreen
import com.scrobblestats.app.ui.screens.SetupScreen
import com.scrobblestats.app.ui.screens.appFieldColors
import com.scrobblestats.app.ui.screens.syncPhaseText
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import com.scrobblestats.app.ui.theme.ScrobbleTheme
import com.scrobblestats.app.domain.SavedFriend
import com.scrobblestats.app.ui.components.NowPlayingActions
import com.scrobblestats.app.ui.components.NowPlayingCard
import com.scrobblestats.app.ui.screens.AppearanceExtras
import com.scrobblestats.app.ui.screens.BackupCard
import com.scrobblestats.app.ui.screens.ErrorLogScreen
import com.scrobblestats.app.ui.screens.InfoFieldsCard
import com.scrobblestats.app.ui.screens.InfoFieldsScreen
import com.scrobblestats.app.ui.screens.NotificationsCard
import com.scrobblestats.app.ui.screens.PlayersScreen
import com.scrobblestats.app.ui.screens.PlayerAppsCard
import com.scrobblestats.app.ui.screens.QueueScreen
import com.scrobblestats.app.ui.screens.RecentScreen
import com.scrobblestats.app.ui.screens.ScrobbleCard
import com.scrobblestats.app.ui.screens.StorageCard
import com.scrobblestats.app.ui.screens.StreaksScreen
import com.scrobblestats.app.ui.screens.SyncIntervalRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import java.time.LocalDate
import java.time.ZoneOffset

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private fun applySystemBars(light: Boolean) {
        val t = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = if (light) SystemBarStyle.light(t, t) else SystemBarStyle.dark(t),
            navigationBarStyle = if (light) SystemBarStyle.light(t, t) else SystemBarStyle.dark(t),
        )
        // window background shows briefly during transitions – match the theme
        window.setBackgroundDrawable((if (light) com.scrobblestats.app.ui.theme.LightPalette else com.scrobblestats.app.ui.theme.DarkPalette).background.toArgb().toDrawable())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // read synchronously so the first frame already has the right theme
        val lightAtStart = getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean("light_mode", false)
        Amoled.use(lightAtStart)
        applySystemBars(lightAtStart)
        super.onCreate(savedInstanceState)
        handleAuthCallback(intent)
        setContent {
            val accent by vm.accent.collectAsStateWithLifecycle()
            val light by vm.lightMode.collectAsStateWithLifecycle()
            LaunchedEffect(light) { applySystemBars(light) }
            ScrobbleTheme(accent, light) {
                LaunchedEffect(Unit) {
                    vm.openUrl.collect { url -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } }
                }
                val deezerImages by vm.deezerImages.collectAsStateWithLifecycle()
                androidx.compose.runtime.CompositionLocalProvider(
                    com.scrobblestats.app.ui.components.LocalArtwork provides (application as ScrobbleStatsApp).container.artwork,
                    com.scrobblestats.app.ui.components.LocalArtworkEnabled provides deezerImages,
                ) { Root(vm) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        com.scrobblestats.app.widget.LiveMedia.ensureBound(this) // e.g. right after the permission was granted
        vm.onAppResumed() // back from the Last.fm confirmation in the browser
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAuthCallback(intent)
    }

    private fun handleAuthCallback(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "scrobblestats" && data.host == "auth") {
            data.getQueryParameter("token")?.let { vm.completeWebAuth(it) }
        }
    }
}

private enum class Tab(val labelRes: Int, val icon: ImageVector?, val iconRes: Int? = null) {
    OVERVIEW(R.string.tab_overview, Icons.Filled.Home),
    ANALYSIS(R.string.tab_analysis, Icons.Filled.DateRange),
    RANKINGS(R.string.tab_rankings, Icons.AutoMirrored.Filled.List),
    RECENT(R.string.tab_recent, null, R.drawable.ic_history),
    SETTINGS(R.string.tab_settings, Icons.Filled.Settings);

    /** Tabs that show statistics of the selected period. */
    val usesPeriod: Boolean get() = this == OVERVIEW || this == ANALYSIS || this == RANKINGS
}

/** Full-screen pages opened from the tabs. */
private enum class Sub { STREAKS, QUEUE, PLAYERS, INFO_FIELDS, ERROR_LOG }

@Composable
private fun Root(vm: MainViewModel) {
    val auth by vm.auth.collectAsStateWithLifecycle()
    val accent by vm.accent.collectAsStateWithLifecycle()
    when (val a = auth) {
        AuthState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = LocalAccent.current)
        }
        AuthState.LoggedOut -> {
            val setup by vm.setup.collectAsStateWithLifecycle()
            val language by vm.language.collectAsStateWithLifecycle()
            SetupScreen(
                setup, vm::login, onReopenBrowser = vm::reopenSetupBrowser, onConfirmed = { vm.completeWebAuth() }, onCancelWeb = vm::cancelSetupWeb,
                language = language, onLanguage = vm::setLanguage,
            )
        }
        is AuthState.LoggedIn -> {
            NotificationPermissionOnce()
            LoggedIn(vm, a.creds.username)
        }
    }
}

/** Asks once for the notification permission (progress of the first full sync, Android 13+). */
@Composable
private fun NotificationPermissionOnce() {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted && !prefs.getBoolean("asked_notifications", false)) {
            prefs.edit { putBoolean("asked_notifications", true) }
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun LoggedIn(vm: MainViewModel, username: String) {
    val detail by vm.detail.collectAsStateWithLifecycle()
    val friend by vm.friend.collectAsStateWithLifecycle()
    val review by vm.review.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val custom by vm.custom.collectAsStateWithLifecycle()
    var showReview by rememberSaveable { mutableStateOf(false) }
    var sub by rememberSaveable { mutableStateOf<Sub?>(null) }
    val openItem: (RankedItem) -> Unit = { vm.openDetail(it.kind, it.name, it.subtitle) }
    val openSub: (Sub) -> Unit = { s ->
        sub = s
        when (s) {
            Sub.STREAKS -> vm.openStreaks()
            Sub.ERROR_LOG -> vm.loadErrorLog()
            else -> {}
        }
    }

    Box(Modifier.fillMaxSize()) {
        MainScaffold(vm, username, onOpenItem = openItem, onOpenReview = { showReview = true; vm.openReview() }, onOpenSub = openSub)

        Overlay(sub != null) {
            val context = LocalContext.current
            BackHandler { sub = null }
            when (sub) {
                Sub.STREAKS -> {
                    val ui by vm.streakPage.collectAsStateWithLifecycle()
                    val reminder by vm.streakReminder.collectAsStateWithLifecycle()
                    StreaksScreen(ui, reminder, { vm.setStreakReminder(it) }, onBack = { sub = null }, onOpenItem = openItem)
                }
                Sub.QUEUE -> {
                    val items by vm.queue.collectAsStateWithLifecycle()
                    val scrobble by vm.scrobbleUi.collectAsStateWithLifecycle()
                    QueueScreen(items, scrobble.status, onBack = { sub = null }, onSendNow = vm::sendQueueNow,
                        onSave = { vm.saveQueued(it) }, onDelete = { vm.deleteQueued(it) })
                }
                Sub.PLAYERS -> {
                    val scrobble by vm.scrobbleUi.collectAsStateWithLifecycle()
                    PlayersScreen(
                        scrobble.players, scrobble.enabled, onBack = { sub = null },
                        onToggle = { p, a -> vm.setPlayerAllowed(p, a) }, onControl = { p, a -> vm.setControlAllowed(p, a) },
                        onForget = { vm.forgetPlayer(it) },
                    )
                }
                Sub.INFO_FIELDS -> {
                    val disabled by vm.disabledInfo.collectAsStateWithLifecycle()
                    InfoFieldsScreen(disabled, onBack = { sub = null }, onToggle = { f, on -> vm.setInfoField(f, on) }, onMany = { f, on -> vm.setInfoFields(f, on) })
                }
                Sub.ERROR_LOG -> {
                    val text by vm.errorLog.collectAsStateWithLifecycle()
                    ErrorLogScreen(text, onBack = { sub = null }, onClear = { vm.clearErrorLog() }, onShare = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.takeLast(100_000))
                            .putExtra(Intent.EXTRA_SUBJECT, "Scrobble Stats " + BuildConfig.VERSION_NAME + " – error log")
                        runCatching { context.startActivity(Intent.createChooser(send, null)) }
                    })
                }
                null -> {}
            }
        }

        Overlay(showReview) {
            BackHandler { showReview = false }
            ReviewScreen(review, vm::selectYear, onBack = { showReview = false }, onOpenItem = openItem)
        }
        Overlay(friend != null) {
            friend?.let { f ->
                BackHandler { vm.closeFriend() }
                FriendScreen(f, vm::friendPeriod, onBack = vm::closeFriend)
            }
        }
        Overlay(detail != null) {
            detail?.let { d ->
                BackHandler { vm.closeDetail() }
                DetailScreen(d, periodLabel(period, custom), onBack = vm::closeDetail, onOpenItem = openItem)
            }
        }
    }
}

@Composable
private fun Overlay(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = slideInHorizontally { it / 3 } + fadeIn(),
        exit = slideOutHorizontally { it / 3 } + fadeOut(),
    ) {
        Surface(Modifier.fillMaxSize(), color = Amoled.Background) { content() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(vm: MainViewModel, username: String, onOpenItem: (RankedItem) -> Unit, onOpenReview: () -> Unit, onOpenSub: (Sub) -> Unit) {
    val accentColor = LocalAccent.current
    val accent by vm.accent.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val custom by vm.custom.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val nowPlaying by vm.shownNowPlaying.collectAsStateWithLifecycle()
    val npUi by vm.npUi.collectAsStateWithLifecycle()
    val visiblePeriods by vm.visiblePeriods.collectAsStateWithLifecycle()
    val statsMap by vm.stats.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val tagsMap by vm.tags.collectAsStateWithLifecycle()
    val genreMap by vm.genre.collectAsStateWithLifecycle()
    val streaks by vm.streaks.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showRangePicker by rememberSaveable { mutableStateOf(false) }
    var showFriendDialog by rememberSaveable { mutableStateOf(false) }
    val current = Tab.entries[tab]
    val stats: StatsSnapshot? = statsMap[period]
    val snackbar = remember { SnackbarHostState() }

    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.CSV.mime)) { uri ->
        uri?.let { vm.export(it, ExportFormat.CSV) }
    }
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.JSON.mime)) { uri ->
        uri?.let { vm.export(it, ExportFormat.JSON) }
    }
    val backupExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { vm.exportSettings(it) }
    }
    val backupImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importSettings(it) }
    }

    LaunchedEffect(error) { error?.let { snackbar.showSnackbar(it); vm.dismissError() } }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        containerColor = Amoled.Background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Equalizer(Modifier.size(width = 18.dp, height = 16.dp), accentColor, bars = 3)
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(current.labelRes), fontWeight = FontWeight.Bold)
                        }
                    },
                    actions = {
                        IconButton(onClick = { showFriendDialog = true }) {
                            Icon(Icons.Filled.Person, stringResource(R.string.friend_open), tint = Amoled.TextSecondary)
                        }
                        Spacer(Modifier.width(4.dp))
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Amoled.Background, titleContentColor = Amoled.TextPrimary),
                )
                if (current.usesPeriod) PeriodChips(period, vm::selectPeriod, custom = custom, onCustom = { showRangePicker = true }, visible = visiblePeriods)
                SyncBar(sync, loading && stats != null)
                HorizontalDivider(color = Amoled.Outline)
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Amoled.Background, tonalElevation = 0.dp) {
                Tab.entries.forEachIndexed { i, t ->
                    val label = stringResource(t.labelRes)
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = {
                            if (t.icon != null) Icon(t.icon, contentDescription = null)
                            else Icon(painterResource(t.iconRes!!), contentDescription = null)
                        },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = accentColor, selectedTextColor = accentColor,
                            indicatorColor = accentColor.copy(alpha = 0.14f),
                            unselectedIconColor = Amoled.TextMuted, unselectedTextColor = Amoled.TextMuted,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        val pullState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = vm::refresh,
            state = pullState,
            modifier = Modifier.fillMaxSize().padding(padding),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = Amoled.CardRaised, color = accentColor,
                )
            },
        ) {
            if (stats == null && current.usesPeriod) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = accentColor)
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.loading_period, periodLabel(period, custom)), color = Amoled.TextSecondary)
                    }
                }
            } else {
                AnimatedContent(current, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { t ->
                    when (t) {
                        Tab.OVERVIEW -> OverviewScreen(
                            username, profile, nowPlaying, period, custom, stats, onOpenItem, onOpenReview, streaks = streaks,
                            nowPlayingSlot = {
                                NowPlayingCard(nowPlaying, npUi, NowPlayingActions(
                                    onControl = vm::control, onLove = vm::toggleLove, onToggleInfo = vm::toggleTrackInfo,
                                    onConfigureInfo = { onOpenSub(Sub.INFO_FIELDS) },
                                    onOpenTrack = { nowPlaying?.let { vm.openDetail(com.scrobblestats.app.domain.ItemKind.TRACK, it.track, it.artist) } },
                                ))
                            },
                            onOpenStreaks = { onOpenSub(Sub.STREAKS) },
                        )
                        Tab.RECENT -> {
                            val recent by vm.recent.collectAsStateWithLifecycle()
                            RecentScreen(recent, vm::search, vm::loadMoreRecent, onOpenItem, onOpenQueue = { onOpenSub(Sub.QUEUE) })
                        }
                        Tab.ANALYSIS -> AnalysisScreen(period, custom, stats, tagsMap[period], onOpenItem, genreMap[period], vm::setGenreScope)
                        Tab.RANKINGS -> RankingsScreen(stats, onOpenItem)
                        Tab.SETTINGS -> {
                            val autoSync by vm.autoSync.collectAsStateWithLifecycle()
                            val sessionUser by vm.sessionUser.collectAsStateWithLifecycle()
                            val hasSecret by vm.hasApiSecret.collectAsStateWithLifecycle()
                            val session by vm.session.collectAsStateWithLifecycle()
                            val language by vm.language.collectAsStateWithLifecycle()
                            val light by vm.lightMode.collectAsStateWithLifecycle()
                            val interval by vm.syncInterval.collectAsStateWithLifecycle()
                            val scrobble by vm.scrobbleUi.collectAsStateWithLifecycle()
                            val disabledInfo by vm.disabledInfo.collectAsStateWithLifecycle()
                            val reminder by vm.streakReminder.collectAsStateWithLifecycle()
                            val weekly by vm.weeklyReport.collectAsStateWithLifecycle()
                            val storage by vm.storage.collectAsStateWithLifecycle()
                            LaunchedEffect(Unit) { vm.loadStorage() }
                            SettingsScreen(
                                username, sync, autoSync, sessionUser, hasSecret, session, accent, language,
                                onAccent = { vm.setAccent(it) }, onLanguage = vm::setLanguage, onAutoSync = { vm.setAutoSync(it) },
                                onSyncNow = vm::syncNow, onResetData = { vm.resetLocalData() },
                                onExport = { f ->
                                    val name = "scrobbles-$username-${LocalDate.now()}.${f.extension}"
                                    if (f == ExportFormat.CSV) exportCsv.launch(name) else exportJson.launch(name)
                                },
                                onMobileLogin = { s, p, k -> vm.mobileLogin(s, p, k) }, onWebAuth = { s, k -> vm.startWebAuth(s, k) },
                                onCompleteWebAuth = { vm.completeWebAuth() }, onDisconnect = { vm.disconnectSession() },
                                onLogout = { vm.logout() },
                                syncExtra = { SyncIntervalRow(interval, autoSync) { vm.setSyncInterval(it) } },
                                appearanceExtra = { AppearanceExtras(light, { vm.setLightMode(it) }, visiblePeriods) { vm.togglePeriod(it) } },
                                afterSync = {
                                    ScrobbleCard(
                                        scrobble, onEnabled = { vm.setScrobbleEnabled(it) }, onAutoCorrect = { vm.setAutoCorrect(it) },
                                        onOpenPlayers = { onOpenSub(Sub.PLAYERS) }, onOpenQueue = { onOpenSub(Sub.QUEUE) },
                                    )
                                    PlayerAppsCard(scrobble.players) { onOpenSub(Sub.PLAYERS) }
                                    val deezerImages by vm.deezerImages.collectAsStateWithLifecycle()
                                    InfoFieldsCard(disabledInfo, deezerImages, vm::setDeezerImages) { onOpenSub(Sub.INFO_FIELDS) }
                                    NotificationsCard(reminder, weekly, { vm.setStreakReminder(it) }, { vm.setWeeklyReport(it) })
                                },
                                beforePrivacy = {
                                    BackupCard(
                                        onExport = { backupExport.launch("scrobblestats-settings-${LocalDate.now()}.json") },
                                        onImport = { backupImport.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                    )
                                    StorageCard(storage, onClear = { vm.clearCache() }, onOpenLog = { onOpenSub(Sub.ERROR_LOG) })
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRangePicker) RangePickerDialog(
        initial = custom,
        onDismiss = { showRangePicker = false },
        onConfirm = { start, end -> showRangePicker = false; vm.setCustomRange(start, end) },
    )
    if (showFriendDialog) {
        val friends by vm.friends.collectAsStateWithLifecycle()
        FriendDialog(
            friends = friends,
            onDismiss = { showFriendDialog = false },
            onConfirm = { showFriendDialog = false; vm.openFriend(it) },
            onPin = { n, p -> vm.pinFriend(n, p) },
            onRemove = { vm.removeFriend(it) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangePickerDialog(initial: Pair<Long, Long>?, onDismiss: () -> Unit, onConfirm: (Long, Long) -> Unit) {
    val todayUtc = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initial?.let { java.time.Instant.ofEpochSecond(it.first).atZone(java.time.ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() },
        initialSelectedEndDateMillis = initial?.let { java.time.Instant.ofEpochSecond(it.second - 1).atZone(java.time.ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() },
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayUtc
        },
    )
    val accent = LocalAccent.current
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { state.selectedStartDateMillis?.let { s -> onConfirm(s, state.selectedEndDateMillis ?: s) } },
                enabled = state.selectedStartDateMillis != null,
            ) { Text(stringResource(R.string.apply), color = accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = Amoled.TextSecondary) } },
        colors = DatePickerDefaults.colors(containerColor = Amoled.CardRaised),
    ) {
        DateRangePicker(
            state = state,
            modifier = Modifier.weight(1f),
            title = { Text(stringResource(R.string.range_title), Modifier.padding(start = 24.dp, top = 16.dp), color = Amoled.TextSecondary) },
            colors = DatePickerDefaults.colors(
                containerColor = Amoled.CardRaised,
                selectedDayContainerColor = accent, selectedDayContentColor = Amoled.OnAccent,
                dayInSelectionRangeContainerColor = accent.copy(alpha = 0.22f), todayDateBorderColor = accent,
            ),
        )
    }
}

@Composable
private fun FriendDialog(
    friends: List<SavedFriend>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    onPin: (String, Boolean) -> Unit,
    onRemove: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    val accent = LocalAccent.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Amoled.CardRaised,
        title = { Text(stringResource(R.string.friend_open)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.friend_explain), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.setup_username)) }, shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                )
                if (friends.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.friend_recent), color = accent, style = MaterialTheme.typography.labelLarge)
                    friends.sortedWith(compareByDescending<SavedFriend> { it.pinned }.thenByDescending { it.lastUsed }).forEach { f ->
                        Row(
                            Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.show)) { onConfirm(f.name) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text((if (f.pinned) "★ " else "") + f.name, color = Amoled.TextPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton({ onPin(f.name, !f.pinned) }) {
                                Icon(
                                    Icons.Filled.Star,
                                    stringResource(if (f.pinned) R.string.friend_unpin else R.string.friend_pin),
                                    tint = if (f.pinned) accent else Amoled.TextSecondary,
                                )
                            }
                            IconButton({ onRemove(f.name) }) { Icon(Icons.Filled.Delete, stringResource(R.string.friend_delete), tint = Amoled.TextMuted) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ onConfirm(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.show), color = accent) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), color = Amoled.TextSecondary) } },
    )
}

@Composable
private fun SyncBar(sync: SyncStatus, loading: Boolean) {
    val accent = LocalAccent.current
    AnimatedVisibility(sync.running || loading) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            if (sync.running) {
                Row {
                    Text(syncPhaseText(sync), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Text(
                        sync.localCount.fmt() + if (sync.remoteTotal > 0) " / ${sync.remoteTotal.fmt()}" else "",
                        color = accent, style = MaterialTheme.typography.labelSmall,
                    )
                }
                Spacer(Modifier.height(4.dp))
                if (sync.remoteTotal > 0) LinearProgressIndicator(progress = { sync.progress }, Modifier.fillMaxWidth().height(3.dp), color = accent, trackColor = Amoled.Outline, drawStopIndicator = {})
                else LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp), color = accent, trackColor = Amoled.Outline)
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = accent, trackColor = Color.Transparent)
            }
        }
    }
}

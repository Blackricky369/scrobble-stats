package com.scrobblestats.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.edit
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
import java.time.LocalDate
import java.time.ZoneOffset

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        handleAuthCallback(intent)
        setContent {
            val accent by vm.accent.collectAsStateWithLifecycle()
            ScrobbleTheme(accent) {
                LaunchedEffect(Unit) {
                    vm.openUrl.collect { url -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } }
                }
                Root(vm)
            }
        }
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

private enum class Tab(val labelRes: Int, val icon: ImageVector) {
    OVERVIEW(R.string.tab_overview, Icons.Filled.Home),
    ANALYSIS(R.string.tab_analysis, Icons.Filled.DateRange),
    RANKINGS(R.string.tab_rankings, Icons.AutoMirrored.Filled.List),
    SETTINGS(R.string.tab_settings, Icons.Filled.Settings),
}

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
            SetupScreen(setup, vm::login)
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
    val openItem: (RankedItem) -> Unit = { vm.openDetail(it.kind, it.name, it.subtitle) }

    Box(Modifier.fillMaxSize()) {
        MainScaffold(vm, username, onOpenItem = openItem, onOpenReview = { showReview = true; vm.openReview() })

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
private fun MainScaffold(vm: MainViewModel, username: String, onOpenItem: (RankedItem) -> Unit, onOpenReview: () -> Unit) {
    val accentColor = LocalAccent.current
    val accent by vm.accent.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val custom by vm.custom.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val apiNowPlaying by vm.nowPlaying.collectAsStateWithLifecycle()
    val liveNowPlaying by com.scrobblestats.app.widget.LiveMedia.current.collectAsStateWithLifecycle()
    val nowPlaying = liveNowPlaying ?: apiNowPlaying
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
                if (current != Tab.SETTINGS) PeriodChips(period, vm::selectPeriod, custom = custom, onCustom = { showRangePicker = true })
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
                        icon = { Icon(t.icon, contentDescription = null) }, label = { Text(label, maxLines = 1) },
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
            if (stats == null && current != Tab.SETTINGS) {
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
                        Tab.OVERVIEW -> OverviewScreen(username, profile, nowPlaying, period, custom, stats, onOpenItem, onOpenReview, streaks = streaks)
                        Tab.ANALYSIS -> AnalysisScreen(period, custom, stats, tagsMap[period], onOpenItem, genreMap[period], vm::setGenreScope)
                        Tab.RANKINGS -> RankingsScreen(stats, onOpenItem)
                        Tab.SETTINGS -> {
                            val autoSync by vm.autoSync.collectAsStateWithLifecycle()
                            val sessionUser by vm.sessionUser.collectAsStateWithLifecycle()
                            val hasSecret by vm.hasApiSecret.collectAsStateWithLifecycle()
                            val session by vm.session.collectAsStateWithLifecycle()
                            val language by vm.language.collectAsStateWithLifecycle()
                            SettingsScreen(
                                username, sync, autoSync, sessionUser, hasSecret, session, accent, language,
                                onAccent = { vm.setAccent(it) }, onLanguage = vm::setLanguage, onAutoSync = { vm.setAutoSync(it) },
                                onSyncNow = vm::syncNow, onResetData = { vm.resetLocalData() },
                                onExport = { f ->
                                    val name = "scrobbles-$username-${LocalDate.now()}.${f.extension}"
                                    if (f == ExportFormat.CSV) exportCsv.launch(name) else exportJson.launch(name)
                                },
                                onMobileLogin = vm::mobileLogin, onWebAuth = vm::startWebAuth,
                                onCompleteWebAuth = { vm.completeWebAuth() }, onDisconnect = { vm.disconnectSession() },
                                onLogout = { vm.logout() },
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
    if (showFriendDialog) FriendDialog(
        onDismiss = { showFriendDialog = false },
        onConfirm = { showFriendDialog = false; vm.openFriend(it) },
    )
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
                selectedDayContainerColor = accent, selectedDayContentColor = Color.Black,
                dayInSelectionRangeContainerColor = accent.copy(alpha = 0.22f), todayDateBorderColor = accent,
            ),
        )
    }
}

@Composable
private fun FriendDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val accent = LocalAccent.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Amoled.CardRaised,
        title = { Text(stringResource(R.string.friend_open)) },
        text = {
            Column {
                Text(stringResource(R.string.friend_explain), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.setup_username)) }, shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                )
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

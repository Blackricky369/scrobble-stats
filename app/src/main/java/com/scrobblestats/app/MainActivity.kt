package com.scrobblestats.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.domain.SyncStatus
import com.scrobblestats.app.ui.components.Equalizer
import com.scrobblestats.app.ui.components.PeriodChips
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.screens.AccentToggle
import com.scrobblestats.app.ui.screens.AnalysisScreen
import com.scrobblestats.app.ui.screens.OverviewScreen
import com.scrobblestats.app.ui.screens.RankingsScreen
import com.scrobblestats.app.ui.screens.SettingsScreen
import com.scrobblestats.app.ui.screens.SetupScreen
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import com.scrobblestats.app.ui.theme.ScrobbleTheme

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
                    vm.openUrl.collect { url -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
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

private enum class Tab(val label: String, val icon: ImageVector) {
    OVERVIEW("Übersicht", Icons.Filled.Home),
    ANALYSIS("Analyse", Icons.Filled.DateRange),
    RANKINGS("Ranglisten", Icons.AutoMirrored.Filled.List),
    SETTINGS("Einstellungen", Icons.Filled.Settings),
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
            SetupScreen(setup, accent, vm::toggleAccent, vm::login)
        }
        is AuthState.LoggedIn -> MainScaffold(vm, a.creds.username)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(vm: MainViewModel, username: String) {
    val accentColor = LocalAccent.current
    val accent by vm.accent.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val nowPlaying by vm.nowPlaying.collectAsStateWithLifecycle()
    val statsMap by vm.stats.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val tagsMap by vm.tags.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val current = Tab.entries[tab]
    val stats: StatsSnapshot? = statsMap[period]
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(error) {
        error?.let { snackbar.showSnackbar(it); vm.dismissError() }
    }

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
                            Text(current.label, fontWeight = FontWeight.Bold)
                        }
                    },
                    actions = {
                        AccentToggle(accent, vm::toggleAccent)
                        Spacer(Modifier.width(12.dp))
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Amoled.Background, titleContentColor = Amoled.TextPrimary),
                )
                if (current != Tab.SETTINGS) PeriodChips(period, vm::selectPeriod)
                SyncBar(sync, loading && stats != null)
                HorizontalDivider(color = Amoled.Outline)
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Amoled.Background, tonalElevation = 0.dp) {
                Tab.entries.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = { Icon(t.icon, t.label) }, label = { Text(t.label, maxLines = 1) },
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
                        Text("Lade ${period.label} …", color = Amoled.TextSecondary)
                    }
                }
            } else {
                AnimatedContent(current, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { t ->
                    when (t) {
                        Tab.OVERVIEW -> OverviewScreen(username, profile, nowPlaying, period, stats)
                        Tab.ANALYSIS -> AnalysisScreen(period, stats, tagsMap[period])
                        Tab.RANKINGS -> RankingsScreen(stats)
                        Tab.SETTINGS -> {
                            val autoSync by vm.autoSync.collectAsStateWithLifecycle()
                            val sessionUser by vm.sessionUser.collectAsStateWithLifecycle()
                            val hasSecret by vm.hasApiSecret.collectAsStateWithLifecycle()
                            val session by vm.session.collectAsStateWithLifecycle()
                            SettingsScreen(
                                username, sync, autoSync, sessionUser, hasSecret, session, accent,
                                onAccent = { vm.setAccent(it) }, onAutoSync = { vm.setAutoSync(it) },
                                onSyncNow = { vm.syncNow() }, onResetData = { vm.resetLocalData() },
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
}

@Composable
private fun SyncBar(sync: SyncStatus, loading: Boolean) {
    val accent = LocalAccent.current
    AnimatedVisibility(sync.running || loading) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            if (sync.running) {
                Row {
                    Text(sync.phase.ifEmpty { "Synchronisiere …" }, color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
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

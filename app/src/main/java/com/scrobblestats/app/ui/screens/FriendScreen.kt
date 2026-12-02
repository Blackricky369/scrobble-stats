package com.scrobblestats.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.FriendUi
import com.scrobblestats.app.R
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.AlbumGrid
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.PeriodChips
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.components.periodLabel
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent

/** Read-only view of another user's public Last.fm profile (API only, nothing is stored). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendScreen(ui: FriendUi, onPeriod: (Period) -> Unit, onBack: () -> Unit, showCompat: Boolean = true, onShareCompat: ((com.scrobblestats.app.domain.Compatibility) -> Unit)? = null) {
    val accent = LocalAccent.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val stats = ui.stats[ui.period]
    Scaffold(
        containerColor = Amoled.Background,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(ui.profile?.name ?: ui.username, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Amoled.Background, titleContentColor = Amoled.TextPrimary, navigationIconContentColor = Amoled.TextPrimary),
                )
                PeriodChips(ui.period, onPeriod)
                PrimaryTabRow(selectedTabIndex = tab, containerColor = Amoled.Background, contentColor = accent, divider = { HorizontalDivider(color = Amoled.Outline) }) {
                    listOf(R.string.tab_overview, R.string.tab_albums, R.string.tab_rankings).forEachIndexed { i, res ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(res)) },
                            selectedContentColor = accent, unselectedContentColor = Amoled.TextSecondary)
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                ui.error != null && stats == null -> EmptyHint(ui.error)
                stats == null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = accent)
                else -> when (tab) {
                    0 -> Column {
                        Text(
                            stringResource(R.string.friend_note), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                        OverviewScreen(
                            username = ui.username, profile = ui.profile, nowPlaying = null, period = ui.period, custom = null,
                            stats = stats, onOpenItem = null, onOpenReview = null, showTimeline = false, showSourceNote = false,
                            extra = if (showCompat) { { com.scrobblestats.app.ui.components.CompatibilityCard(ui.compat, ui.compatLoading, ui.profile?.name ?: ui.username, ui.compatTooFew, onShareCompat) } } else null,
                        )
                    }
                    1 -> ScrollPage {
                        AppCard {
                            SectionTitle(stringResource(R.string.section_top_albums), stringResource(R.string.section_top_albums_sub, periodLabel(ui.period, null)))
                            AlbumGrid(stats.topAlbums, max = 30)
                        }
                    }
                    else -> RankingsScreen(stats)
                }
            }
        }
    }
}

package com.scrobblestats.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.scrobblestats.app.R
import com.scrobblestats.app.data.ArtSources
import com.scrobblestats.app.data.DashCard
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent

/** Where pictures come from: Deezer (on by default), iTunes and MusicBrainz (both off by default). */
@Composable
fun PictureSourcesCard(
    src: ArtSources,
    onDeezer: (Boolean) -> Unit,
    onItunes: (Boolean) -> Unit,
    onMusicBrainz: (Boolean) -> Unit,
) {
    AppCard {
        SectionTitle(stringResource(R.string.pictures_title), stringResource(R.string.pictures_sub))
        SwitchRow(stringResource(R.string.deezer_images), stringResource(R.string.deezer_images_sub), src.deezer, onChange = onDeezer)
        SwitchRow(stringResource(R.string.itunes_covers), stringResource(R.string.itunes_covers_sub), src.itunes, onChange = onItunes)
        SwitchRow(stringResource(R.string.musicbrainz_covers), stringResource(R.string.musicbrainz_covers_sub), src.musicBrainz, onChange = onMusicBrainz)
        Text(stringResource(R.string.pictures_player_note), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Features that can be switched off: cards, "on this day", genre data, friends. */
@Composable
fun FeaturesCard(
    hidden: Set<DashCard>,
    onThisDay: Boolean,
    genreData: Boolean,
    friends: Boolean,
    onOpenCards: () -> Unit,
    onOnThisDay: (Boolean) -> Unit,
    onGenreData: (Boolean) -> Unit,
    onFriends: (Boolean) -> Unit,
) {
    AppCard {
        SectionTitle(stringResource(R.string.features_title), stringResource(R.string.features_sub))
        LinkRow(stringResource(R.string.cards_title), stringResource(R.string.info_settings_value, DashCard.entries.size - hidden.size, DashCard.entries.size), onOpenCards)
        SwitchRow(stringResource(R.string.feature_on_this_day), stringResource(R.string.feature_on_this_day_sub), onThisDay, onChange = onOnThisDay)
        SwitchRow(stringResource(R.string.feature_genre_data), stringResource(R.string.feature_genre_data_sub), genreData, onChange = onGenreData)
        SwitchRow(stringResource(R.string.feature_friends), stringResource(R.string.feature_friends_sub), friends, onChange = onFriends)
    }
}

/** Sub page: every card of overview and analysis on its own. */
@Composable
fun CardsScreen(hidden: Set<DashCard>, genreData: Boolean, onBack: () -> Unit, onToggle: (DashCard, Boolean) -> Unit) {
    val accent = LocalAccent.current
    SubPage(stringResource(R.string.cards_title), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.cards_sub), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
            listOf(
                R.string.tab_overview to listOf(DashCard.REVIEW, DashCard.STREAKS, DashCard.TOP_ARTISTS, DashCard.TIMELINE, DashCard.DISTRIBUTION),
                R.string.tab_analysis to listOf(DashCard.TAG_CLOUD, DashCard.GENRE_RADAR, DashCard.HOURS, DashCard.WEEKDAYS, DashCard.TOP_ALBUMS),
            ).forEach { (tab, cards) ->
                AppCard {
                    Text(stringResource(tab), color = accent, style = MaterialTheme.typography.titleMedium)
                    cards.forEach { c ->
                        val on = c !in hidden
                        val needsGenres = c == DashCard.TAG_CLOUD || c == DashCard.GENRE_RADAR
                        Row(Modifier.fillMaxWidth().clickable { onToggle(c, !on) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(on, { onToggle(c, it) }, colors = CheckboxDefaults.colors(checkedColor = accent, checkmarkColor = Amoled.OnAccent))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(c.labelRes), color = Amoled.TextPrimary)
                                if (needsGenres && !genreData) Text(stringResource(R.string.cards_needs_genres), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Small, unobtrusive support line at the end of the settings: Bitcoin and Lightning. */
@Composable
fun DonateRow() {
    var open by rememberSaveable { mutableStateOf(false) }
    Text(
        "♥ " + stringResource(R.string.donate_link),
        color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = true }.padding(horizontal = 10.dp, vertical = 6.dp),
    )
    if (open) DonateDialog { open = false }
}

const val DONATE_BITCOIN = "bc1pcz0aeza368r6cjfj28nyee83ueds93xk5lw5u56msf9x40657pmqnjq2y7"
const val DONATE_LIGHTNING = "magentagecko25@primal.net"

@Composable
private fun DonateDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val accent = LocalAccent.current
    fun copy(text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Scrobble Stats", text))
    }
    fun openUri(uri: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri.toUri())) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Amoled.CardRaised,
        title = { Text(stringResource(R.string.donate_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.donate_text), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                listOf(
                    Triple(stringResource(R.string.donate_bitcoin), DONATE_BITCOIN, "bitcoin:$DONATE_BITCOIN"),
                    Triple(stringResource(R.string.donate_lightning), DONATE_LIGHTNING, "lightning:$DONATE_LIGHTNING"),
                ).forEach { (label, value, uri) ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Amoled.Card).padding(10.dp)) {
                        Text(label, color = accent, style = MaterialTheme.typography.labelLarge)
                        SelectionContainer { Text(value, color = Amoled.TextPrimary, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                        Row {
                            TextButton({ copy(value) }) { Text(stringResource(R.string.donate_copy), color = accent) }
                            TextButton({ openUri(uri) }) { Text(stringResource(R.string.donate_open_wallet), color = accent) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close), color = accent) } },
    )
}

/** Shown once after an update reset "battery: unrestricted". */
@Composable
fun BatteryLostDialog(onFix: () -> Unit, onDismiss: () -> Unit) {
    val accent = LocalAccent.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Amoled.CardRaised,
        title = { Text(stringResource(R.string.battery_lost_title)) },
        text = { Text(stringResource(R.string.battery_lost_text), color = Amoled.TextSecondary) },
        confirmButton = { TextButton(onFix) { Text(stringResource(R.string.battery_fix), color = accent) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.later), color = Amoled.TextSecondary) } },
    )
}

/** Inside the notifications card: optional lock screen notification. */
@Composable
fun LockScreenRow(on: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val live = com.scrobblestats.app.widget.LiveMedia.isEnabled(context)
    HorizontalDivider(color = Amoled.Outline, modifier = Modifier.padding(vertical = 4.dp))
    SwitchRow(stringResource(R.string.lock_toggle), stringResource(if (live) R.string.lock_toggle_sub else R.string.lock_needs_live), on, onChange = onChange)
}

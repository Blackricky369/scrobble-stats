package com.scrobblestats.app.ui.screens

import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.scrobblestats.app.R
import com.scrobblestats.app.data.StorageInfo
import com.scrobblestats.app.data.SyncWorker
import com.scrobblestats.app.data.local.QueuedScrobble
import com.scrobblestats.app.domain.InfoField
import com.scrobblestats.app.domain.InfoGroup
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.PlayerApp
import com.scrobblestats.app.scrobble.ScrobbleRepository
import com.scrobblestats.app.scrobble.ScrobbleStatus
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.components.dateFormatter
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.formatDate
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.time.Instant
import java.time.ZoneId

// ---------------------------------------------------------------- small building blocks

@Composable
fun SwitchRow(title: String, sub: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val accent = LocalAccent.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Amoled.TextPrimary else Amoled.TextMuted)
            if (sub != null) Text(sub, color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked, onChange, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Amoled.OnAccent))
    }
}

@Composable
fun LinkRow(title: String, value: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Amoled.TextPrimary, modifier = Modifier.weight(1f))
        if (value != null) Text(value, color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Amoled.TextSecondary)
    }
}

@Composable
private fun Hint(text: String, warning: Boolean = false) {
    Text(
        text, color = if (warning) MaterialTheme.colorScheme.error else Amoled.TextMuted,
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp),
    )
}

@Composable
private fun <T> ChipRow(options: List<Pair<T, String>>, isSelected: (T) -> Boolean, onClick: (T) -> Unit) {
    val accent = LocalAccent.current
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, label) ->
            val sel = isSelected(v)
            FilterChip(
                selected = sel, onClick = { onClick(v) }, label = { Text(label) }, shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Amoled.CardRaised, labelColor = Amoled.TextSecondary,
                    selectedContainerColor = accent.copy(alpha = 0.16f), selectedLabelColor = accent,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true, selected = sel, borderColor = Amoled.Outline, selectedBorderColor = accent.copy(alpha = 0.6f),
                ),
            )
        }
    }
}

/** Same chip row for other screens of the settings package. */
@Composable
fun <T> ChipRowPublic(options: List<Pair<T, String>>, isSelected: (T) -> Boolean, onClick: (T) -> Unit) = ChipRow(options, isSelected, onClick)

/** Re-evaluates [check] whenever the app comes back to the foreground (e.g. from system settings). */
@Composable
private fun rememberOnResume(check: () -> Boolean): Boolean {
    var value by remember { mutableStateOf(check()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) value = check() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    return value
}

// ---------------------------------------------------------------- inside existing cards

/** Sync card: background sync interval. */
@Composable
fun ColumnScope.SyncIntervalRow(hours: Int, enabled: Boolean, onHours: (Int) -> Unit) {
    if (!enabled) return
    Text(stringResource(R.string.sync_interval), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
    Spacer(Modifier.height(6.dp))
    ChipRow(SyncWorker.INTERVALS.map { it to stringResource(R.string.hours_short, it) }, { it == hours }, onHours)
    Spacer(Modifier.height(4.dp))
}

/** Appearance card: light mode and the visible time ranges. */
@Composable
fun ColumnScope.AppearanceExtras(light: Boolean, onLight: (Boolean) -> Unit, visible: Set<Period>, onTogglePeriod: (Period) -> Unit) {
    Spacer(Modifier.height(14.dp))
    SwitchRow(stringResource(R.string.theme_light), stringResource(R.string.theme_light_sub), light, onChange = onLight)
    Spacer(Modifier.height(10.dp))
    Text(stringResource(R.string.periods_title), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
    Hint(stringResource(R.string.periods_sub))
    Spacer(Modifier.height(6.dp))
    ChipRow(Period.entries.map { it to stringResource(if (it == Period.CUSTOM) R.string.period_custom_pick else it.labelRes) }, { it in visible }) { p ->
        if (!(p in visible && visible.size == 1)) onTogglePeriod(p)
    }
}

// ---------------------------------------------------------------- scrobbling

data class ScrobbleSettingsUi(
    val enabled: Boolean = false,
    val autoCorrect: Boolean = true,
    val hasSession: Boolean = false,
    val players: List<PlayerApp> = emptyList(),
    val pending: Int = 0,
    val status: ScrobbleStatus = ScrobbleStatus(),
)

@Composable
fun ScrobbleCard(
    ui: ScrobbleSettingsUi,
    onEnabled: (Boolean) -> Unit,
    onAutoCorrect: (Boolean) -> Unit,
    onOpenPlayers: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenDiagnosis: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val live = rememberOnResume { com.scrobblestats.app.widget.LiveMedia.isEnabled(context) }
    val batteryOk = rememberOnResume {
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    // Scrobbling can only be switched on when everything it needs is in place (switching off always works).
    val ready = live && batteryOk && ui.hasSession
    AppCard {
        SectionTitle(stringResource(R.string.scrobble_title), stringResource(R.string.scrobble_sub))
        SwitchRow(stringResource(R.string.scrobble_toggle), if (!ready && !ui.enabled) stringResource(R.string.scrobble_requirements_hint) else null,
            ui.enabled, enabled = ui.enabled || ready, onChange = onEnabled)
        Spacer(Modifier.height(4.dp))
        RequirementRow(stringResource(R.string.req_session), ui.hasSession, stringResource(R.string.req_session_fix), null)
        RequirementRow(stringResource(R.string.req_live), live, stringResource(R.string.live_enable)) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, com.scrobblestats.app.widget.LiveMedia.component(context).flattenToString())
            runCatching { context.startActivity(intent) }
                .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
        }
        RequirementRow(stringResource(R.string.req_battery), batteryOk, stringResource(R.string.scrobble_battery_button)) {
            runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
        if (ui.enabled && !ready) Hint(stringResource(R.string.scrobble_requirement_lost), warning = true)
        Spacer(Modifier.height(4.dp))
        Hint(stringResource(R.string.scrobble_explain))
        if (ui.enabled) {
            Spacer(Modifier.height(6.dp))
            SwitchRow(stringResource(R.string.scrobble_autocorrect), stringResource(R.string.scrobble_autocorrect_sub), ui.autoCorrect, onChange = onAutoCorrect)
            HorizontalDivider(color = Amoled.Outline, modifier = Modifier.padding(vertical = 4.dp))
            LinkRow(stringResource(R.string.scrobble_players), stringResource(R.string.scrobble_players_value, ui.players.count { it.allowed }, ui.players.size), onOpenPlayers)
            if (ui.players.none { it.allowed }) Hint(stringResource(R.string.scrobble_no_player_allowed), warning = true)
        }
        LinkRow(stringResource(R.string.scrobble_queue), if (ui.pending > 0) pluralStringResource(R.plurals.queue_count, ui.pending, ui.pending) else null, onOpenQueue)
        if (onOpenDiagnosis != null) LinkRow(stringResource(R.string.diag_title), null, onOpenDiagnosis)
        if (ui.status.needsSession) Hint(stringResource(R.string.queue_no_session), warning = true)
        else ui.status.lastError?.let { Hint(stringResource(R.string.queue_last_error, it), warning = true) }
    }
}

/** One prerequisite: ✓ when fulfilled, otherwise a button that leads to the fix. */
@Composable
private fun RequirementRow(label: String, ok: Boolean, fixLabel: String, onFix: (() -> Unit)?) {
    val accent = LocalAccent.current
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✓" else "✗", color = if (ok) accent else MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp))
        Text(label, color = if (ok) Amoled.TextSecondary else Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (!ok) {
            if (onFix != null) TextButton(onFix) { Text(fixLabel, color = accent) }
            else Text(fixLabel, color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 8.dp).width(120.dp))
        }
    }
}

// ---------------------------------------------------------------- notifications, backup, storage

@Composable
fun NotificationsCard(
    reminder: Boolean, weekly: Boolean, onReminder: (Boolean) -> Unit, onWeekly: (Boolean) -> Unit,
    lockScreen: Boolean = false, onLockScreen: ((Boolean) -> Unit)? = null,
    onTestReminder: (() -> Unit)? = null, onTestWeekly: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val allowed = rememberOnResume { androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled() }
    AppCard {
        SectionTitle(stringResource(R.string.notifications_title))
        SwitchRow(stringResource(R.string.reminder_toggle), stringResource(R.string.reminder_toggle_sub), reminder, onChange = onReminder)
        SwitchRow(stringResource(R.string.weekly_toggle), stringResource(R.string.weekly_toggle_sub), weekly, onChange = onWeekly)
        if (onTestReminder != null && onTestWeekly != null && (reminder || weekly)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (reminder) TextButton(onTestReminder) { Text(stringResource(R.string.notif_test_reminder), color = LocalAccent.current) }
                if (weekly) TextButton(onTestWeekly) { Text(stringResource(R.string.notif_test_weekly), color = LocalAccent.current) }
            }
        }
        if (onLockScreen != null) LockScreenRow(lockScreen, onLockScreen)
        if (!allowed && (reminder || weekly || lockScreen)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.notifications_denied), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton({
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }
                }) { Text(stringResource(R.string.notifications_allow), color = LocalAccent.current) }
            }
        }
    }
}

@Composable
fun InfoFieldsCard(disabled: Set<InfoField>, onOpen: () -> Unit) {
    AppCard {
        SectionTitle(stringResource(R.string.info_settings), stringResource(R.string.info_settings_sub))
        val total = InfoField.entries.size
        LinkRow(stringResource(R.string.info_configure), stringResource(R.string.info_settings_value, total - disabled.size, total), onOpen)
    }
}

@Composable
fun BackupCard(onExport: () -> Unit, onImport: () -> Unit) {
    val accent = LocalAccent.current
    AppCard {
        SectionTitle(stringResource(R.string.backup_title), stringResource(R.string.backup_sub))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onExport, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.backup_export), color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            OutlinedButton(onImport, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.backup_import), color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

fun bytesText(b: Long): String = when {
    b >= 1L shl 30 -> String.format(java.util.Locale.getDefault(), "%.1f GB", b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> String.format(java.util.Locale.getDefault(), "%.1f MB", b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> String.format(java.util.Locale.getDefault(), "%.0f KB", b / (1L shl 10).toDouble())
    else -> "$b B"
}

@Composable
fun StorageCard(info: StorageInfo?, onClear: () -> Unit, onOpenLog: () -> Unit) {
    val accent = LocalAccent.current
    AppCard {
        SectionTitle(stringResource(R.string.storage_title), stringResource(R.string.storage_sub))
        if (info != null) {
            StorageRow(stringResource(R.string.storage_db), stringResource(R.string.storage_entries, bytesText(info.databaseBytes), info.scrobbles.fmt()))
            StorageRow(stringResource(R.string.storage_info), stringResource(R.string.storage_entries, bytesText(info.infoBytes), info.infoEntries.fmt()))
            StorageRow(stringResource(R.string.storage_images), bytesText(info.imageCacheBytes))
            StorageRow(stringResource(R.string.storage_http), bytesText(info.httpCacheBytes))
            StorageRow(stringResource(R.string.scrobble_queue), "${info.queue.fmt()} / ${ScrobbleRepository.MAX_QUEUE.fmt()}")
            StorageRow(stringResource(R.string.storage_log), bytesText(info.logBytes))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClear, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                Text(stringResource(R.string.storage_clear) + (info?.let { " (" + bytesText(it.cacheBytes) + ")" } ?: ""), color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(onOpenLog, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.errorlog_title), color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun StorageRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, color = Amoled.TextSecondary, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

// ---------------------------------------------------------------- full-screen sub pages

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubPage(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Scaffold(
        containerColor = Amoled.Background,
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Amoled.Background, titleContentColor = Amoled.TextPrimary, navigationIconContentColor = Amoled.TextPrimary),
            )
        },
    ) { padding -> Box(Modifier.fillMaxSize().padding(padding)) { content() } }
}

@Composable
fun QueueScreen(
    items: List<QueuedScrobble>,
    status: ScrobbleStatus,
    onBack: () -> Unit,
    onSendNow: () -> Unit,
    onSave: (QueuedScrobble) -> Unit,
    onDelete: (List<Long>) -> Unit,
) {
    val accent = LocalAccent.current
    var editing by remember { mutableStateOf<QueuedScrobble?>(null) }
    var confirmAll by rememberSaveable { mutableStateOf(false) }
    SubPage(stringResource(R.string.scrobble_queue), onBack) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Hint(stringResource(R.string.queue_explain))
                if (status.needsSession) Hint(stringResource(R.string.queue_no_session), warning = true)
                if (status.lastAttemptMs > 0) {
                    val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(status.lastAttemptMs))
                    val what = when (status.lastOutcome) {
                        com.scrobblestats.app.scrobble.SubmitOutcome.DONE -> stringResource(R.string.queue_sent_result, status.lastAccepted)
                        com.scrobblestats.app.scrobble.SubmitOutcome.NO_SESSION -> stringResource(R.string.queue_no_session_short)
                        else -> stringResource(R.string.queue_failed, status.lastError ?: "?")
                    }
                    Hint(stringResource(R.string.queue_last_attempt, time, what), warning = status.lastOutcome != com.scrobblestats.app.scrobble.SubmitOutcome.DONE)
                } else status.lastError?.let { Hint(stringResource(R.string.queue_last_error, it), warning = true) }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onSendNow, Modifier.weight(1f), enabled = items.any { it.status == QueuedScrobble.STATUS_PENDING }, shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Amoled.OnAccent)) { Text(stringResource(R.string.queue_send_now)) }
                    OutlinedButton({ confirmAll = true }, Modifier.weight(1f), enabled = items.isNotEmpty(), shape = RoundedCornerShape(12.dp)) {
                        Text(stringResource(R.string.queue_delete_all), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (items.isEmpty()) item { EmptyHint(stringResource(R.string.queue_empty)) }
            items(items, key = { it.id }) { q -> QueueRow(q, onEdit = { editing = q }, onDelete = { onDelete(listOf(q.id)) }) }
        }
    }
    editing?.let { q -> QueueEditDialog(q, onDismiss = { editing = null }, onSave = { onSave(it); editing = null }) }
    if (confirmAll) AlertDialog(
        onDismissRequest = { confirmAll = false }, containerColor = Amoled.CardRaised,
        text = { Text(stringResource(R.string.queue_delete_all_confirm)) },
        confirmButton = { TextButton({ confirmAll = false; onDelete(items.map { it.id }) }) { Text(stringResource(R.string.queue_delete_all), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirmAll = false }) { Text(stringResource(R.string.cancel), color = Amoled.TextSecondary) } },
    )
}

@Composable
private fun QueueRow(q: QueuedScrobble, onEdit: () -> Unit, onDelete: () -> Unit) {
    val time = Instant.ofEpochSecond(q.uts).atZone(ZoneId.systemDefault())
    AppCard(contentPadding = PaddingValues(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(q.track, color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(q.artist, q.album).filter { it.isNotBlank() }.joinToString(" · "), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatDate(q.uts, "dMMMyyyy") + " " + time.format(dateFormatter("Hm")), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
                if (q.status == QueuedScrobble.STATUS_REJECTED) {
                    Text(
                        if (q.lastError == ScrobbleRepository.TOO_OLD) stringResource(R.string.queue_too_old) else stringResource(R.string.queue_rejected, q.lastError.orEmpty()),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            IconButton(onEdit) { Icon(Icons.Filled.Edit, stringResource(R.string.queue_edit), tint = Amoled.TextSecondary) }
            IconButton(onDelete) { Icon(Icons.Filled.Delete, stringResource(R.string.queue_delete), tint = Amoled.TextSecondary) }
        }
    }
}

@Composable
private fun QueueEditDialog(q: QueuedScrobble, onDismiss: () -> Unit, onSave: (QueuedScrobble) -> Unit) {
    var artist by rememberSaveable { mutableStateOf(q.artist) }
    var track by rememberSaveable { mutableStateOf(q.track) }
    var album by rememberSaveable { mutableStateOf(q.album) }
    val accent = LocalAccent.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Amoled.CardRaised,
        title = { Text(stringResource(R.string.queue_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(artist, { artist = it }, singleLine = true, label = { Text(stringResource(R.string.queue_field_artist)) }, shape = RoundedCornerShape(14.dp), colors = appFieldColors())
                OutlinedTextField(track, { track = it }, singleLine = true, label = { Text(stringResource(R.string.queue_field_track)) }, shape = RoundedCornerShape(14.dp), colors = appFieldColors())
                OutlinedTextField(album, { album = it }, singleLine = true, label = { Text(stringResource(R.string.queue_field_album)) }, shape = RoundedCornerShape(14.dp), colors = appFieldColors())
            }
        },
        confirmButton = {
            TextButton({ onSave(q.copy(artist = artist.trim(), track = track.trim(), album = album.trim())) }, enabled = artist.isNotBlank() && track.isNotBlank()) {
                Text(stringResource(R.string.save), color = accent)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), color = Amoled.TextSecondary) } },
    )
}

@Composable
fun PlayersScreen(
    players: List<PlayerApp>,
    scrobbleOn: Boolean,
    onBack: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onControl: (String, Boolean) -> Unit,
    onForget: (String) -> Unit,
) {
    val accent = LocalAccent.current
    SubPage(stringResource(R.string.player_apps_title), onBack) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Hint(stringResource(R.string.player_apps_explain))
                if (!scrobbleOn) Hint(stringResource(R.string.player_apps_scrobble_off), warning = true)
            }
            if (players.isEmpty()) item { EmptyHint(stringResource(R.string.scrobble_players_empty)) }
            items(players, key = { it.packageName }) { p ->
                AppCard(contentPadding = PaddingValues(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.label, color = Amoled.TextPrimary, fontWeight = FontWeight.Medium)
                            Text(p.packageName, color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton({ onForget(p.packageName) }) { Icon(Icons.Filled.Delete, stringResource(R.string.scrobble_players_forget), tint = Amoled.TextMuted) }
                    }
                    Row(Modifier.padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.player_control), color = Amoled.TextSecondary, modifier = Modifier.weight(1f))
                        Switch(p.control, { onControl(p.packageName, it) }, colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Amoled.OnAccent))
                    }
                    Row(Modifier.padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.player_scrobble), color = if (scrobbleOn) Amoled.TextSecondary else Amoled.TextMuted, modifier = Modifier.weight(1f))
                        // only meaningful while scrobbling is on – greyed out otherwise
                        Switch(p.allowed && scrobbleOn, { onToggle(p.packageName, it) }, enabled = scrobbleOn,
                            colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Amoled.OnAccent))
                    }
                }
            }
        }
    }
}

/** Always visible: which apps scrobble and which the play buttons (banner, widget) may control. */
@Composable
fun PlayerAppsCard(players: List<PlayerApp>, onOpen: () -> Unit) {
    AppCard {
        SectionTitle(stringResource(R.string.player_apps_title), stringResource(R.string.player_apps_sub))
        LinkRow(
            stringResource(R.string.player_apps_open),
            stringResource(R.string.player_apps_value, players.count { it.control }, players.size),
            onOpen,
        )
    }
}

@Composable
fun InfoFieldsScreen(
    disabled: Set<InfoField>,
    onBack: () -> Unit,
    onToggle: (InfoField, Boolean) -> Unit,
    onMany: (Collection<InfoField>, Boolean) -> Unit,
) {
    val accent = LocalAccent.current
    SubPage(stringResource(R.string.info_settings), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hint(stringResource(R.string.info_settings_sub))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ onMany(InfoField.entries, true) }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.info_all_on), color = accent) }
                OutlinedButton({ onMany(InfoField.entries, false) }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.info_all_off), color = accent) }
            }
            InfoGroup.entries.forEach { g ->
                val fields = InfoField.entries.filter { it.group == g }
                val allOn = fields.none { it in disabled }
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(g.labelRes), color = accent, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Switch(allOn, { onMany(fields, it) }, colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Amoled.OnAccent))
                    }
                    fields.forEach { f ->
                        val on = f !in disabled
                        Row(Modifier.fillMaxWidth().clickable { onToggle(f, !on) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(on, { onToggle(f, it) }, colors = CheckboxDefaults.colors(checkedColor = accent, checkmarkColor = Amoled.OnAccent))
                            Text(stringResource(f.labelRes), color = Amoled.TextPrimary)
                        }
                    }
                }
            }
            Text(stringResource(R.string.info_source), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun ErrorLogScreen(text: String, onBack: () -> Unit, onShare: () -> Unit, onClear: () -> Unit) {
    val accent = LocalAccent.current
    SubPage(stringResource(R.string.errorlog_title), onBack, actions = {
        TextButton(onShare, enabled = text.isNotBlank()) { Text(stringResource(R.string.errorlog_share), color = accent) }
        TextButton(onClear, enabled = text.isNotBlank()) { Text(stringResource(R.string.errorlog_clear), color = accent) }
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Hint(stringResource(R.string.errorlog_sub))
            Spacer(Modifier.height(8.dp))
            if (text.isBlank()) EmptyHint(stringResource(R.string.errorlog_empty))
            else SelectionContainer {
                Text(text.lines().takeLast(400).joinToString("\n"), color = Amoled.TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }
    }
}


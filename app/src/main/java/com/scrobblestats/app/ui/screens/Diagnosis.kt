package com.scrobblestats.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.R
import com.scrobblestats.app.data.local.ScrobbleLogEntry
import com.scrobblestats.app.scrobble.LogReason
import com.scrobblestats.app.scrobble.LogStatus
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.Badge
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.dateFormatter
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.time.Instant
import java.time.ZoneId

/** Scrobble diagnosis: recently processed plays with status and an understandable reason. */
@Composable
fun DiagnosisScreen(items: List<ScrobbleLogEntry>, onBack: () -> Unit, onClear: () -> Unit) {
    val accent = LocalAccent.current
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    SubPage(stringResource(R.string.diag_title), onBack, actions = {
        TextButton(onClear, enabled = items.isNotEmpty()) { Text(stringResource(R.string.errorlog_clear), color = accent) }
    }) {
        val shown = items.filter { filter == null || it.status == filter }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(stringResource(R.string.diag_sub), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.padding(4.dp))
                val counts = items.groupingBy { it.status }.eachCount()
                ChipRowPublic(
                    listOf<Pair<String?, String>>(null to stringResource(R.string.diag_all, items.size)) +
                        LogStatus.entries.filter { (counts[it.name] ?: 0) > 0 }.map { it.name to statusLabel(it) + " " + counts[it.name] },
                    { it == filter }, { filter = it },
                )
            }
            if (shown.isEmpty()) item { EmptyHint(stringResource(R.string.diag_empty)) }
            items(shown, key = { it.id }) { e -> DiagRow(e) }
        }
    }
}

@Composable
private fun statusLabel(s: LogStatus): String = stringResource(
    when (s) {
        LogStatus.SENT -> R.string.diag_sent
        LogStatus.QUEUED -> R.string.diag_queued
        LogStatus.DUPLICATE -> R.string.diag_duplicate
        LogStatus.REJECTED -> R.string.diag_rejected
        LogStatus.SKIPPED -> R.string.diag_skipped
    }
)

@Composable
fun reasonText(reason: LogReason, detail: String?): String = when (reason) {
    LogReason.OK -> if (detail != null) stringResource(R.string.diag_r_ok_corrected, detail) else stringResource(R.string.diag_r_ok)
    LogReason.IN_QUEUE -> stringResource(R.string.diag_r_in_queue) + (detail?.let { " ($it)" } ?: "")
    LogReason.WAITING_NETWORK -> stringResource(R.string.diag_r_network)
    LogReason.NO_SESSION -> stringResource(R.string.diag_r_no_session)
    LogReason.DAILY_LIMIT -> stringResource(R.string.diag_r_daily_limit)
    LogReason.NOT_LONG_ENOUGH -> {
        val parts = detail?.split("/")
        if (parts?.size == 2) stringResource(R.string.diag_r_not_long_values, parts[0], parts[1]) else stringResource(R.string.diag_r_not_long)
    }
    LogReason.TRACK_TOO_SHORT -> stringResource(R.string.diag_r_too_short)
    LogReason.ALREADY_SCROBBLED -> stringResource(R.string.diag_r_already)
    LogReason.ALREADY_QUEUED -> stringResource(R.string.diag_r_already_queued)
    LogReason.SERVER_REJECTED -> stringResource(R.string.diag_r_rejected, detail ?: "?")
    LogReason.TOO_OLD -> stringResource(R.string.queue_too_old)
    LogReason.PLAYER_NOT_ALLOWED -> stringResource(R.string.diag_r_player)
    LogReason.NO_METADATA -> stringResource(R.string.diag_r_no_metadata)
}

@Composable
private fun DiagRow(e: ScrobbleLogEntry) {
    val accent = LocalAccent.current
    val status = runCatching { LogStatus.valueOf(e.status) }.getOrNull()
    val reason = runCatching { LogReason.valueOf(e.reason) }.getOrNull()
    val color = when (status) {
        LogStatus.SENT -> accent
        LogStatus.REJECTED -> MaterialTheme.colorScheme.error
        LogStatus.QUEUED -> Color(0xFFF5A524)
        else -> Amoled.TextSecondary
    }
    val time = Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault())
    AppCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(e.track, color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(e.artist, color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            if (status != null) Badge(statusLabel(status), color)
        }
        if (reason != null) Text(reasonText(reason, e.detail), color = Amoled.TextPrimary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        Text(
            time.format(dateFormatter("dMMMHm")) + (e.player.takeIf { it.isNotBlank() }?.let { " · " + it.substringAfterLast('.') } ?: ""),
            color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
        )
    }
}

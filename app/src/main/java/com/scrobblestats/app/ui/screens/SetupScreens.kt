package com.scrobblestats.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.SessionUi
import com.scrobblestats.app.SetupState
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.domain.SyncStatus
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.Equalizer
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.text.DateFormat
import java.util.Date

@Composable
fun appFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Amoled.Card, unfocusedContainerColor = Amoled.Card,
    focusedBorderColor = LocalAccent.current, unfocusedBorderColor = Amoled.Outline,
    cursorColor = LocalAccent.current, focusedLabelColor = LocalAccent.current, unfocusedLabelColor = Amoled.TextSecondary,
)

@Composable
fun SetupScreen(
    state: SetupState,
    accent: AccentScheme,
    onToggleAccent: () -> Unit,
    onLogin: (username: String, apiKey: String, apiSecret: String?, password: String?) -> Unit,
) {
    val color = LocalAccent.current
    var user by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    var secret by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var advanced by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Equalizer(Modifier.size(width = 34.dp, height = 30.dp), color)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Scrobble Stats", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Amoled.TextPrimary)
                Text("Deine Last.fm-Statistiken – lokal & privat", color = Amoled.TextSecondary)
            }
            AccentToggle(accent, onToggleAccent)
        }
        Spacer(Modifier.height(6.dp))
        AppCard {
            SectionTitle("Konto verbinden", "Benutzername und eigener Last.fm API-Key")
            OutlinedTextField(
                user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Last.fm-Benutzername") },
                leadingIcon = { Icon(Icons.Filled.Person, null) }, singleLine = true,
                shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text("API-Key (32 Zeichen)") },
                leadingIcon = { Icon(Icons.Filled.Lock, null) }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                supportingText = { Text("Kostenlos erstellen unter last.fm/api/account/create", color = Amoled.TextMuted) },
            )

            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { advanced = !advanced }) {
                Text("Optional: Last.fm Session-Login", color = Amoled.TextSecondary)
                Icon(if (advanced) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = Amoled.TextSecondary)
            }
            AnimatedVisibility(advanced) {
                Column {
                    Text(
                        "Mit API-Secret und Passwort wird per auth.getMobileSession ein Session-Key erzeugt. " +
                            "Das Passwort wird nie gespeichert; Key, Secret und Session liegen verschlüsselt im Android-Keystore.",
                        color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        secret, { secret = it.trim() }, Modifier.fillMaxWidth(), label = { Text("API-Secret") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Last.fm-Passwort") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                    )
                }
            }
            state.error?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { onLogin(user, key, secret.ifBlank { null }, password.ifBlank { null }) },
                enabled = !state.busy, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.Black),
            ) {
                if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp)
                else Text("Verbinden & synchronisieren", fontWeight = FontWeight.Bold)
            }
        }
        Text(
            "Keine Google-Dienste, kein Tracking, kein eigener Server. Alle Daten werden nur auf diesem Gerät gespeichert " +
                "und direkt über HTTPS mit ws.audioscrobbler.com synchronisiert.",
            color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun AccentToggle(accent: AccentScheme, onToggle: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        listOf(AccentScheme.NEON_BLUE to Amoled.NeonBlue, AccentScheme.LASTFM_RED to Amoled.LastFmRed).forEach { (a, c) ->
            val sel = a == accent
            Box(
                Modifier.padding(3.dp).size(if (sel) 24.dp else 18.dp)
                    .clip(CircleShape)
                    .background(c)
                    .then(if (sel) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                    .clickable(onClickLabel = "Farbschema wechseln") { if (!sel) onToggle() },
            )
        }
    }
}

// ===================================================================== settings

@Composable
fun SettingsScreen(
    username: String,
    sync: SyncStatus,
    autoSync: Boolean,
    sessionUser: String?,
    hasApiSecret: Boolean,
    session: SessionUi,
    accent: AccentScheme,
    onAccent: (AccentScheme) -> Unit,
    onAutoSync: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onResetData: () -> Unit,
    onMobileLogin: (String, String) -> Unit,
    onWebAuth: (String) -> Unit,
    onCompleteWebAuth: () -> Unit,
    onDisconnect: () -> Unit,
    onLogout: () -> Unit,
) {
    val color = LocalAccent.current
    var secret by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AppCard {
            SectionTitle("Synchronisation", "Lokale Room-Datenbank")
            InfoRow("Konto", username)
            InfoRow("Lokale Scrobbles", sync.localCount.fmt() + if (sync.remoteTotal > 0) " / ${sync.remoteTotal.fmt()}" else "")
            InfoRow("Komplette Historie", if (sync.fullHistory) "Ja" else "Wird geladen …")
            InfoRow("Letzter Sync", if (sync.lastSyncMs > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(sync.lastSyncMs)) else "–")
            if (sync.running) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { sync.progress }, Modifier.fillMaxWidth(), color = color, trackColor = Amoled.Outline)
                Text(sync.phase, color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            sync.error?.let { Text("Fehler: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Automatischer Hintergrund-Sync", color = Amoled.TextPrimary)
                    Text("Stündlich via WorkManager (ohne Google-Dienste)", color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
                }
                Switch(autoSync, onAutoSync, colors = SwitchDefaults.colors(checkedTrackColor = color, checkedThumbColor = Color.Black))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onSyncNow, Modifier.weight(1f), enabled = !sync.running, shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.Black)) { Text("Jetzt syncen") }
                OutlinedButton(onResetData, Modifier.weight(1f), enabled = !sync.running, shape = RoundedCornerShape(12.dp)) {
                    Text("Neu aufbauen", color = color)
                }
            }
        }

        AppCard {
            SectionTitle("Farbschema")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(AccentScheme.NEON_BLUE to "Neon-Blau", AccentScheme.LASTFM_RED to "Last.fm-Rot").forEach { (a, label) ->
                    val c = if (a == AccentScheme.NEON_BLUE) Amoled.NeonBlue else Amoled.LastFmRed
                    OutlinedButton(
                        { onAccent(a) }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(if (a == accent) 2.dp else 1.dp, if (a == accent) c else Amoled.Outline),
                    ) { Text(label, color = c) }
                }
            }
        }

        AppCard {
            SectionTitle("Last.fm Session", if (sessionUser != null) "Verbunden als $sessionUser" else "Optional – nicht verbunden")
            if (sessionUser != null) {
                OutlinedButton(onDisconnect, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("Session trennen", color = color) }
            } else {
                Text(
                    "Statistiken funktionieren ohne Session. Eine Session (auth.getMobileSession oder Web-Auth) benötigt das API-Secret deines Keys.",
                    color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    secret, { secret = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(if (hasApiSecret) "API-Secret (gespeichert)" else "API-Secret") },
                    visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Passwort (für Mobile-Login)") },
                    visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ onMobileLogin(secret, password); password = "" }, Modifier.weight(1f), enabled = !session.busy && password.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.Black)) {
                        Text("Mobile-Login")
                    }
                    OutlinedButton({ onWebAuth(secret) }, Modifier.weight(1f), enabled = !session.busy, shape = RoundedCornerShape(12.dp)) {
                        Text("Web-Login", color = color)
                    }
                }
                if (session.pendingToken != null) {
                    TextButton(onCompleteWebAuth, Modifier.fillMaxWidth()) { Text("Im Browser bestätigt – fortfahren", color = color) }
                }
            }
            if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = color, trackColor = Amoled.Outline)
            session.message?.let { Text(it, color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall) }
            session.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }

        AppCard {
            SectionTitle("Datenschutz")
            Text(
                "100 % serverlos und frei von Google Play Services: keine Analytics, kein Firebase. " +
                    "API-Key, Secret und Session-Key sind mit AES-256-GCM im Android-Keystore verschlüsselt. " +
                    "Netzwerkzugriff nur per HTTPS auf ws.audioscrobbler.com und die Last.fm-Bild-CDN.",
                color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = Amoled.Outline)
            Spacer(Modifier.height(12.dp))
            if (!confirmLogout) {
                OutlinedButton({ confirmLogout = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Text("Abmelden & lokale Daten löschen", color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text("Wirklich abmelden? Alle lokal gespeicherten Scrobbles werden gelöscht.", color = Amoled.TextPrimary, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ confirmLogout = false }, Modifier.weight(1f)) { Text("Abbrechen", color = Amoled.TextSecondary) }
                    Button(onLogout, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                        Text("Abmelden")
                    }
                }
            }
        }
        Text("Scrobble Stats ${com.scrobblestats.app.BuildConfig.VERSION_NAME} · Daten von Last.fm · Keine offizielle Last.fm-App", color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, color = Amoled.TextSecondary, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

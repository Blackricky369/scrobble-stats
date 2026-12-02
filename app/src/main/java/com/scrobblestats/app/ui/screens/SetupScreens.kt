package com.scrobblestats.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.BuildConfig
import com.scrobblestats.app.R
import com.scrobblestats.app.SessionUi
import com.scrobblestats.app.LoginMethod
import com.scrobblestats.app.SetupState
import com.scrobblestats.app.data.ExportFormat
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.domain.AppLanguage
import com.scrobblestats.app.domain.SyncStatus
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.Equalizer
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.pct0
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

@Suppress("DEPRECATION")
private val hidden = PasswordVisualTransformation()

@Composable
fun SetupScreen(
    state: SetupState,
    onLogin: (username: String, apiKey: String, apiSecret: String?, password: String?, method: LoginMethod) -> Unit,
    onReopenBrowser: () -> Unit = {},
    onConfirmed: () -> Unit = {},
    onCancelWeb: () -> Unit = {},
    language: AppLanguage = AppLanguage.SYSTEM,
    onLanguage: (AppLanguage) -> Unit = {},
) {
    val color = LocalAccent.current
    var user by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    var secret by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var method by rememberSaveable { mutableStateOf(LoginMethod.WEB) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Equalizer(Modifier.size(width = 34.dp, height = 30.dp), color)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Amoled.TextPrimary)
                Text(stringResource(R.string.setup_tagline), color = Amoled.TextSecondary)
            }
        }
        // first thing a new user sees: the guide below is long, so the language must be switchable here
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_language), null, tint = Amoled.TextSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sprache / Language", color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
        }
        ChoiceRow(
            listOf(AppLanguage.SYSTEM to stringResource(R.string.language_system), AppLanguage.GERMAN to "Deutsch", AppLanguage.ENGLISH to "English"),
            language, onLanguage,
        )
        Spacer(Modifier.height(2.dp))
        ApiKeyGuide()
        AppCard {
            SectionTitle(stringResource(R.string.setup_connect), stringResource(R.string.setup_connect_sub))
            OutlinedTextField(
                user, { user = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.setup_username)) },
                leadingIcon = { Icon(Icons.Filled.Person, null) }, singleLine = true,
                shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.setup_api_key)) },
                leadingIcon = { Icon(Icons.Filled.Lock, null) }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                isError = key.isNotEmpty() && key.length != 32,
                shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                supportingText = { Text(stringResource(R.string.setup_api_key_hint), color = Amoled.TextMuted) },
            )
            if (method != LoginMethod.STATS_ONLY) {
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    secret, { secret = it.trim() }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.setup_secret)) },
                    leadingIcon = { Icon(Icons.Filled.Lock, null) }, singleLine = true, visualTransformation = hidden,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = secret.isNotEmpty() && secret.length != 32,
                    shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                    supportingText = { Text(stringResource(R.string.setup_secret_hint), color = Amoled.TextMuted) },
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.setup_method), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MethodOption(LoginMethod.WEB, method, R.string.setup_method_web, R.string.setup_method_web_sub) { method = it }
                MethodOption(LoginMethod.MOBILE, method, R.string.setup_method_mobile, R.string.setup_method_mobile_sub) { method = it }
                MethodOption(LoginMethod.STATS_ONLY, method, R.string.setup_method_stats, R.string.setup_method_stats_sub) { method = it }
            }
            AnimatedVisibility(method == LoginMethod.MOBILE) {
                OutlinedTextField(
                    password, { password = it }, Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text(stringResource(R.string.setup_password)) },
                    singleLine = true, visualTransformation = hidden,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                    supportingText = { Text(stringResource(R.string.setup_password_hint), color = Amoled.TextMuted) },
                )
            }
            state.error?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))
            if (state.waitingForBrowser) {
                androidx.compose.material3.Surface(shape = RoundedCornerShape(14.dp), color = Amoled.CardRaised, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.setup_browser_wait), color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onConfirmed, Modifier.fillMaxWidth().height(48.dp), enabled = !state.busy, shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Amoled.OnAccent),
                        ) {
                            if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), color = Amoled.OnAccent, strokeWidth = 2.dp)
                            else Text(stringResource(R.string.session_browser_done), fontWeight = FontWeight.Bold)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onReopenBrowser, Modifier.weight(1f), enabled = !state.busy) { Text(stringResource(R.string.setup_browser_reopen), color = color) }
                            TextButton(onCancelWeb, Modifier.weight(1f), enabled = !state.busy) { Text(stringResource(R.string.cancel), color = Amoled.TextSecondary) }
                        }
                    }
                }
            } else {
                Button(
                    onClick = { onLogin(user, key, secret.takeIf { method != LoginMethod.STATS_ONLY }, password.takeIf { method == LoginMethod.MOBILE }, method) },
                    enabled = !state.busy, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Amoled.OnAccent),
                ) {
                    if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), color = Amoled.OnAccent, strokeWidth = 2.dp)
                    else Text(
                        stringResource(if (method == LoginMethod.WEB) R.string.setup_connect_web else R.string.setup_connect_button),
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Text(stringResource(R.string.setup_privacy), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun MethodOption(value: LoginMethod, selected: LoginMethod, title: Int, sub: Int, onSelect: (LoginMethod) -> Unit) {
    val color = LocalAccent.current
    val sel = value == selected
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(12.dp), color = if (sel) color.copy(alpha = 0.12f) else Amoled.Card,
        border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) color else Amoled.Outline),
        modifier = Modifier.fillMaxWidth().semantics { this.selected = sel }.clickable(role = Role.RadioButton) { onSelect(value) },
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.RadioButton(
                sel, null, colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = color, unselectedColor = Amoled.TextSecondary),
            )
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), color = if (sel) color else Amoled.TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(stringResource(sub), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** First start: how to get a free Last.fm API key + secret, with links straight to the form. */
@Composable
private fun ApiKeyGuide() {
    val color = LocalAccent.current
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    var open by rememberSaveable { mutableStateOf(true) }
    AppCard {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.setup_guide_title), color = Amoled.TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.setup_guide_sub), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = color)
        }
        AnimatedVisibility(open) {
            Column {
                Spacer(Modifier.height(6.dp))
                listOf(R.string.setup_guide_1, R.string.setup_guide_2, R.string.setup_guide_3, R.string.setup_guide_4, R.string.setup_guide_5).forEachIndexed { i, res ->
                    Row(Modifier.padding(top = 8.dp)) {
                        Text("${i + 1}.", color = color, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(res), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                            when (i) {
                                0 -> TextButton({ runCatching { uri.openUri(CREATE_URL) } }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                    Text("last.fm/api/account/create ↗", color = color, fontWeight = FontWeight.SemiBold)
                                }
                                3 -> TextButton({ runCatching { uri.openUri(ACCOUNTS_URL) } }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                    Text("last.fm/api/accounts ↗", color = color, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val CREATE_URL = "https://www.last.fm/api/account/create"
private const val ACCOUNTS_URL = "https://www.last.fm/api/accounts"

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
    language: AppLanguage,
    onAccent: (AccentScheme) -> Unit,
    onLanguage: (AppLanguage) -> Unit,
    onAutoSync: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onResetData: () -> Unit,
    onExport: (ExportFormat) -> Unit,
    /** (secret, password, optional new API key of the same Last.fm app) */
    onMobileLogin: (String, String, String) -> Unit,
    /** (secret, optional new API key) */
    onWebAuth: (String, String) -> Unit,
    onCompleteWebAuth: () -> Unit,
    onDisconnect: () -> Unit,
    onLogout: () -> Unit,
    /** Extra content in the sync card (interval). */
    syncExtra: @Composable ColumnScope.() -> Unit = {},
    /** Extra content in the appearance card (light mode, time ranges). */
    appearanceExtra: @Composable ColumnScope.() -> Unit = {},
    /** Cards below the sync card (scrobbling, song infos, notifications). */
    afterSync: @Composable () -> Unit = {},
    /** Cards above "privacy" (backup, storage). */
    beforePrivacy: @Composable () -> Unit = {},
) {
    val color = LocalAccent.current
    var secret by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var newKey by rememberSaveable { mutableStateOf("") }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AppCard {
            SectionTitle(stringResource(R.string.settings_sync), stringResource(R.string.settings_sync_sub))
            InfoRow(stringResource(R.string.settings_account), username)
            InfoRow(stringResource(R.string.settings_local_scrobbles), sync.localCount.fmt() + if (sync.remoteTotal > 0) " / ${sync.remoteTotal.fmt()}" else "")
            InfoRow(stringResource(R.string.settings_full_history), stringResource(if (sync.fullHistory) R.string.yes else R.string.loading_ellipsis))
            sync.syncedFromUts?.let { InfoRow(stringResource(R.string.settings_history_from), com.scrobblestats.app.ui.components.formatDate(it, "dMMMyyyy")) }
            if (!sync.fullHistory) {
                if (sync.remoteTotal > 0) InfoRow(stringResource(R.string.settings_history_progress), sync.progress.toDouble().pct0())
                Text(stringResource(R.string.settings_history_incomplete), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
            }
            InfoRow(
                stringResource(R.string.settings_last_sync),
                if (sync.lastSyncMs > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(sync.lastSyncMs)) else "–",
            )
            if (sync.running) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { sync.progress }, Modifier.fillMaxWidth(), color = color, trackColor = Amoled.Outline)
                Text(syncPhaseText(sync), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            sync.error?.let { Text(stringResource(R.string.error_prefix, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_auto_sync), color = Amoled.TextPrimary)
                    Text(stringResource(R.string.settings_auto_sync_sub), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
                }
                Switch(autoSync, onAutoSync, colors = SwitchDefaults.colors(checkedTrackColor = color, checkedThumbColor = Amoled.OnAccent))
            }
            Spacer(Modifier.height(8.dp))
            syncExtra()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onSyncNow, Modifier.weight(1f), enabled = !sync.running, shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Amoled.OnAccent)) { Text(stringResource(R.string.sync_now)) }
                OutlinedButton(onResetData, Modifier.weight(1f), enabled = !sync.running, shape = RoundedCornerShape(12.dp)) {
                    Text(stringResource(R.string.sync_rebuild), color = color)
                }
            }
        }

        AppCard {
            SectionTitle(stringResource(R.string.settings_appearance))
            Text(stringResource(R.string.settings_language), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            ChoiceRow(
                listOf(AppLanguage.SYSTEM to stringResource(R.string.language_system), AppLanguage.GERMAN to "Deutsch", AppLanguage.ENGLISH to "English"),
                language, onLanguage,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.settings_color) + " · " + stringResource(accent.labelRes),
                color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.height(10.dp))
            ColorGrid(accent, onAccent)
            appearanceExtra()
        }

        afterSync()

        AppCard {
            SectionTitle(stringResource(R.string.settings_data), stringResource(R.string.settings_data_sub))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ onExport(ExportFormat.CSV) }, Modifier.weight(1f), enabled = sync.localCount > 0, shape = RoundedCornerShape(12.dp)) {
                    Text(stringResource(R.string.export_csv), color = color)
                }
                OutlinedButton({ onExport(ExportFormat.JSON) }, Modifier.weight(1f), enabled = sync.localCount > 0, shape = RoundedCornerShape(12.dp)) {
                    Text(stringResource(R.string.export_json), color = color)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.widget_hint), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
        }

        AppCard {
            SectionTitle(stringResource(R.string.live_title), stringResource(R.string.live_sub))
            LiveModeRow()
        }

        AppCard {
            SectionTitle(
                stringResource(R.string.settings_session),
                if (sessionUser != null) stringResource(R.string.session_connected_as, sessionUser) else stringResource(R.string.session_not_connected),
            )
            if (sessionUser != null) {
                OutlinedButton(onDisconnect, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.session_disconnect), color = color) }
            } else {
                Text(stringResource(R.string.session_explain), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                SessionGuide()
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    secret, { secret = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(if (hasApiSecret) R.string.api_secret_saved else R.string.api_secret)) },
                    visualTransformation = hidden, shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    newKey, { newKey = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.session_new_key)) },
                    supportingText = { Text(stringResource(R.string.session_new_key_hint), color = Amoled.TextMuted) },
                    isError = newKey.isNotEmpty() && newKey.length != 32,
                    shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.session_password)) },
                    visualTransformation = hidden, shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Spacer(Modifier.height(8.dp))
                val keyOk = newKey.isEmpty() || newKey.length == 32
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ onMobileLogin(secret, password, newKey); password = "" }, Modifier.weight(1f), enabled = !session.busy && password.isNotEmpty() && keyOk,
                        shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Amoled.OnAccent)) {
                        Text(stringResource(R.string.session_mobile_login))
                    }
                    OutlinedButton({ onWebAuth(secret, newKey) }, Modifier.weight(1f), enabled = !session.busy && keyOk, shape = RoundedCornerShape(12.dp)) {
                        Text(stringResource(R.string.session_web_login), color = color)
                    }
                }
                if (session.pendingToken != null) {
                    TextButton(onCompleteWebAuth, Modifier.fillMaxWidth()) { Text(stringResource(R.string.session_browser_done), color = color) }
                }
            }
            if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = color, trackColor = Amoled.Outline)
            session.message?.let { Text(it, color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall) }
            session.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }

        beforePrivacy()

        AppCard {
            SectionTitle(stringResource(R.string.settings_privacy))
            Text(stringResource(R.string.settings_privacy_text), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = Amoled.Outline)
            Spacer(Modifier.height(12.dp))
            if (!confirmLogout) {
                OutlinedButton({ confirmLogout = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Text(stringResource(R.string.logout_button), color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text(stringResource(R.string.logout_confirm), color = Amoled.TextPrimary, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ confirmLogout = false }, Modifier.weight(1f)) { Text(stringResource(R.string.cancel), color = Amoled.TextSecondary) }
                    Button(onLogout, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                        Text(stringResource(R.string.logout))
                    }
                }
            }
        }
        Text(
            stringResource(R.string.about_footer, BuildConfig.VERSION_NAME), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Box(Modifier.align(Alignment.CenterHorizontally)) { DonateRow() }
        Spacer(Modifier.height(16.dp))
    }
}

/** Step-by-step: where the API secret is and how to connect the session. */
@Composable
private fun SessionGuide() {
    val color = LocalAccent.current
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    var open by rememberSaveable { mutableStateOf(false) }
    androidx.compose.material3.Surface(shape = RoundedCornerShape(14.dp), color = Amoled.CardRaised, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.guide_title), color = color, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = color)
            }
            if (open) {
                listOf(R.string.guide_1, R.string.guide_2, R.string.guide_3, R.string.guide_4, R.string.guide_5).forEachIndexed { i, res ->
                    Row(Modifier.padding(top = 8.dp)) {
                        Text("${i + 1}.", color = color, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                        Text(stringResource(res), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ runCatching { uri.openUri(ACCOUNTS_URL) } }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                        Text(stringResource(R.string.guide_open_accounts), color = color, maxLines = 1)
                    }
                    OutlinedButton({ runCatching { uri.openUri(CREATE_URL) } }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                        Text(stringResource(R.string.guide_create), color = color, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun syncPhaseText(s: SyncStatus): String = when (s.phase) {
    com.scrobblestats.app.domain.SyncPhase.CONNECTING -> stringResource(R.string.sync_connecting)
    com.scrobblestats.app.domain.SyncPhase.NEW_SCROBBLES -> stringResource(R.string.sync_new_page, s.page)
    com.scrobblestats.app.domain.SyncPhase.HISTORY -> stringResource(R.string.sync_history)
    com.scrobblestats.app.domain.SyncPhase.IDLE -> stringResource(R.string.sync_running)
}

@Composable
private fun <T> ChoiceRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val sel = value == selected
            val c = LocalAccent.current
            OutlinedButton(
                { onSelect(value) }, Modifier.weight(1f).semantics { this.selected = sel }, shape = RoundedCornerShape(12.dp),
                border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) c else Amoled.Outline),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 8.dp),
            ) { Text(label, color = if (sel) c else Amoled.TextSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
        }
    }
}

/**
 * Optional live mode. Android only lets notification listeners see media sessions; the user
 * grants that in the system settings, the app only reads track title and artist.
 */
@Composable
private fun LiveModeRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val color = LocalAccent.current
    var enabled by androidx.compose.runtime.remember { mutableStateOf(com.scrobblestats.app.widget.LiveMedia.isEnabled(context)) }
    // re-check when returning from the system settings
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) enabled = com.scrobblestats.app.widget.LiveMedia.isEnabled(context)
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    Text(stringResource(R.string.live_explain), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(if (enabled) R.string.live_on else R.string.live_off),
            color = if (enabled) color else Amoled.TextSecondary, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium,
        )
        OutlinedButton(
            onClick = {
                val intent = android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(
                        android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        com.scrobblestats.app.widget.LiveMedia.component(context).flattenToString(),
                    )
                runCatching { context.startActivity(intent) }
                    .onFailure { runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
            },
            shape = RoundedCornerShape(12.dp),
        ) { Text(stringResource(if (enabled) R.string.live_manage else R.string.live_enable), color = color) }
    }
}

/** All accent colours as tappable swatches (4 per row). */
@Composable
private fun ColorGrid(selected: AccentScheme, onSelect: (AccentScheme) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AccentScheme.entries.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { a ->
                    val sel = a == selected
                    val name = stringResource(a.labelRes)
                    val c = Color(if (Amoled.isLight) a.lightArgb else a.argb)
                    Box(
                        Modifier.size(48.dp)
                            .clip(CircleShape)
                            .then(if (sel) Modifier.border(3.dp, Amoled.TextPrimary, CircleShape) else Modifier.border(1.dp, Amoled.Outline, CircleShape))
                            .padding(if (sel) 6.dp else 4.dp)
                            .clip(CircleShape)
                            .background(c)
                            .semantics { contentDescription = name; this.selected = sel }
                            .clickable(role = Role.RadioButton) { onSelect(a) },
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).semantics(mergeDescendants = true) {}) {
        Text(label, color = Amoled.TextSecondary, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

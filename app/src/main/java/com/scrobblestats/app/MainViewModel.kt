@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package com.scrobblestats.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.scrobblestats.app.data.SyncWorker
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.domain.Credentials
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.domain.SyncStatus
import com.scrobblestats.app.domain.TagUi
import com.scrobblestats.app.domain.UserProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface AuthState {
    data object Loading : AuthState
    data object LoggedOut : AuthState
    data class LoggedIn(val creds: Credentials) : AuthState
}

data class SetupState(val busy: Boolean = false, val error: String? = null)

data class SessionUi(
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val pendingToken: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as ScrobbleStatsApp).container
    private val settings = container.settings
    private val dao = container.database.scrobbleDao()

    val auth: StateFlow<AuthState> = settings.credentials
        .map { if (it == null) AuthState.LoggedOut else AuthState.LoggedIn(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AuthState.Loading)

    val accent: StateFlow<AccentScheme> = settings.accent.stateIn(viewModelScope, SharingStarted.Eagerly, AccentScheme.NEON_BLUE)
    val sessionUser: StateFlow<String?> = settings.sessionUser.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val hasApiSecret: StateFlow<Boolean> = settings.hasApiSecret.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val autoSync: StateFlow<Boolean> = settings.autoSync.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val sync: StateFlow<SyncStatus> = container.syncEngine.status

    private val _period = MutableStateFlow(Period.D30)
    val period: StateFlow<Period> = _period.asStateFlow()

    private val _profile = MutableStateFlow<UserProfile?>(null)
    val profile: StateFlow<UserProfile?> = _profile.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _stats = MutableStateFlow<Map<Period, StatsSnapshot>>(emptyMap())
    val stats: StateFlow<Map<Period, StatsSnapshot>> = _stats.asStateFlow()

    private val _tags = MutableStateFlow<Map<Period, TagUi>>(emptyMap())
    val tags: StateFlow<Map<Period, TagUi>> = _tags.asStateFlow()
    private val tagJobs = HashMap<Period, Job>()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _setup = MutableStateFlow(SetupState())
    val setup: StateFlow<SetupState> = _setup.asStateFlow()

    private val _session = MutableStateFlow(SessionUi())
    val session: StateFlow<SessionUi> = _session.asStateFlow()

    private val _openUrl = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val openUrl: SharedFlow<String> = _openUrl

    private var sessionJob: Job? = null
    private var statsJob: Job? = null

    init {
        viewModelScope.launch {
            auth.collectLatest { state ->
                sessionJob?.cancel()
                if (state is AuthState.LoggedIn) sessionJob = launch { runSession(state.creds) }
                else { _profile.value = null; _stats.value = emptyMap(); _nowPlaying.value = null }
            }
        }
    }

    private suspend fun runSession(creds: Credentials) = kotlinx.coroutines.coroutineScope {
        container.syncEngine.refreshStatus()
        launch { loadProfile(creds) }
        launch { loadStats(_period.value, force = true) }
        launch { container.syncEngine.sync() }
        // Recalculate whenever new scrobbles arrive in the local database.
        launch {
            dao.observeCount().drop(1).debounce(2_000).distinctUntilChanged().collectLatest {
                _stats.value = emptyMap()
                _tags.value = emptyMap()
                loadStats(_period.value, force = true)
            }
        }
        // Live "now playing" polling while the app is in the foreground.
        launch {
            ProcessLifecycleOwner.get().lifecycle.currentStateFlow.collectLatest { st ->
                while (st.isAtLeast(Lifecycle.State.STARTED) && isActive) {
                    _nowPlaying.value = runCatching { container.lastFm.nowPlaying(creds.apiKey, creds.username) }
                        .getOrElse { _nowPlaying.value }
                    delay(30_000)
                }
            }
        }
    }

    private suspend fun loadProfile(creds: Credentials) {
        runCatching { container.lastFm.userInfo(creds.apiKey, creds.username) }
            .onSuccess { _profile.value = it }
            .onFailure { if (_profile.value == null) _error.value = it.message }
    }

    private suspend fun loadStats(p: Period, force: Boolean = false) {
        val creds = (auth.value as? AuthState.LoggedIn)?.creds ?: settings.currentCredentials() ?: return
        if (!force && _stats.value.containsKey(p)) return
        _loading.value = true
        try {
            val snapshot = container.stats.load(p, creds, _profile.value)
            _stats.update { it + (p to snapshot) }
            _error.value = null
            loadTags(p, snapshot, creds)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _error.value = e.message ?: "Fehler beim Laden"
        } finally {
            _loading.value = false
        }
    }

    private fun loadTags(p: Period, snapshot: StatsSnapshot, creds: Credentials) {
        if (_tags.value[p]?.cloud != null) return
        tagJobs[p]?.cancel()
        tagJobs[p] = viewModelScope.launch {
            _tags.update { it + (p to TagUi(loading = true)) }
            try {
                val cloud = container.tags.cloud(creds.apiKey, snapshot.topArtists) { done, total ->
                    _tags.update { m -> m + (p to TagUi(loading = true, done = done, total = total)) }
                }
                _tags.update { it + (p to TagUi(cloud = cloud)) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _tags.update { it + (p to TagUi(error = e.message ?: "Schlagwörter konnten nicht geladen werden")) }
            }
        }
    }

    fun selectPeriod(p: Period) {
        _period.value = p
        statsJob?.cancel()
        statsJob = viewModelScope.launch { loadStats(p) }
    }

    fun refresh() {
        val creds = (auth.value as? AuthState.LoggedIn)?.creds ?: return
        viewModelScope.launch {
            _refreshing.value = true
            launch { container.syncEngine.sync() }
            loadProfile(creds)
            _nowPlaying.value = runCatching { container.lastFm.nowPlaying(creds.apiKey, creds.username) }.getOrNull()
            _stats.value = emptyMap()
            _tags.value = emptyMap()
            loadStats(_period.value, force = true)
            _refreshing.value = false
        }
    }

    fun syncNow() = viewModelScope.launch { container.syncEngine.sync() }

    fun dismissError() { _error.value = null }

    fun setAccent(a: AccentScheme) = viewModelScope.launch { settings.setAccent(a) }

    fun toggleAccent() = setAccent(if (accent.value == AccentScheme.NEON_BLUE) AccentScheme.LASTFM_RED else AccentScheme.NEON_BLUE)

    fun setAutoSync(enabled: Boolean) = viewModelScope.launch {
        settings.setAutoSync(enabled)
        if (enabled) SyncWorker.schedule(getApplication()) else SyncWorker.cancel(getApplication())
    }

    // ------------------------------------------------------------------ setup / login

    fun login(username: String, apiKey: String, apiSecret: String?, password: String?) {
        val user = username.trim()
        val key = apiKey.trim()
        val secret = apiSecret?.trim()?.takeIf { it.isNotEmpty() }
        if (user.isEmpty() || key.length != 32) {
            _setup.value = SetupState(error = "Bitte Benutzernamen und einen 32-stelligen API-Key eingeben.")
            return
        }
        viewModelScope.launch {
            _setup.value = SetupState(busy = true)
            try {
                val profile = container.lastFm.userInfo(key, user)
                var sessionPair: Pair<String, String>? = null
                if (secret != null && !password.isNullOrEmpty()) {
                    sessionPair = container.lastFm.mobileSession(key, secret, profile.name, password)
                }
                val previous = settings.currentCredentials()
                if (previous != null && !previous.username.equals(profile.name, true)) container.syncEngine.wipe()
                settings.saveCredentials(profile.name, key, secret)
                sessionPair?.let { settings.saveSession(it.first, it.second) }
                _profile.value = profile
                if (settings.autoSync.first()) SyncWorker.schedule(getApplication())
                _setup.value = SetupState()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _setup.value = SetupState(error = e.message ?: "Anmeldung fehlgeschlagen")
            }
        }
    }

    fun logout() = viewModelScope.launch {
        SyncWorker.cancel(getApplication())
        container.syncEngine.wipe()
        container.tags.clear()
        _tags.value = emptyMap()
        settings.logout()
    }

    fun resetLocalData() = viewModelScope.launch {
        container.syncEngine.wipe()
        container.tags.clear()
        _stats.value = emptyMap()
        _tags.value = emptyMap()
        container.syncEngine.sync()
    }

    // ------------------------------------------------------------------ optional Last.fm session

    fun mobileLogin(apiSecret: String, password: String) {
        val creds = (auth.value as? AuthState.LoggedIn)?.creds ?: return
        viewModelScope.launch {
            _session.value = SessionUi(busy = true)
            try {
                val secret = apiSecret.trim().ifEmpty { settings.apiSecret() ?: "" }
                require(secret.isNotEmpty()) { "API-Secret fehlt" }
                val (name, key) = container.lastFm.mobileSession(creds.apiKey, secret, creds.username, password)
                settings.saveApiSecret(secret)
                settings.saveSession(name, key)
                _session.value = SessionUi(message = "Verbunden als $name")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _session.value = SessionUi(error = e.message ?: "Login fehlgeschlagen")
            }
        }
    }

    fun startWebAuth(apiSecret: String) {
        val creds = (auth.value as? AuthState.LoggedIn)?.creds ?: return
        viewModelScope.launch {
            _session.value = SessionUi(busy = true)
            try {
                val secret = apiSecret.trim().ifEmpty { settings.apiSecret() ?: "" }
                require(secret.isNotEmpty()) { "API-Secret fehlt" }
                settings.saveApiSecret(secret)
                val token = container.lastFm.authToken(creds.apiKey, secret)
                _session.value = SessionUi(pendingToken = token, message = "Im Browser bestätigen und danach zurückkehren.")
                _openUrl.tryEmit(container.lastFm.webAuthUrl(creds.apiKey, token))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _session.value = SessionUi(error = e.message ?: "Web-Login fehlgeschlagen")
            }
        }
    }

    /** Called on the deep-link callback (scrobblestats://auth?token=…) or manually. */
    fun completeWebAuth(token: String? = null) {
        val creds = (auth.value as? AuthState.LoggedIn)?.creds ?: return
        val t = token ?: _session.value.pendingToken ?: return
        viewModelScope.launch {
            _session.value = _session.value.copy(busy = true, error = null)
            try {
                val secret = settings.apiSecret() ?: error("API-Secret fehlt")
                val (name, key) = container.lastFm.webSession(creds.apiKey, secret, t)
                settings.saveSession(name.ifBlank { creds.username }, key)
                _session.value = SessionUi(message = "Verbunden als ${name.ifBlank { creds.username }}")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _session.value = _session.value.copy(busy = false, error = e.message)
            }
        }
    }

    fun disconnectSession() = viewModelScope.launch {
        settings.clearSession()
        _session.value = SessionUi(message = "Session getrennt")
    }
}

@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package com.scrobblestats.app

import android.app.Application
import android.app.LocaleManager
import android.net.Uri
import android.os.LocaleList
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.scrobblestats.app.data.ExportFormat
import com.scrobblestats.app.data.SyncWorker
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.domain.AppLanguage
import com.scrobblestats.app.domain.Credentials
import com.scrobblestats.app.domain.ItemDetail
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.domain.SyncStatus
import com.scrobblestats.app.domain.TagUi
import com.scrobblestats.app.domain.TimeRange
import com.scrobblestats.app.domain.UserProfile
import com.scrobblestats.app.domain.YearReview
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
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
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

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

data class DetailKey(val kind: ItemKind, val name: String, val artist: String?)
data class DetailUi(val key: DetailKey, val data: ItemDetail? = null, val error: String? = null)

data class ReviewUi(
    val years: List<Int> = emptyList(),
    val year: Int? = null,
    val data: YearReview? = null,
    val loading: Boolean = false,
)

data class FriendUi(
    val username: String,
    val compat: com.scrobblestats.app.domain.Compatibility? = null,
    val compatLoading: Boolean = false,
    val profile: UserProfile? = null,
    val period: Period = Period.D30,
    val stats: Map<Period, StatsSnapshot> = emptyMap(),
    val loading: Boolean = true,
    val error: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as ScrobbleStatsApp).container
    private val settings = container.settings
    private val dao = container.database.scrobbleDao()
    private val errors = container.errors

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

    /** Selected custom window [from, to) in unix seconds. */
    private val _custom = MutableStateFlow<Pair<Long, Long>?>(null)
    val custom: StateFlow<Pair<Long, Long>?> = _custom.asStateFlow()

    private val _profile = MutableStateFlow<UserProfile?>(null)
    val profile: StateFlow<UserProfile?> = _profile.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _stats = MutableStateFlow<Map<Period, StatsSnapshot>>(emptyMap())
    val stats: StateFlow<Map<Period, StatsSnapshot>> = _stats.asStateFlow()

    private val _tags = MutableStateFlow<Map<Period, TagUi>>(emptyMap())
    val tags: StateFlow<Map<Period, TagUi>> = _tags.asStateFlow()
    private val tagJobs = HashMap<Period, Job>()

    private val _genre = MutableStateFlow<Map<Period, com.scrobblestats.app.domain.GenreUi>>(emptyMap())
    val genre: StateFlow<Map<Period, com.scrobblestats.app.domain.GenreUi>> = _genre.asStateFlow()
    private val _genreScope = MutableStateFlow(com.scrobblestats.app.domain.AverageScope.WORLD)
    private val genreJobs = HashMap<Period, Job>()

    private val _streaks = MutableStateFlow<com.scrobblestats.app.domain.Streaks?>(null)
    val streaks: StateFlow<com.scrobblestats.app.domain.Streaks?> = _streaks.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** One-off messages for a snackbar (export finished, …). */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    private val _setup = MutableStateFlow(SetupState())
    val setup: StateFlow<SetupState> = _setup.asStateFlow()

    private val _session = MutableStateFlow(SessionUi())
    val session: StateFlow<SessionUi> = _session.asStateFlow()

    private val _openUrl = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val openUrl: SharedFlow<String> = _openUrl

    private val _detail = MutableStateFlow<DetailUi?>(null)
    val detail: StateFlow<DetailUi?> = _detail.asStateFlow()
    private var detailJob: Job? = null

    private val _review = MutableStateFlow(ReviewUi())
    val review: StateFlow<ReviewUi> = _review.asStateFlow()

    private val _friend = MutableStateFlow<FriendUi?>(null)
    val friend: StateFlow<FriendUi?> = _friend.asStateFlow()
    private var friendJob: Job? = null

    private val _language = MutableStateFlow(readLanguage())
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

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
        launch { loadStreaks() }
        SyncWorker.runNow(getApplication())
        // Recalculate whenever new scrobbles arrive in the local database.
        launch {
            dao.observeCount().drop(1).debounce(2_000).distinctUntilChanged().collectLatest {
                _stats.value = emptyMap()
                _tags.value = emptyMap()
                _genre.value = emptyMap()
                _review.update { it.copy(data = null) }
                launch { loadStreaks() }
                loadStats(_period.value, force = true)
            }
        }
        // Live "now playing" polling while the app is in the foreground.
        launch {
            ProcessLifecycleOwner.get().lifecycle.currentStateFlow.collectLatest { st ->
                while (st.isAtLeast(Lifecycle.State.STARTED) && isActive) {
                    val before = _nowPlaying.value
                    _nowPlaying.value = runCatching { container.lastFm.nowPlaying(creds.apiKey, creds.username) }
                        .getOrElse { _nowPlaying.value }
                    if (before != _nowPlaying.value) runCatching { WidgetUpdater.update(getApplication(), _nowPlaying.value, fetch = false) }
                    delay(30_000)
                }
            }
        }
    }

    private fun currentCreds(): Credentials? = (auth.value as? AuthState.LoggedIn)?.creds

    private suspend fun loadProfile(creds: Credentials) {
        runCatching { container.lastFm.userInfo(creds.apiKey, creds.username) }
            .onSuccess { _profile.value = it }
            .onFailure { if (_profile.value == null) _error.value = errors.of(it) }
    }

    fun rangeOf(p: Period): TimeRange? = if (p == Period.CUSTOM) _custom.value?.let { TimeRange(p, it.first, it.second) }
    else container.stats.rangeFor(p)

    private suspend fun loadStats(p: Period, force: Boolean = false) {
        val creds = currentCreds() ?: settings.currentCredentials() ?: return
        if (!force && _stats.value.containsKey(p)) return
        val range = rangeOf(p) ?: return
        _loading.value = true
        try {
            val snapshot = container.stats.load(range, creds, _profile.value)
            _stats.update { it + (p to snapshot) }
            _error.value = null
            loadTags(p, snapshot, creds)
            loadGenre(p, snapshot, creds)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _error.value = errors.of(e)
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
                if (e is CancellationException) throw e
                _tags.update { it + (p to TagUi(error = errors.of(e))) }
            }
        }
    }

    private suspend fun loadStreaks() {
        _streaks.value = runCatching { container.stats.streaks() }.getOrNull()
    }

    /** Own genre profile for the period plus the "average listener" reference (world or own country). */
    private fun loadGenre(p: Period, snapshot: StatsSnapshot, creds: Credentials, force: Boolean = false) {
        if (!force && _genre.value[p]?.mine != null) return
        genreJobs[p]?.cancel()
        genreJobs[p] = viewModelScope.launch {
            val scope = _genreScope.value
            val country = _profile.value?.country
            _genre.update { it + (p to (it[p] ?: com.scrobblestats.app.domain.GenreUi()).copy(loading = true, scope = scope, country = country, error = null)) }
            try {
                val mine = container.tags.genreProfile(creds.apiKey, snapshot.topArtists.map { it.name to it.plays })
                val avg = container.tags.averageProfile(creds.apiKey, if (scope == com.scrobblestats.app.domain.AverageScope.COUNTRY) country else null)
                _genre.update { it + (p to com.scrobblestats.app.domain.GenreUi(mine, avg, scope, country)) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _genre.update { it + (p to com.scrobblestats.app.domain.GenreUi(scope = scope, country = country, error = errors.of(e))) }
            }
        }
    }

    fun setGenreScope(scope: com.scrobblestats.app.domain.AverageScope) {
        if (_genreScope.value == scope) return
        _genreScope.value = scope
        val p = _period.value
        val snapshot = _stats.value[p] ?: return
        val creds = currentCreds() ?: return
        loadGenre(p, snapshot, creds, force = true)
    }

    fun selectPeriod(p: Period) {
        if (p == Period.CUSTOM && _custom.value == null) return
        _period.value = p
        statsJob?.cancel()
        statsJob = viewModelScope.launch { loadStats(p) }
    }

    /** [startUtcMillis]/[endUtcMillis] are the UTC-midnight values of a date range picker (end inclusive). */
    fun setCustomRange(startUtcMillis: Long, endUtcMillis: Long) {
        val zone = ZoneId.systemDefault()
        val startDate = Instant.ofEpochMilli(startUtcMillis).atOffset(ZoneOffset.UTC).toLocalDate()
        val endDate = Instant.ofEpochMilli(endUtcMillis).atOffset(ZoneOffset.UTC).toLocalDate()
        val from = startDate.atStartOfDay(zone).toEpochSecond()
        val to = endDate.plusDays(1).atStartOfDay(zone).toEpochSecond()
        _custom.value = from to to
        _stats.update { it - Period.CUSTOM }
        _tags.update { it - Period.CUSTOM }
        tagJobs[Period.CUSTOM]?.cancel()
        selectPeriod(Period.CUSTOM)
    }

    fun refresh() {
        val creds = currentCreds() ?: return
        viewModelScope.launch {
            _refreshing.value = true
            SyncWorker.runNow(getApplication())
            loadProfile(creds)
            _nowPlaying.value = runCatching { container.lastFm.nowPlaying(creds.apiKey, creds.username) }.getOrNull()
            _stats.value = emptyMap()
            _tags.value = emptyMap()
            _genre.value = emptyMap()
            loadStats(_period.value, force = true)
            _refreshing.value = false
        }
    }

    fun syncNow() = SyncWorker.runNow(getApplication())

    fun dismissError() { _error.value = null }

    fun setAccent(a: AccentScheme) = viewModelScope.launch { settings.setAccent(a) }

    fun setAutoSync(enabled: Boolean) = viewModelScope.launch {
        settings.setAutoSync(enabled)
        if (enabled) SyncWorker.schedule(getApplication()) else SyncWorker.cancel(getApplication())
    }

    // ------------------------------------------------------------------ language

    private fun readLanguage(): AppLanguage {
        val tags = getApplication<Application>().getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()
        return when {
            tags.startsWith("de") -> AppLanguage.GERMAN
            tags.startsWith("en") -> AppLanguage.ENGLISH
            else -> AppLanguage.SYSTEM
        }
    }

    /** Per-app language (Android 13+). The activity is recreated by the system. */
    fun setLanguage(l: AppLanguage) {
        _language.value = l
        getApplication<Application>().getSystemService(LocaleManager::class.java).applicationLocales =
            if (l == AppLanguage.SYSTEM) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(l.tag)
    }

    private fun apiLang(): String = getApplication<Application>().resources.configuration.locales[0].language

    // ------------------------------------------------------------------ detail pages

    fun openDetail(kind: ItemKind, name: String, artist: String?) {
        val creds = currentCreds() ?: return
        val key = DetailKey(kind, name, artist)
        _detail.value = DetailUi(key)
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            try {
                val range = rangeOf(_period.value) ?: container.stats.rangeFor(Period.ALL)
                val d = container.stats.detail(kind, name, artist, range, creds.apiKey, creds.username, apiLang())
                if (_detail.value?.key == key) _detail.value = DetailUi(key, d)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (_detail.value?.key == key) _detail.value = DetailUi(key, error = errors.of(e))
            }
        }
    }

    fun closeDetail() { detailJob?.cancel(); _detail.value = null }

    // ------------------------------------------------------------------ year in review

    fun openReview() = viewModelScope.launch {
        val years = container.stats.availableYears()
        _review.value = ReviewUi(years = years)
        years.firstOrNull()?.let { selectYear(it) }
    }

    fun selectYear(year: Int) {
        val creds = currentCreds() ?: return
        _review.update { it.copy(year = year, data = null, loading = true) }
        viewModelScope.launch {
            try {
                val r = container.stats.yearReview(year)
                val genres = runCatching { container.tags.cloud(creds.apiKey, r.topArtists).words.take(5).map { it.label } }.getOrDefault(emptyList())
                val review = r.copy(topArtists = r.topArtists.take(5), topGenres = genres)
                if (_review.value.year == year) _review.update { it.copy(data = review, loading = false) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _review.update { it.copy(loading = false) }
                _error.value = errors.of(e)
            }
        }
    }

    // ------------------------------------------------------------------ other users

    fun openFriend(username: String) {
        val name = username.trim().ifEmpty { return }
        _friend.value = FriendUi(name)
        loadFriend(Period.D30)
        loadCompatibility(name)
    }

    /** Taste match with another user, based on all-time top artists and genre profiles. */
    private fun loadCompatibility(name: String) {
        val creds = currentCreds() ?: return
        viewModelScope.launch {
            _friend.update { it?.copy(compatLoading = true) }
            val result = runCatching {
                val mineArtists = container.stats.load(container.stats.rangeFor(Period.ALL), creds, _profile.value).topArtists
                val theirArtists = container.lastFm.topArtists(creds.apiKey, name, "overall", 200).items
                val mine = container.tags.genreProfile(creds.apiKey, mineArtists.map { it.name to it.plays })
                val theirs = container.tags.genreProfile(creds.apiKey, theirArtists.map { it.name to it.plays })
                com.scrobblestats.app.data.StatsRepository.compatibility(mineArtists, theirArtists, mine, theirs)
            }.getOrNull()
            _friend.update { if (it?.username == name) it.copy(compat = result, compatLoading = false) else it }
        }
    }

    fun friendPeriod(p: Period) {
        if (p == Period.CUSTOM) return
        _friend.update { it?.copy(period = p) }
        if (_friend.value?.stats?.containsKey(p) != true) loadFriend(p)
    }

    private fun loadFriend(p: Period) {
        val creds = currentCreds() ?: return
        val f = _friend.value ?: return
        friendJob?.cancel()
        friendJob = viewModelScope.launch {
            _friend.update { it?.copy(loading = true, error = null) }
            try {
                val profile = f.profile ?: container.lastFm.userInfo(creds.apiKey, f.username)
                val friendCreds = Credentials(profile.name, creds.apiKey)
                val stats = container.stats.load(container.stats.rangeFor(p), friendCreds, profile, useLocal = false)
                _friend.update { it?.copy(profile = profile, stats = it.stats + (p to stats), loading = false) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _friend.update { it?.copy(loading = false, error = errors.of(e)) }
            }
        }
    }

    fun closeFriend() { friendJob?.cancel(); _friend.value = null }

    // ------------------------------------------------------------------ export

    fun export(uri: Uri, format: ExportFormat) = viewModelScope.launch {
        try {
            val n = container.exporter.export(getApplication(), uri, format)
            _messages.tryEmit(getApplication<Application>().resources.getQuantityString(R.plurals.export_done, n.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), n.fmt()))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _messages.tryEmit(getApplication<Application>().getString(R.string.export_failed, errors.of(e)))
        }
    }

    // ------------------------------------------------------------------ setup / login

    fun login(username: String, apiKey: String, apiSecret: String?, password: String?) {
        val user = username.trim()
        val key = apiKey.trim()
        val secret = apiSecret?.trim()?.takeIf { it.isNotEmpty() }
        if (user.isEmpty() || key.length != 32) {
            _setup.value = SetupState(error = getApplication<Application>().getString(R.string.setup_error_input))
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
                if (e is CancellationException) throw e
                _setup.value = SetupState(error = errors.of(e))
            }
        }
    }

    fun logout() = viewModelScope.launch {
        SyncWorker.cancel(getApplication())
        container.syncEngine.wipe()
        container.tags.clear()
        _tags.value = emptyMap()
        _custom.value = null
        _period.value = Period.D30
        settings.logout()
        runCatching { WidgetUpdater.update(getApplication(), fetch = false) }
    }

    fun resetLocalData() = viewModelScope.launch {
        container.syncEngine.wipe()
        container.tags.clear()
        _stats.value = emptyMap()
        _tags.value = emptyMap()
        SyncWorker.runNow(getApplication())
    }

    // ------------------------------------------------------------------ optional Last.fm session

    private fun str(id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)

    fun mobileLogin(apiSecret: String, password: String) {
        val creds = currentCreds() ?: return
        viewModelScope.launch {
            _session.value = SessionUi(busy = true)
            try {
                val secret = apiSecret.trim().ifEmpty { settings.apiSecret() ?: "" }
                require(secret.isNotEmpty()) { str(R.string.session_secret_missing) }
                val (name, key) = container.lastFm.mobileSession(creds.apiKey, secret, creds.username, password)
                settings.saveApiSecret(secret)
                settings.saveSession(name, key)
                _session.value = SessionUi(message = str(R.string.session_connected_as, name))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _session.value = SessionUi(error = errors.of(e))
            }
        }
    }

    fun startWebAuth(apiSecret: String) {
        val creds = currentCreds() ?: return
        viewModelScope.launch {
            _session.value = SessionUi(busy = true)
            try {
                val secret = apiSecret.trim().ifEmpty { settings.apiSecret() ?: "" }
                require(secret.isNotEmpty()) { str(R.string.session_secret_missing) }
                settings.saveApiSecret(secret)
                val token = container.lastFm.authToken(creds.apiKey, secret)
                _session.value = SessionUi(pendingToken = token, message = str(R.string.session_confirm_in_browser))
                _openUrl.tryEmit(container.lastFm.webAuthUrl(creds.apiKey, token))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _session.value = SessionUi(error = errors.of(e))
            }
        }
    }

    /** Called on the deep-link callback (scrobblestats://auth?token=…) or manually. */
    fun completeWebAuth(token: String? = null) {
        val creds = currentCreds() ?: return
        val t = token ?: _session.value.pendingToken ?: return
        viewModelScope.launch {
            _session.value = _session.value.copy(busy = true, error = null)
            try {
                val secret = settings.apiSecret() ?: error(str(R.string.session_secret_missing))
                val (name, key) = container.lastFm.webSession(creds.apiKey, secret, t)
                val shown = name.ifBlank { creds.username }
                settings.saveSession(shown, key)
                _session.value = SessionUi(message = str(R.string.session_connected_as, shown))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _session.value = _session.value.copy(busy = false, error = errors.of(e))
            }
        }
    }

    fun disconnectSession() = viewModelScope.launch {
        settings.clearSession()
        _session.value = SessionUi(message = str(R.string.session_disconnected))
    }
}

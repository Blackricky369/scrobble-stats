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
import com.scrobblestats.app.widget.LiveMedia
import com.scrobblestats.app.widget.LivePlayback
import com.scrobblestats.app.widget.MediaAction
import com.scrobblestats.app.data.local.QueuedScrobble
import com.scrobblestats.app.domain.InfoField
import com.scrobblestats.app.domain.PlayerApp
import com.scrobblestats.app.domain.SavedFriend
import com.scrobblestats.app.ui.components.NowPlayingUi
import com.scrobblestats.app.ui.screens.ScrobbleSettingsUi
import com.scrobblestats.app.ui.screens.StreaksUi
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
import kotlinx.coroutines.flow.combine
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

/** How the first login creates the Last.fm session needed for scrobbling. */
enum class LoginMethod { WEB, MOBILE, STATS_ONLY }

data class SetupState(
    val busy: Boolean = false,
    val error: String? = null,
    /** Web login started: the user confirms in the browser and comes back. */
    val waitingForBrowser: Boolean = false,
)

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

data class CompareUi(
    val a: TimeRange? = null,
    val b: TimeRange? = null,
    val result: com.scrobblestats.app.domain.PeriodComparison? = null,
    val loading: Boolean = false,
    val error: String? = null,
) {
    companion object {
        /** The same calendar window [years] earlier (Jan–Mar 2026 → Jan–Mar 2025). */
        fun shiftYears(r: TimeRange, years: Long, zone: ZoneId): TimeRange {
            val f = Instant.ofEpochSecond(r.fromUts).atZone(zone).plusYears(years).toEpochSecond()
            val t = Instant.ofEpochSecond(r.toUts).atZone(zone).plusYears(years).toEpochSecond()
            return TimeRange(Period.CUSTOM, f, t)
        }
    }
}

data class SessionsUi(
    val period: Period = Period.D30,
    val gap: Int = 30,
    val data: com.scrobblestats.app.domain.SessionStats? = null,
    val loading: Boolean = false,
)

data class GenreEvoUi(
    val period: Period = Period.M12,
    val data: com.scrobblestats.app.domain.GenreEvolution? = null,
    val loading: Boolean = false,
    val disabled: Boolean = false,
    val error: String? = null,
    val done: Int = 0,
    val total: Int = 0,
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
    /** The comparison ran, but one side has (almost) no scrobbles. */
    val compatTooFew: Boolean = false,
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

    private suspend fun runSession(creds: Credentials) = kotlinx.coroutines.coroutineScope {
        container.syncEngine.refreshStatus()
        launch { loadProfile(creds) }
        launch { loadStats(_period.value, force = true) }
        launch { loadStreaks() }
        launch { refreshRecent() }
        launch { watchNowPlaying(creds) }
        launch { watchVisiblePeriods() }
        SyncWorker.runNow(getApplication())
        // Recalculate whenever new scrobbles arrive in the local database.
        launch {
            dao.observeCount().drop(1).debounce(2_000).distinctUntilChanged().collectLatest {
                _stats.value = emptyMap()
                _tags.value = emptyMap()
                _genre.value = emptyMap()
                _review.update { it.copy(data = null) }
                launch { loadStreaks() }
                launch { refreshRecent() }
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
            if (!settings.genreData.first()) return@launch // genre data from Last.fm switched off: no artist tags are loaded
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
            if (!settings.genreData.first()) return@launch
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
        if (enabled) SyncWorker.schedule(getApplication(), settings.syncIntervalHours.first(), replace = true) else SyncWorker.cancel(getApplication())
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
        (if (kind == ItemKind.ARTIST) name else artist)?.let { loadArtistGenres(it) }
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
                val genres = if (!settings.genreData.first()) emptyList()
                else runCatching { container.tags.cloud(creds.apiKey, r.topArtists).words.take(5).map { it.label } }.getOrDefault(emptyList())
                val review = r.copy(topArtists = r.topArtists.take(5), topGenres = genres)
                if (_review.value.year == year) _review.update { it.copy(data = review, loading = false) }
                // 1.5 extras (climbers, rediscoveries, genres per quarter, listening time) arrive a moment later
                val extras = runCatching { container.insights.yearExtras(year, creds.apiKey, settings.genreData.first()) }
                    .onFailure { if (it is CancellationException) throw it; ErrorLog.log("review", "extras failed", it) }.getOrNull()
                if (extras != null && _review.value.year == year) _review.update { it.copy(data = it.data?.copy(extras = extras)) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _review.update { it.copy(loading = false) }
                _error.value = errors.of(e)
            }
        }
    }

    // ------------------------------------------------------------------ other users

    fun openFriend(username: String) {
        if (!friendsEnabled.value) return
        val name = username.trim().ifEmpty { return }
        viewModelScope.launch { settings.rememberFriend(name) }
        _friend.value = FriendUi(name)
        loadFriend(Period.D30)
        loadCompatibility(name)
    }

    /** Taste match with another user, based on all-time top artists and genre profiles. */
    private fun loadCompatibility(name: String) {
        val creds = currentCreds() ?: return
        viewModelScope.launch {
            if (!settings.genreData.first()) return@launch // needs the genre profiles
            _friend.update { it?.copy(compatLoading = true) }
            val result = runCatching {
                val theirArtists = container.lastFm.topArtists(creds.apiKey, name, "overall", 200).items
                if (theirArtists.sumOf { it.plays } < com.scrobblestats.app.data.StatsRepository.COMPAT_MIN_PLAYS) return@runCatching null
                val mineArtists = container.stats.load(container.stats.rangeFor(Period.ALL), creds, _profile.value).topArtists
                val mine = container.tags.genreProfile(creds.apiKey, mineArtists.map { it.name to it.plays })
                val theirs = container.tags.genreProfile(creds.apiKey, theirArtists.map { it.name to it.plays })
                com.scrobblestats.app.data.StatsRepository.compatibility(mineArtists, theirArtists, mine, theirs)
            }
            val c = result.getOrNull()
            _friend.update {
                if (it?.username == name) it.copy(compat = c, compatTooFew = result.isSuccess && c == null, compatLoading = false) else it
            }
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

    /** Web login of the first setup – kept until the browser confirmation comes back. */
    private data class PendingSetup(val profile: UserProfile, val apiKey: String, val secret: String, val token: String)
    private var pendingSetup: PendingSetup? = null

    fun login(username: String, apiKey: String, apiSecret: String?, password: String?, method: LoginMethod = LoginMethod.STATS_ONLY) {
        val user = username.trim()
        val key = apiKey.trim()
        val secret = apiSecret?.trim()?.takeIf { it.isNotEmpty() }
        if (user.isEmpty() || key.length != 32) {
            _setup.value = SetupState(error = str(R.string.setup_error_input))
            return
        }
        if (method != LoginMethod.STATS_ONLY && secret?.length != 32) {
            _setup.value = SetupState(error = str(R.string.setup_error_secret))
            return
        }
        if (method == LoginMethod.MOBILE && password.isNullOrEmpty()) {
            _setup.value = SetupState(error = str(R.string.setup_error_password))
            return
        }
        viewModelScope.launch {
            _setup.value = SetupState(busy = true)
            pendingSetup = null
            try {
                val profile = container.lastFm.userInfo(key, user)
                when (method) {
                    LoginMethod.STATS_ONLY -> finishLogin(profile, key, secret, null)
                    LoginMethod.MOBILE -> finishLogin(profile, key, secret, container.lastFm.mobileSession(key, secret!!, profile.name, password!!))
                    LoginMethod.WEB -> {
                        val token = container.lastFm.authToken(key, secret!!) // fails here if key and secret don't belong together
                        pendingSetup = PendingSetup(profile, key, secret, token)
                        _setup.value = SetupState(waitingForBrowser = true)
                        _openUrl.tryEmit(container.lastFm.webAuthUrl(key, token))
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _setup.value = SetupState(error = errors.of(e))
            }
        }
    }

    /** Opens the Last.fm confirmation page of a started web login again. */
    fun reopenSetupBrowser() {
        val p = pendingSetup ?: return
        _openUrl.tryEmit(container.lastFm.webAuthUrl(p.apiKey, p.token))
    }

    fun cancelSetupWeb() {
        pendingSetup = null
        _setup.value = SetupState()
    }

    /** [silent]: called on returning to the app – a not yet confirmed token is no error then. */
    private fun completeSetupWeb(token: String?, silent: Boolean) {
        val p = pendingSetup ?: return
        if (_setup.value.busy) return
        viewModelScope.launch {
            _setup.value = SetupState(busy = true, waitingForBrowser = true)
            try {
                val (name, sk) = container.lastFm.webSession(p.apiKey, p.secret, token ?: p.token)
                pendingSetup = null
                finishLogin(p.profile, p.apiKey, p.secret, name.ifBlank { p.profile.name } to sk)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val notYet = e is com.scrobblestats.app.data.remote.LastFmException && e.code == 14
                _setup.value = SetupState(waitingForBrowser = true, error = if (silent && notYet) null else errors.of(e))
            }
        }
    }

    private suspend fun finishLogin(profile: UserProfile, key: String, secret: String?, session: Pair<String, String>?) {
        val previous = settings.currentCredentials()
        if (previous != null && !previous.username.equals(profile.name, true)) container.syncEngine.wipe()
        settings.saveCredentials(profile.name, key, secret)
        if (session != null) {
            settings.saveSession(session.first, session.second)
            // Scrobbling stays off until the user switches it on in the settings (1.5).
            com.scrobblestats.app.widget.LiveMedia.ensureBound(getApplication())
        }
        _profile.value = profile
        if (settings.autoSync.first()) SyncWorker.schedule(getApplication(), settings.syncIntervalHours.first())
        _setup.value = SetupState()
    }

    /** Back from the browser: finish a web login automatically if it was confirmed. */
    fun onAppResumed() {
        if (pendingSetup != null) completeSetupWeb(null, silent = true)
        else if (_session.value.pendingToken != null && !_session.value.busy) completeWebAuth(null, silent = true)
    }

    fun logout() = viewModelScope.launch {
        SyncWorker.cancel(getApplication())
        container.syncEngine.wipe()
        container.tags.clear()
        container.scrobbles.clear()
        container.trackInfo.clear()
        settings.setScrobbleEnabled(false)
        _tags.value = emptyMap()
        _recent.value = com.scrobblestats.app.ui.screens.RecentUi()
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

    /** A key typed in the session card (a new Last.fm app whose secret the user has), else the current one. */
    private fun keyFor(newKey: String, creds: Credentials) = newKey.trim().takeIf { it.length == 32 } ?: creds.apiKey

    fun mobileLogin(apiSecret: String, password: String, newKey: String = "") {
        val creds = currentCreds() ?: return
        viewModelScope.launch {
            _session.value = SessionUi(busy = true)
            try {
                val secret = apiSecret.trim().ifEmpty { settings.apiSecret() ?: "" }
                require(secret.isNotEmpty()) { str(R.string.session_secret_missing) }
                val apiKey = keyFor(newKey, creds)
                val (name, key) = container.lastFm.mobileSession(apiKey, secret, creds.username, password)
                // same username → the local history is kept when the key changes
                if (apiKey != creds.apiKey) settings.saveCredentials(creds.username, apiKey, secret)
                settings.saveApiSecret(secret)
                settings.saveSession(name, key)
                com.scrobblestats.app.widget.LiveMedia.ensureBound(getApplication())
                _session.value = SessionUi(message = str(R.string.session_connected_as, name))
                com.scrobblestats.app.scrobble.ScrobbleWorker.enqueue(getApplication(), delaySec = 5) // waiting scrobbles can go now
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _session.value = SessionUi(error = errors.of(e))
            }
        }
    }

    fun startWebAuth(apiSecret: String, newKey: String = "") {
        val creds = currentCreds() ?: return
        viewModelScope.launch {
            _session.value = SessionUi(busy = true)
            try {
                val secret = apiSecret.trim().ifEmpty { settings.apiSecret() ?: "" }
                require(secret.isNotEmpty()) { str(R.string.session_secret_missing) }
                val apiKey = keyFor(newKey, creds)
                val token = container.lastFm.authToken(apiKey, secret) // fails right here if key and secret don't match
                if (apiKey != creds.apiKey) settings.saveCredentials(creds.username, apiKey, secret)
                settings.saveApiSecret(secret)
                _session.value = SessionUi(pendingToken = token, message = str(R.string.session_confirm_in_browser))
                _openUrl.tryEmit(container.lastFm.webAuthUrl(apiKey, token))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _session.value = SessionUi(error = errors.of(e))
            }
        }
    }

    /** Called on the deep-link callback (scrobblestats://auth?token=…), manually or on returning to the app ([silent]). */
    fun completeWebAuth(token: String? = null, silent: Boolean = false) {
        if (pendingSetup != null) { completeSetupWeb(token, silent); return }
        val t = token ?: _session.value.pendingToken ?: return
        viewModelScope.launch {
            _session.value = _session.value.copy(busy = true, error = null)
            try {
                val creds = settings.currentCredentials() ?: return@launch // may carry a key changed in startWebAuth
                val secret = settings.apiSecret() ?: error(str(R.string.session_secret_missing))
                val (name, key) = container.lastFm.webSession(creds.apiKey, secret, t)
                val shown = name.ifBlank { creds.username }
                settings.saveSession(shown, key)
                com.scrobblestats.app.widget.LiveMedia.ensureBound(getApplication())
                _session.value = SessionUi(message = str(R.string.session_connected_as, shown))
                com.scrobblestats.app.scrobble.ScrobbleWorker.enqueue(getApplication(), delaySec = 5)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val notYet = e is com.scrobblestats.app.data.remote.LastFmException && e.code == 14
                _session.value = _session.value.copy(busy = false, error = if (silent && notYet) null else errors.of(e))
            }
        }
    }

    fun disconnectSession() = viewModelScope.launch {
        settings.clearSession()
        _session.value = SessionUi(message = str(R.string.session_disconnected))
    }

    // ================================================================== 1.4

    val lightMode: StateFlow<Boolean> = settings.lightMode.stateIn(viewModelScope, SharingStarted.Eagerly,
        app.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).getBoolean("light_mode", false))
    val visiblePeriods: StateFlow<Set<Period>> = settings.visiblePeriods.stateIn(viewModelScope, SharingStarted.Eagerly, Period.entries.toSet())
    val syncInterval: StateFlow<Int> = settings.syncIntervalHours.stateIn(viewModelScope, SharingStarted.Eagerly, 1)
    val disabledInfo: StateFlow<Set<InfoField>> = settings.disabledInfo.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val streakReminder: StateFlow<Boolean> = settings.streakReminder.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val deezerImages: StateFlow<Boolean> = settings.deezerImages.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setDeezerImages(on: Boolean) = viewModelScope.launch { settings.setDeezerImages(on); artSourceChanged(on) }
    val artSources: StateFlow<com.scrobblestats.app.data.ArtSources> = settings.artSources
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.scrobblestats.app.data.ArtSources(true, false, false))
    fun setItunesCovers(on: Boolean) = viewModelScope.launch { settings.setItunesCovers(on); artSourceChanged(on) }
    fun setMusicBrainzCovers(on: Boolean) = viewModelScope.launch { settings.setMusicBrainzCovers(on); artSourceChanged(on) }
    /** On: look up again what had no picture so far. Off: pictures of that source disappear at once. */
    private suspend fun artSourceChanged(on: Boolean) {
        if (on) container.artwork.forgetMisses() else container.artwork.clearMemory()
    }

    // ------------------------------------------------------------------ 1.5: optional features

    val lockScreen: StateFlow<Boolean> = settings.lockScreen.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setLockScreen(on: Boolean) = viewModelScope.launch {
        settings.setLockScreen(on)
        com.scrobblestats.app.widget.NowPlayingNotifier.update(getApplication())
    }
    val hiddenCards: StateFlow<Set<com.scrobblestats.app.data.DashCard>> = settings.hiddenCards.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    fun setCardVisible(card: com.scrobblestats.app.data.DashCard, visible: Boolean) = viewModelScope.launch { settings.setCardVisible(card, visible) }
    val onThisDayEnabled: StateFlow<Boolean> = settings.onThisDay.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setOnThisDay(on: Boolean) = viewModelScope.launch {
        settings.setOnThisDay(on)
        if (on) refreshRecent() else _recent.update { it.copy(onThisDay = emptyList()) }
    }
    val genreData: StateFlow<Boolean> = settings.genreData.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setGenreData(on: Boolean) = viewModelScope.launch {
        settings.setGenreData(on)
        tagJobs.values.forEach { it.cancel() }; genreJobs.values.forEach { it.cancel() }
        _tags.value = emptyMap(); _genre.value = emptyMap()
        if (on) {
            val p = _period.value
            val creds = currentCreds()
            val snap = _stats.value[p]
            if (creds != null && snap != null) { loadTags(p, snap, creds); loadGenre(p, snap, creds) }
        }
    }
    val friendsEnabled: StateFlow<Boolean> = settings.friendsEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setFriendsEnabled(on: Boolean) = viewModelScope.launch { settings.setFriendsEnabled(on); if (!on) closeFriend() }
    val weeklyReport: StateFlow<Boolean> = settings.weeklyReport.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val friends: StateFlow<List<SavedFriend>> = settings.friends.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val queue: StateFlow<List<QueuedScrobble>> = container.scrobbles.queue.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val livePlayback: StateFlow<LivePlayback?> = LiveMedia.playback

    private val players: kotlinx.coroutines.flow.Flow<List<PlayerApp>> =
        combine(settings.seenPlayers, settings.allowedPlayers, settings.controlBlocked) { seen, allowed, blocked ->
            (seen + allowed + blocked).filter { it != app.packageName }.map { pkg -> PlayerApp(pkg, appLabel(pkg), pkg in allowed, pkg !in blocked) }
                .sortedWith(compareByDescending<PlayerApp> { it.allowed }.thenBy { it.label.lowercase() })
        }

    val scrobbleUi: StateFlow<ScrobbleSettingsUi> = combine(
        combine(settings.scrobbleEnabled, settings.autoCorrect, settings.sessionUser) { e, c, s -> Triple(e, c, s != null) },
        players, container.scrobbles.pendingCount, container.scrobbles.status,
    ) { (enabled, correct, session), list, pending, status ->
        ScrobbleSettingsUi(enabled, correct, session, list, pending, status)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ScrobbleSettingsUi())

    private fun appLabel(pkg: String): String = runCatching {
        val pm = getApplication<Application>().packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    // ------------------------------------------------------------------ appearance & sync settings

    fun setLightMode(light: Boolean) = viewModelScope.launch {
        settings.setLightMode(light)
        runCatching { WidgetUpdater.update(getApplication(), fetch = false) }
    }

    fun togglePeriod(p: Period) = viewModelScope.launch {
        val cur = visiblePeriods.value
        val next = if (p in cur) cur - p else cur + p
        if (next.isNotEmpty()) settings.setVisiblePeriods(next)
    }

    /** Keeps the selected period among the visible ones. */
    private suspend fun watchVisiblePeriods() {
        settings.visiblePeriods.collect { visible ->
            val cur = _period.value
            if (cur !in visible) {
                val first = Period.entries.firstOrNull { it in visible && (it != Period.CUSTOM || _custom.value != null) }
                if (first != null) selectPeriod(first)
            }
        }
    }

    fun setSyncInterval(hours: Int) = viewModelScope.launch {
        settings.setSyncInterval(hours)
        if (settings.autoSync.first()) SyncWorker.schedule(getApplication(), hours, replace = true)
    }

    // ------------------------------------------------------------------ scrobbling

    fun setScrobbleEnabled(on: Boolean) = viewModelScope.launch {
        settings.setScrobbleEnabled(on)
        if (on) com.scrobblestats.app.scrobble.ScrobbleWorker.enqueue(getApplication(), delaySec = 5)
    }

    fun setAutoCorrect(on: Boolean) = viewModelScope.launch { settings.setAutoCorrect(on) }
    fun setPlayerAllowed(pkg: String, allowed: Boolean) = viewModelScope.launch { settings.setPlayerAllowed(pkg, allowed) }
    fun forgetPlayer(pkg: String) = viewModelScope.launch { settings.forgetPlayer(pkg) }
    fun setControlAllowed(pkg: String, allowed: Boolean) = viewModelScope.launch { settings.setControlAllowed(pkg, allowed) }
    /** Sends right away (no WorkManager delay) and says what happened. */
    fun sendQueueNow() = viewModelScope.launch {
        val outcome = container.scrobbles.submitPending()
        val st = container.scrobbles.status.value
        _messages.tryEmit(
            when (outcome) {
                com.scrobblestats.app.scrobble.SubmitOutcome.DONE -> str(R.string.queue_sent_result, st.lastAccepted)
                com.scrobblestats.app.scrobble.SubmitOutcome.NO_SESSION -> str(R.string.queue_no_session)
                com.scrobblestats.app.scrobble.SubmitOutcome.RETRY -> str(R.string.queue_failed, st.lastError ?: "?")
            }
        )
        if (outcome == com.scrobblestats.app.scrobble.SubmitOutcome.RETRY) com.scrobblestats.app.scrobble.ScrobbleWorker.enqueue(getApplication())
    }
    fun saveQueued(item: QueuedScrobble) = viewModelScope.launch { container.scrobbles.update(item) }
    fun deleteQueued(ids: List<Long>) = viewModelScope.launch { container.scrobbles.delete(ids) }

    // ------------------------------------------------------------------ now playing: controls, ♥, song infos

    private val _npUi = MutableStateFlow(NowPlayingUi())
    val npUi: StateFlow<NowPlayingUi> = combine(_npUi, livePlayback, disabledInfo, sessionUser) { ui, live, disabled, session ->
        ui.copy(live = live, enabled = InfoField.entries.toSet() - disabled, canLove = session != null)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, NowPlayingUi())

    /** The track shown in the banner: this device (live mode) first, else Last.fm's "now playing". */
    val shownNowPlaying: StateFlow<NowPlaying?> = combine(LiveMedia.current, _nowPlaying) { live, api ->
        when {
            live == null -> api
            api != null && api.track.equals(live.track, true) && api.artist.equals(live.artist, true) -> live.copy(imageUrl = live.imageUrl ?: api.imageUrl, album = live.album ?: api.album)
            else -> live
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var infoJob: Job? = null

    private suspend fun watchNowPlaying(creds: Credentials) {
        combine(shownNowPlaying.map { it?.let { n -> n.artist to n.track } }.distinctUntilChanged(), disabledInfo) { a, b -> a to b }
            .collectLatest { (key, disabled) ->
                if (key == null) { _npUi.update { it.copy(info = null, loved = null) }; return@collectLatest }
                val (artist, track) = key
                val infoKey = com.scrobblestats.app.data.TrackInfoRepository.keyOf(artist, track)
                if (_npUi.value.info?.key != infoKey) _npUi.update { it.copy(info = null, loved = null) }
                if (_npUi.value.expanded) loadTrackInfo(creds, artist, track, InfoField.entries.toSet() - disabled)
                val loved = container.trackInfo.loved(creds.apiKey, artist, track, creds.username)
                _npUi.update { if (it.info == null || it.info.key == infoKey) it.copy(loved = loved) else it }
            }
    }

    private fun loadTrackInfo(creds: Credentials, artist: String, track: String, enabled: Set<InfoField>) {
        infoJob?.cancel()
        infoJob = viewModelScope.launch {
            runCatching {
                container.trackInfo.load(artist, track, enabled, creds.apiKey, creds.username) { ui -> _npUi.update { it.copy(info = ui) } }
            }.onFailure { if (it is CancellationException) throw it; ErrorLog.log("info", "load failed", it) }
        }
    }

    fun toggleTrackInfo() {
        val expanded = !_npUi.value.expanded
        _npUi.update { it.copy(expanded = expanded) }
        val np = shownNowPlaying.value ?: return
        val creds = currentCreds() ?: return
        if (expanded && _npUi.value.info?.loading != true) loadTrackInfo(creds, np.artist, np.track, InfoField.entries.toSet() - disabledInfo.value)
    }

    fun control(action: MediaAction) = viewModelScope.launch { LiveMedia.control(getApplication(), action) }

    fun toggleLove() {
        val np = shownNowPlaying.value ?: return
        if (sessionUser.value == null) { _messages.tryEmit(str(R.string.love_needs_session)); return }
        val target = _npUi.value.loved != true
        _npUi.update { it.copy(loved = target) }
        viewModelScope.launch {
            try {
                container.scrobbles.love(np.artist, np.track, target)
                container.trackInfo.setLovedCached(np.artist, np.track, target)
                _messages.tryEmit(str(if (target) R.string.loved_done else R.string.unloved_done))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _npUi.update { it.copy(loved = !target) }
                _messages.tryEmit(str(R.string.love_failed, errors.of(e)))
            }
        }
    }

    fun setInfoField(f: InfoField, on: Boolean) = viewModelScope.launch { settings.setInfoField(f, on) }
    fun setInfoFields(fields: Collection<InfoField>, on: Boolean) = viewModelScope.launch { settings.setInfoFields(fields, on) }

    // ------------------------------------------------------------------ recently played, search, on this day

    private val _recent = MutableStateFlow(com.scrobblestats.app.ui.screens.RecentUi())
    val recent: StateFlow<com.scrobblestats.app.ui.screens.RecentUi> = combine(_recent, queue) { r, q ->
        r.copy(queued = q.filter { it.status == QueuedScrobble.STATUS_PENDING })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, com.scrobblestats.app.ui.screens.RecentUi())
    private var searchJob: Job? = null

    private suspend fun refreshRecent() {
        val count = maxOf(RECENT_PAGE, _recent.value.items.size)
        val items = container.stats.recent(count, 0)
        val otd = if (!settings.onThisDay.first()) emptyList() else runCatching { container.stats.onThisDay() }.getOrDefault(emptyList())
        _recent.update { it.copy(items = items, hasMore = items.size >= count, loading = false, onThisDay = otd) }
    }

    fun loadMoreRecent() {
        if (_recent.value.loading) return
        _recent.update { it.copy(loading = true) }
        viewModelScope.launch {
            val more = container.stats.recent(RECENT_PAGE, _recent.value.items.size)
            _recent.update { it.copy(items = it.items + more, hasMore = more.size >= RECENT_PAGE, loading = false) }
        }
    }

    // ------------------------------------------------------------------ 1.5: history filter

    private var filterJob: Job? = null

    fun setHistoryFilter(f: com.scrobblestats.app.ui.screens.HistoryFilter) {
        _recent.update { it.copy(filter = f, filtered = emptyList(), grouped = emptyList(), filteredCount = 0, filteredHasMore = false) }
        loadFiltered(reset = true)
    }

    /** [startUtcMillis]/[endUtcMillis] from the date range picker (end inclusive). */
    fun setHistoryDates(startUtcMillis: Long, endUtcMillis: Long) {
        val zone = ZoneId.systemDefault()
        val s = Instant.ofEpochMilli(startUtcMillis).atOffset(ZoneOffset.UTC).toLocalDate()
        val e = Instant.ofEpochMilli(endUtcMillis).atOffset(ZoneOffset.UTC).toLocalDate()
        setHistoryFilter(_recent.value.filter.copy(from = s.atStartOfDay(zone).toEpochSecond(), to = e.plusDays(1).atStartOfDay(zone).toEpochSecond()))
    }

    fun loadMoreFiltered() = loadFiltered(reset = false)

    private fun loadFiltered(reset: Boolean) {
        val ui = _recent.value
        val f = ui.filter
        if (!f.active) return
        val q = ui.query
        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            _recent.update { it.copy(filteredLoading = true) }
            if (reset) delay(150)
            val offset = if (reset) 0 else if (f.byCount) ui.grouped.size else ui.filtered.size
            val count = container.stats.historyCount(f, q)
            if (f.byCount) {
                val more = container.stats.historyByCount(f, q, RECENT_PAGE, offset)
                _recent.update { if (it.filter != f) it else it.copy(grouped = (if (reset) emptyList() else it.grouped) + more, filteredCount = count, filteredHasMore = more.size >= RECENT_PAGE, filteredLoading = false) }
            } else {
                val more = container.stats.history(f, q, RECENT_PAGE, offset)
                _recent.update { if (it.filter != f) it else it.copy(filtered = (if (reset) emptyList() else it.filtered) + more, filteredCount = count, filteredHasMore = more.size >= RECENT_PAGE, filteredLoading = false) }
            }
        }
    }

    fun search(query: String) {
        _recent.update { it.copy(query = query, results = if (query.trim() == it.results?.query) it.results else null) }
        if (_recent.value.filter.active) { loadFiltered(reset = true); return } // the text narrows the filtered history
        searchJob?.cancel()
        val q = query.trim()
        if (q.length < 2) return
        searchJob = viewModelScope.launch {
            delay(250)
            val (artists, albums, tracks) = container.stats.search(q)
            _recent.update { if (it.query.trim() == q) it.copy(results = com.scrobblestats.app.ui.screens.SearchResults(q, artists, albums, tracks)) else it }
        }
    }

    // ------------------------------------------------------------------ streaks page & notifications

    private val _streakPage = MutableStateFlow(StreaksUi())
    val streakPage: StateFlow<StreaksUi> = _streakPage.asStateFlow()

    fun openStreaks() {
        _streakPage.value = StreaksUi(loading = true)
        viewModelScope.launch {
            val d = runCatching { container.stats.streakDetails() }.onFailure { ErrorLog.log("streaks", "failed", it) }.getOrNull()
            _streakPage.value = StreaksUi(d, loading = false)
        }
    }

    fun setStreakReminder(on: Boolean) = viewModelScope.launch {
        settings.setStreakReminder(on)
        com.scrobblestats.app.data.Reports.setReminder(getApplication(), on)
    }

    /** Shows the evening reminder / weekly report right now – to check that notifications arrive. */
    fun testReport(weekly: Boolean) {
        com.scrobblestats.app.data.Reports.runNow(getApplication(), if (weekly) com.scrobblestats.app.data.Reports.ACTION_WEEKLY else com.scrobblestats.app.data.Reports.ACTION_REMINDER, test = true)
        _messages.tryEmit(str(R.string.notif_test_sent))
    }

    fun setWeeklyReport(on: Boolean) = viewModelScope.launch {
        settings.setWeeklyReport(on)
        com.scrobblestats.app.data.Reports.setWeekly(getApplication(), on)
    }

    // ------------------------------------------------------------------ friends list

    fun pinFriend(name: String, pinned: Boolean) = viewModelScope.launch { settings.pinFriend(name, pinned) }
    fun removeFriend(name: String) = viewModelScope.launch { settings.removeFriend(name) }

    // ------------------------------------------------------------------ backup, storage, error log

    fun exportSettings(uri: Uri) = viewModelScope.launch {
        try {
            val json = settings.exportSettings().toString()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray()) } ?: error("No output")
            }
            _messages.tryEmit(str(R.string.backup_done))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _messages.tryEmit(str(R.string.backup_failed, errors.of(e)))
        }
    }

    fun importSettings(uri: Uri) = viewModelScope.launch {
        try {
            val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes().take(512 * 1024).toByteArray().decodeToString() } ?: error("No input")
            }
            val n = settings.importSettings(kotlinx.serialization.json.Json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject)
            // apply side effects of restored settings
            val ctx = getApplication<Application>()
            if (settings.autoSync.first()) SyncWorker.schedule(ctx, settings.syncIntervalHours.first(), replace = true) else SyncWorker.cancel(ctx)
            com.scrobblestats.app.data.Reports.setReminder(ctx, settings.streakReminder.first())
            com.scrobblestats.app.data.Reports.setWeekly(ctx, settings.weeklyReport.first())
            runCatching { WidgetUpdater.update(ctx, fetch = false) }
            _messages.tryEmit(str(R.string.backup_restored, n))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _messages.tryEmit(str(R.string.backup_failed, errors.of(e)))
        }
    }

    private val _storage = MutableStateFlow<com.scrobblestats.app.data.StorageInfo?>(null)
    val storage: StateFlow<com.scrobblestats.app.data.StorageInfo?> = _storage.asStateFlow()

    fun loadStorage() = viewModelScope.launch { _storage.value = runCatching { container.storage.info() }.getOrNull() }

    fun clearCache() = viewModelScope.launch {
        container.storage.clearCaches()
        _tags.value = emptyMap(); _genre.value = emptyMap()
        _npUi.update { it.copy(info = null) }
        _messages.tryEmit(str(R.string.storage_cleared))
        loadStorage()
    }

    private val _errorLog = MutableStateFlow("")
    val errorLog: StateFlow<String> = _errorLog.asStateFlow()
    fun loadErrorLog() = viewModelScope.launch { _errorLog.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ErrorLog.read() } }
    fun clearErrorLog() = viewModelScope.launch { ErrorLog.clear(); _errorLog.value = ""; loadStorage() }

    // ================================================================== 1.5: analyses

    private val _compare = MutableStateFlow(CompareUi())
    val compare: StateFlow<CompareUi> = _compare.asStateFlow()
    private var compareJob: Job? = null

    /** Opens the comparison with "this period vs. the same period one year earlier" as a start. */
    fun openCompare() {
        if (_compare.value.a == null) {
            val b = rangeOf(_period.value)?.takeIf { _period.value != Period.ALL } ?: container.stats.rangeFor(Period.D30)
            setCompareRanges(CompareUi.shiftYears(b, -1, ZoneId.systemDefault()), b)
        } else if (_compare.value.result == null) runCompare()
    }

    fun setCompareRanges(a: TimeRange, b: TimeRange) {
        _compare.value = CompareUi(a = a, b = b)
        runCompare()
    }

    private fun runCompare() {
        val creds = currentCreds() ?: return
        val (a, b) = _compare.value.a to _compare.value.b
        if (a == null || b == null) return
        compareJob?.cancel()
        compareJob = viewModelScope.launch {
            _compare.update { it.copy(loading = true, error = null) }
            try {
                val r = container.insights.compare(a, b, creds, _profile.value, settings.genreData.first())
                _compare.update { if (it.a == a && it.b == b) it.copy(result = r, loading = false) else it }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _compare.update { it.copy(loading = false, error = errors.of(e)) }
            }
        }
    }

    private val _sessions = MutableStateFlow(SessionsUi())
    val sessions: StateFlow<SessionsUi> = _sessions.asStateFlow()
    private var sessionsJob: Job? = null

    fun openSessions(p: Period = _period.value.takeIf { it != Period.CUSTOM || _custom.value != null } ?: Period.D30) {
        _sessions.update { it.copy(period = p) }
        loadSessions()
    }

    fun setSessionGap(min: Int) { _sessions.update { it.copy(gap = min) }; loadSessions() }
    fun setSessionPeriod(p: Period) { _sessions.update { it.copy(period = p) }; loadSessions() }

    private fun loadSessions() {
        val ui = _sessions.value
        val range = rangeOf(ui.period) ?: container.stats.rangeFor(Period.D30)
        sessionsJob?.cancel()
        sessionsJob = viewModelScope.launch {
            _sessions.update { it.copy(loading = true) }
            val r = runCatching { container.insights.sessions(range, ui.gap) }
                .onFailure { if (it is CancellationException) throw it; ErrorLog.log("sessions", "failed", it) }.getOrNull()
            _sessions.update { if (it.period == ui.period && it.gap == ui.gap) it.copy(data = r, loading = false) else it }
        }
    }

    private val _genreEvo = MutableStateFlow(GenreEvoUi())
    val genreEvo: StateFlow<GenreEvoUi> = _genreEvo.asStateFlow()
    private var genreEvoJob: Job? = null

    fun openGenreEvolution(p: Period = Period.M12) { _genreEvo.update { it.copy(period = p) }; loadGenreEvolution() }
    fun setGenreEvoPeriod(p: Period) { _genreEvo.update { it.copy(period = p) }; loadGenreEvolution() }

    private fun loadGenreEvolution() {
        val creds = currentCreds() ?: return
        val ui = _genreEvo.value
        val range = rangeOf(ui.period) ?: container.stats.rangeFor(Period.M12)
        genreEvoJob?.cancel()
        genreEvoJob = viewModelScope.launch {
            if (!settings.genreData.first()) { _genreEvo.update { it.copy(disabled = true, loading = false) }; return@launch }
            _genreEvo.update { it.copy(loading = true, disabled = false, error = null, done = 0, total = 0) }
            try {
                val r = container.insights.genreEvolution(range, creds.apiKey) { d, t -> _genreEvo.update { it.copy(done = d, total = t) } }
                _genreEvo.update { if (it.period == ui.period) it.copy(data = r, loading = false) else it }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _genreEvo.update { it.copy(loading = false, error = errors.of(e)) }
            }
        }
    }

    /** Genres of the artist on its detail page. */
    private val _artistGenres = MutableStateFlow<Pair<String, Pair<com.scrobblestats.app.domain.GenreProfile, List<com.scrobblestats.app.domain.SubGenre>>>?>(null)
    val artistGenres: StateFlow<Pair<String, Pair<com.scrobblestats.app.domain.GenreProfile, List<com.scrobblestats.app.domain.SubGenre>>>?> = _artistGenres.asStateFlow()

    private fun loadArtistGenres(artist: String) {
        val creds = currentCreds() ?: return
        viewModelScope.launch {
            if (!settings.genreData.first()) { _artistGenres.value = null; return@launch }
            val r = runCatching { container.insights.artistGenres(creds.apiKey, artist) }.getOrNull() ?: return@launch
            _artistGenres.value = artist to r
        }
    }

    val scrobbleLog: StateFlow<List<com.scrobblestats.app.data.local.ScrobbleLogEntry>> =
        container.scrobbles.log.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun clearScrobbleLog() = viewModelScope.launch { container.scrobbles.clearLog() }

    // Declared last: every property above is initialised before the session starts.
    init {
        viewModelScope.launch {
            auth.collectLatest { state ->
                sessionJob?.cancel()
                if (state is AuthState.LoggedIn) sessionJob = launch { runSession(state.creds) }
                else { _profile.value = null; _stats.value = emptyMap(); _nowPlaying.value = null }
            }
        }
    }

    companion object {
        const val RECENT_PAGE = 100
    }
}

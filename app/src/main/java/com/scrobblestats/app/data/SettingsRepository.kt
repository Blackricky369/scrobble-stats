package com.scrobblestats.app.data

import android.content.Context
import androidx.core.content.edit
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.domain.Credentials
import com.scrobblestats.app.domain.InfoField
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.SavedFriend
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** Which services may deliver pictures. */
data class ArtSources(val deezer: Boolean, val itunes: Boolean, val musicBrainz: Boolean) {
    val any: Boolean get() = deezer || itunes || musicBrainz
}

/** Cards that can be switched off one by one (settings → cards). */
enum class DashCard(val labelRes: Int) {
    REVIEW(com.scrobblestats.app.R.string.card_review),
    STREAKS(com.scrobblestats.app.R.string.card_streaks),
    TOP_ARTISTS(com.scrobblestats.app.R.string.section_top_artists),
    TIMELINE(com.scrobblestats.app.R.string.section_timeline),
    DISTRIBUTION(com.scrobblestats.app.R.string.section_distribution),
    TAG_CLOUD(com.scrobblestats.app.R.string.section_tag_cloud),
    GENRE_RADAR(com.scrobblestats.app.R.string.card_genre_radar),
    HOURS(com.scrobblestats.app.R.string.section_hours),
    WEEKDAYS(com.scrobblestats.app.R.string.section_weekdays),
    TOP_ALBUMS(com.scrobblestats.app.R.string.section_top_albums),
}

data class SyncMarkers(val newestUts: Long, val oldestUts: Long, val fullHistory: Boolean, val lastSyncMs: Long)

class SettingsRepository(private val context: Context) {
    private object K {
        val USERNAME = stringPreferencesKey("username")
        val API_KEY = stringPreferencesKey("api_key_enc")
        val API_SECRET = stringPreferencesKey("api_secret_enc")
        val SESSION_KEY = stringPreferencesKey("session_key_enc")
        val SESSION_USER = stringPreferencesKey("session_user")
        val ACCENT = stringPreferencesKey("accent")
        val NEWEST = longPreferencesKey("sync_newest_uts")
        val OLDEST = longPreferencesKey("sync_oldest_uts")
        val FULL = booleanPreferencesKey("sync_full_history")
        val LAST_SYNC = longPreferencesKey("sync_last_ms")
        val AUTO_SYNC = booleanPreferencesKey("auto_sync")
        val BACKFILL_PLAN = stringPreferencesKey("sync_backfill_plan")
        val LIGHT_MODE = booleanPreferencesKey("light_mode")
        val VISIBLE_PERIODS = stringSetPreferencesKey("visible_periods")
        val SYNC_INTERVAL_H = intPreferencesKey("sync_interval_hours")
        val SCROBBLE = booleanPreferencesKey("scrobble_enabled")
        val PLAYERS_ALLOWED = stringSetPreferencesKey("scrobble_players_allowed")
        val PLAYERS_SEEN = stringSetPreferencesKey("scrobble_players_seen")
        val AUTO_CORRECT = booleanPreferencesKey("scrobble_auto_correct")
        val INFO_DISABLED = stringSetPreferencesKey("info_fields_disabled")
        val STREAK_REMINDER = booleanPreferencesKey("streak_reminder")
        val WEEKLY_REPORT = booleanPreferencesKey("weekly_report")
        val FRIENDS = stringPreferencesKey("friends")
        val LAST_REPORT_WEEK = stringPreferencesKey("last_report_week")
        val LAST_REMINDER_DAY = stringPreferencesKey("last_reminder_day")
        val CONTROL_BLOCKED = stringSetPreferencesKey("control_blocked_players")
        val LAST_PLAYER = stringPreferencesKey("last_control_player")
        val DEEZER_IMAGES = booleanPreferencesKey("deezer_images")
        val IMAGES_REPAIRED = booleanPreferencesKey("images_repaired_v1")
        val PERIODS_V15 = booleanPreferencesKey("periods_migrated_1_5")
        val ITUNES_COVERS = booleanPreferencesKey("itunes_covers")
        val MUSICBRAINZ_COVERS = booleanPreferencesKey("musicbrainz_covers")
        val LOCK_SCREEN = booleanPreferencesKey("lock_screen_now_playing")
        val HIDDEN_CARDS = stringSetPreferencesKey("hidden_cards")
        val ON_THIS_DAY = booleanPreferencesKey("on_this_day")
        val GENRE_DATA = booleanPreferencesKey("genre_data")
        val FRIENDS_ON = booleanPreferencesKey("friends_enabled")
    }

    private val data: Flow<Preferences> = context.dataStore.data

    val credentials: Flow<Credentials?> = data.map { p ->
        val user = p[K.USERNAME]
        val key = SecureStore.decrypt(p[K.API_KEY])
        if (user.isNullOrBlank() || key.isNullOrBlank()) null else Credentials(user, key)
    }.distinctUntilChanged()

    val accent: Flow<AccentScheme> = data.map { p ->
        p[K.ACCENT]?.let { runCatching { AccentScheme.valueOf(it) }.getOrNull() } ?: AccentScheme.NEON_BLUE
    }.distinctUntilChanged()

    val sessionUser: Flow<String?> = data.map { p ->
        if (SecureStore.decrypt(p[K.SESSION_KEY]).isNullOrBlank()) null else p[K.SESSION_USER]
    }.distinctUntilChanged()

    val hasApiSecret: Flow<Boolean> = data.map { !SecureStore.decrypt(it[K.API_SECRET]).isNullOrBlank() }

    val autoSync: Flow<Boolean> = data.map { it[K.AUTO_SYNC] ?: true }.distinctUntilChanged()

    val markers: Flow<SyncMarkers> = data.map { p ->
        SyncMarkers(p[K.NEWEST] ?: 0L, p[K.OLDEST] ?: 0L, p[K.FULL] ?: false, p[K.LAST_SYNC] ?: 0L)
    }.distinctUntilChanged()

    /** Light theme (default: dark AMOLED). Mirrored to SharedPreferences for a flicker-free start. */
    val lightMode: Flow<Boolean> = data.map { it[K.LIGHT_MODE] ?: false }.distinctUntilChanged()

    /** Periods shown in the chip row; never empty. */
    val visiblePeriods: Flow<Set<Period>> = data.map { p -> parsePeriods(p[K.VISIBLE_PERIODS]) }.distinctUntilChanged()

    val syncIntervalHours: Flow<Int> = data.map { (it[K.SYNC_INTERVAL_H] ?: 1).coerceIn(1, 24) }.distinctUntilChanged()

    val scrobbleEnabled: Flow<Boolean> = data.map { it[K.SCROBBLE] ?: false }.distinctUntilChanged()
    val allowedPlayers: Flow<Set<String>> = data.map { it[K.PLAYERS_ALLOWED].orEmpty() }.distinctUntilChanged()
    val seenPlayers: Flow<Set<String>> = data.map { it[K.PLAYERS_SEEN].orEmpty() }.distinctUntilChanged()
    /** Media apps the play/pause/next buttons must never start or control. */
    val controlBlocked: Flow<Set<String>> = data.map { it[K.CONTROL_BLOCKED].orEmpty() }.distinctUntilChanged()
    /** Last app that played while controls were allowed – target of the buttons when no session is active. */
    val lastPlayer: Flow<String?> = data.map { it[K.LAST_PLAYER] }.distinctUntilChanged()
    val autoCorrect: Flow<Boolean> = data.map { it[K.AUTO_CORRECT] ?: true }.distinctUntilChanged()

    /** Song info fields the user switched off (everything else is shown and loaded). */
    val disabledInfo: Flow<Set<InfoField>> = data.map { p ->
        p[K.INFO_DISABLED].orEmpty().mapNotNull { runCatching { InfoField.valueOf(it) }.getOrNull() }.toSet()
    }.distinctUntilChanged()

    val streakReminder: Flow<Boolean> = data.map { it[K.STREAK_REMINDER] ?: false }.distinctUntilChanged()
    /** Artist pictures and missing covers from Deezer (Last.fm has no artist pictures any more). */
    val deezerImages: Flow<Boolean> = data.map { it[K.DEEZER_IMAGES] ?: true }.distinctUntilChanged()
    val weeklyReport: Flow<Boolean> = data.map { it[K.WEEKLY_REPORT] ?: false }.distinctUntilChanged()

    val friends: Flow<List<SavedFriend>> = data.map { decodeFriends(it[K.FRIENDS]) }.distinctUntilChanged()

    // ------------------------------------------------------------------ 1.5: optional sources & features

    /** Covers from Apple's iTunes search (off by default – an extra service). */
    val itunesCovers: Flow<Boolean> = data.map { it[K.ITUNES_COVERS] ?: false }.distinctUntilChanged()
    /** Covers from MusicBrainz / Cover Art Archive (off by default – an extra service). */
    val musicBrainzCovers: Flow<Boolean> = data.map { it[K.MUSICBRAINZ_COVERS] ?: false }.distinctUntilChanged()
    /** All picture sources at once, for the artwork lookup. */
    val artSources: Flow<ArtSources> = data.map { p ->
        ArtSources(p[K.DEEZER_IMAGES] ?: true, p[K.ITUNES_COVERS] ?: false, p[K.MUSICBRAINZ_COVERS] ?: false)
    }.distinctUntilChanged()
    /** Notification with "now playing" and controls on the lock screen (needs live mode). */
    val lockScreen: Flow<Boolean> = data.map { it[K.LOCK_SCREEN] ?: false }.distinctUntilChanged()
    /** Cards the user switched off (overview, analysis, recent). */
    val hiddenCards: Flow<Set<DashCard>> = data.map { p ->
        p[K.HIDDEN_CARDS].orEmpty().mapNotNull { runCatching { DashCard.valueOf(it) }.getOrNull() }.toSet()
    }.distinctUntilChanged()
    val onThisDay: Flow<Boolean> = data.map { it[K.ON_THIS_DAY] ?: true }.distinctUntilChanged()
    /** Artist tags from Last.fm (tag cloud, genre radar, compatibility, genres in the review). */
    val genreData: Flow<Boolean> = data.map { it[K.GENRE_DATA] ?: true }.distinctUntilChanged()
    /** Other users' profiles and the taste compatibility. */
    val friendsEnabled: Flow<Boolean> = data.map { it[K.FRIENDS_ON] ?: true }.distinctUntilChanged()

    suspend fun setItunesCovers(on: Boolean) { context.dataStore.edit { it[K.ITUNES_COVERS] = on } }
    suspend fun setMusicBrainzCovers(on: Boolean) { context.dataStore.edit { it[K.MUSICBRAINZ_COVERS] = on } }
    suspend fun setLockScreen(on: Boolean) { context.dataStore.edit { it[K.LOCK_SCREEN] = on } }
    suspend fun setOnThisDay(on: Boolean) { context.dataStore.edit { it[K.ON_THIS_DAY] = on } }
    suspend fun setGenreData(on: Boolean) { context.dataStore.edit { it[K.GENRE_DATA] = on } }
    suspend fun setFriendsEnabled(on: Boolean) { context.dataStore.edit { it[K.FRIENDS_ON] = on } }
    suspend fun setCardVisible(card: DashCard, visible: Boolean) {
        context.dataStore.edit { p ->
            val cur = p[K.HIDDEN_CARDS].orEmpty()
            p[K.HIDDEN_CARDS] = if (visible) cur - card.name else cur + card.name
        }
    }

    suspend fun currentCredentials(): Credentials? = credentials.first()
    suspend fun currentMarkers(): SyncMarkers = markers.first()
    suspend fun apiSecret(): String? = SecureStore.decrypt(data.first()[K.API_SECRET])
    suspend fun sessionKey(): String? = SecureStore.decrypt(data.first()[K.SESSION_KEY])

    suspend fun saveCredentials(username: String, apiKey: String, apiSecret: String?) {
        context.dataStore.edit { p ->
            val previous = p[K.USERNAME]
            if (previous != null && !previous.equals(username, ignoreCase = true)) {
                p.remove(K.NEWEST); p.remove(K.OLDEST); p.remove(K.FULL); p.remove(K.LAST_SYNC); p.remove(K.BACKFILL_PLAN)
                p.remove(K.SESSION_KEY); p.remove(K.SESSION_USER)
            }
            p[K.USERNAME] = username
            p[K.API_KEY] = SecureStore.encrypt(apiKey)
            if (!apiSecret.isNullOrBlank()) p[K.API_SECRET] = SecureStore.encrypt(apiSecret)
        }
    }

    suspend fun saveApiSecret(secret: String) {
        context.dataStore.edit { it[K.API_SECRET] = SecureStore.encrypt(secret) }
    }

    suspend fun saveSession(user: String, sessionKey: String) {
        context.dataStore.edit {
            it[K.SESSION_KEY] = SecureStore.encrypt(sessionKey)
            it[K.SESSION_USER] = user
        }
    }

    suspend fun clearSession() {
        context.dataStore.edit { it.remove(K.SESSION_KEY); it.remove(K.SESSION_USER) }
    }

    suspend fun setAccent(a: AccentScheme) {
        context.dataStore.edit { it[K.ACCENT] = a.name }
    }

    suspend fun setAutoSync(enabled: Boolean) {
        context.dataStore.edit { it[K.AUTO_SYNC] = enabled }
    }

    suspend fun updateMarkers(newest: Long? = null, oldest: Long? = null, full: Boolean? = null, lastSyncMs: Long? = null) {
        context.dataStore.edit { p ->
            newest?.let { p[K.NEWEST] = it }
            oldest?.let { p[K.OLDEST] = it }
            full?.let { p[K.FULL] = it }
            lastSyncMs?.let { p[K.LAST_SYNC] = it }
        }
    }

    suspend fun resetSync() {
        context.dataStore.edit { p -> p.remove(K.NEWEST); p.remove(K.OLDEST); p.remove(K.FULL); p.remove(K.LAST_SYNC); p.remove(K.BACKFILL_PLAN) }
    }

    /** Persisted plan of the parallel history download (JSON), see SyncEngine. */
    suspend fun backfillPlan(): String? = data.first()[K.BACKFILL_PLAN]

    suspend fun saveBackfillPlan(json: String?) {
        context.dataStore.edit { p -> if (json == null) p.remove(K.BACKFILL_PLAN) else p[K.BACKFILL_PLAN] = json }
    }

    suspend fun setLightMode(light: Boolean) {
        context.dataStore.edit { it[K.LIGHT_MODE] = light }
        context.getSharedPreferences("ui", Context.MODE_PRIVATE).edit { putBoolean("light_mode", light) }
    }

    /** Periods new in 1.5 ("this month") become visible once, also for users who picked their periods before. */
    suspend fun migrateVisiblePeriods() {
        context.dataStore.edit { p ->
            if (p[K.PERIODS_V15] == true) return@edit
            p[K.VISIBLE_PERIODS]?.let { cur -> p[K.VISIBLE_PERIODS] = cur + Period.ADDED_IN_1_5.map { it.name } }
            p[K.PERIODS_V15] = true
        }
    }

    suspend fun setVisiblePeriods(periods: Set<Period>) {
        if (periods.isEmpty()) return // at least one stays active
        context.dataStore.edit { it[K.VISIBLE_PERIODS] = periods.map { p -> p.name }.toSet() }
    }

    suspend fun setSyncInterval(hours: Int) { context.dataStore.edit { it[K.SYNC_INTERVAL_H] = hours.coerceIn(1, 24) } }
    suspend fun setScrobbleEnabled(on: Boolean) { context.dataStore.edit { it[K.SCROBBLE] = on } }
    suspend fun setAutoCorrect(on: Boolean) { context.dataStore.edit { it[K.AUTO_CORRECT] = on } }
    suspend fun setStreakReminder(on: Boolean) { context.dataStore.edit { it[K.STREAK_REMINDER] = on } }
    suspend fun setDeezerImages(on: Boolean) { context.dataStore.edit { it[K.DEEZER_IMAGES] = on } }
    suspend fun imagesRepaired(): Boolean = data.first()[K.IMAGES_REPAIRED] ?: false
    suspend fun setImagesRepaired() { context.dataStore.edit { it[K.IMAGES_REPAIRED] = true } }
    suspend fun setWeeklyReport(on: Boolean) { context.dataStore.edit { it[K.WEEKLY_REPORT] = on } }

    suspend fun setPlayerAllowed(pkg: String, allowed: Boolean) {
        context.dataStore.edit { p ->
            val cur = p[K.PLAYERS_ALLOWED].orEmpty()
            p[K.PLAYERS_ALLOWED] = if (allowed) cur + pkg else cur - pkg
            p[K.PLAYERS_SEEN] = p[K.PLAYERS_SEEN].orEmpty() + pkg
        }
    }

    /** Remembers a media app that played something, so it can be offered in the player list. */
    suspend fun markPlayerSeen(pkg: String) {
        if (pkg in data.first()[K.PLAYERS_SEEN].orEmpty()) return
        context.dataStore.edit { p -> p[K.PLAYERS_SEEN] = p[K.PLAYERS_SEEN].orEmpty() + pkg }
    }

    suspend fun forgetPlayer(pkg: String) {
        context.dataStore.edit { p ->
            p[K.PLAYERS_SEEN] = p[K.PLAYERS_SEEN].orEmpty() - pkg
            p[K.PLAYERS_ALLOWED] = p[K.PLAYERS_ALLOWED].orEmpty() - pkg
            if (p[K.LAST_PLAYER] == pkg) p.remove(K.LAST_PLAYER)
        }
    }

    suspend fun setControlAllowed(pkg: String, allowed: Boolean) {
        context.dataStore.edit { p ->
            val cur = p[K.CONTROL_BLOCKED].orEmpty()
            p[K.CONTROL_BLOCKED] = if (allowed) cur - pkg else cur + pkg
            p[K.PLAYERS_SEEN] = p[K.PLAYERS_SEEN].orEmpty() + pkg
            if (!allowed && p[K.LAST_PLAYER] == pkg) p.remove(K.LAST_PLAYER)
        }
    }

    suspend fun setLastPlayer(pkg: String) {
        if (data.first()[K.LAST_PLAYER] == pkg) return
        context.dataStore.edit { it[K.LAST_PLAYER] = pkg }
    }

    suspend fun setInfoField(field: InfoField, enabled: Boolean) {
        context.dataStore.edit { p ->
            val cur = p[K.INFO_DISABLED].orEmpty()
            p[K.INFO_DISABLED] = if (enabled) cur - field.name else cur + field.name
        }
    }

    suspend fun setInfoFields(fields: Collection<InfoField>, enabled: Boolean) {
        context.dataStore.edit { p ->
            val names = fields.map { it.name }.toSet()
            val cur = p[K.INFO_DISABLED].orEmpty()
            p[K.INFO_DISABLED] = if (enabled) cur - names else cur + names
        }
    }

    // ------------------------------------------------------------------ friends (recently compared)

    /** Adds or refreshes a compared user; unpinned entries beyond [MAX_FRIENDS] are dropped. */
    suspend fun rememberFriend(name: String) {
        context.dataStore.edit { p ->
            val list = decodeFriends(p[K.FRIENDS])
            val old = list.firstOrNull { it.name.equals(name, true) }
            val updated = listOf(SavedFriend(name, old?.pinned ?: false, System.currentTimeMillis())) +
                list.filterNot { it.name.equals(name, true) }
            p[K.FRIENDS] = encodeFriends(trimFriends(updated))
        }
    }

    suspend fun pinFriend(name: String, pinned: Boolean) {
        context.dataStore.edit { p ->
            p[K.FRIENDS] = encodeFriends(decodeFriends(p[K.FRIENDS]).map { if (it.name.equals(name, true)) it.copy(pinned = pinned) else it })
        }
    }

    suspend fun removeFriend(name: String) {
        context.dataStore.edit { p -> p[K.FRIENDS] = encodeFriends(decodeFriends(p[K.FRIENDS]).filterNot { it.name.equals(name, true) }) }
    }

    // ------------------------------------------------------------------ notification bookkeeping

    suspend fun lastReportWeek(): String? = data.first()[K.LAST_REPORT_WEEK]
    suspend fun setLastReportWeek(week: String) { context.dataStore.edit { it[K.LAST_REPORT_WEEK] = week } }
    suspend fun lastReminderDay(): String? = data.first()[K.LAST_REMINDER_DAY]
    suspend fun setLastReminderDay(day: String) { context.dataStore.edit { it[K.LAST_REMINDER_DAY] = day } }

    // ------------------------------------------------------------------ backup & restore

    /** All user settings as JSON – no credentials, no session key, no sync state. */
    suspend fun exportSettings(): JsonObject {
        val p = data.first()
        fun set(k: Preferences.Key<Set<String>>) = p[k]?.let { JsonArray(it.sorted().map(::JsonPrimitive)) }
        val map = buildMap<String, kotlinx.serialization.json.JsonElement> {
            put("format", JsonPrimitive(BACKUP_FORMAT))
            put("app", JsonPrimitive("ScrobbleStats"))
            p[K.ACCENT]?.let { put("accent", JsonPrimitive(it)) }
            p[K.LIGHT_MODE]?.let { put("lightMode", JsonPrimitive(it)) }
            set(K.VISIBLE_PERIODS)?.let { put("visiblePeriods", it) }
            p[K.AUTO_SYNC]?.let { put("autoSync", JsonPrimitive(it)) }
            p[K.SYNC_INTERVAL_H]?.let { put("syncIntervalHours", JsonPrimitive(it)) }
            p[K.SCROBBLE]?.let { put("scrobbleEnabled", JsonPrimitive(it)) }
            set(K.PLAYERS_ALLOWED)?.let { put("allowedPlayers", it) }
            set(K.PLAYERS_SEEN)?.let { put("seenPlayers", it) }
            set(K.CONTROL_BLOCKED)?.let { put("controlBlocked", it) }
            p[K.AUTO_CORRECT]?.let { put("autoCorrect", JsonPrimitive(it)) }
            set(K.INFO_DISABLED)?.let { put("disabledInfo", it) }
            p[K.STREAK_REMINDER]?.let { put("streakReminder", JsonPrimitive(it)) }
            p[K.DEEZER_IMAGES]?.let { put("deezerImages", JsonPrimitive(it)) }
            p[K.WEEKLY_REPORT]?.let { put("weeklyReport", JsonPrimitive(it)) }
            p[K.FRIENDS]?.let { put("friends", kotlinx.serialization.json.Json.parseToJsonElement(it)) }
            p[K.ITUNES_COVERS]?.let { put("itunesCovers", JsonPrimitive(it)) }
            p[K.MUSICBRAINZ_COVERS]?.let { put("musicBrainzCovers", JsonPrimitive(it)) }
            p[K.LOCK_SCREEN]?.let { put("lockScreen", JsonPrimitive(it)) }
            set(K.HIDDEN_CARDS)?.let { put("hiddenCards", it) }
            p[K.ON_THIS_DAY]?.let { put("onThisDay", JsonPrimitive(it)) }
            p[K.GENRE_DATA]?.let { put("genreData", JsonPrimitive(it)) }
            p[K.FRIENDS_ON]?.let { put("friendsEnabled", JsonPrimitive(it)) }
        }
        return JsonObject(map)
    }

    /** Applies a backup made by [exportSettings]. Unknown or invalid values are skipped. @return number of applied settings */
    suspend fun importSettings(json: JsonObject): Int {
        require(json["app"]?.jsonPrimitive?.content == "ScrobbleStats") { "Not a Scrobble Stats backup" }
        var n = 0
        context.dataStore.edit { p ->
            fun bool(name: String, k: Preferences.Key<Boolean>) {
                (json[name] as? JsonPrimitive)?.booleanOrNull?.let { p[k] = it; n++ }
            }
            fun strings(name: String, k: Preferences.Key<Set<String>>, valid: (String) -> Boolean = { true }) {
                (json[name] as? JsonArray)?.let { arr ->
                    p[k] = arr.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf(valid) }.toSet(); n++
                }
            }
            (json["accent"] as? JsonPrimitive)?.content?.takeIf { v -> AccentScheme.entries.any { it.name == v } }?.let { p[K.ACCENT] = it; n++ }
            bool("lightMode", K.LIGHT_MODE)
            strings("visiblePeriods", K.VISIBLE_PERIODS) { v -> Period.entries.any { it.name == v } }
            if (p[K.VISIBLE_PERIODS]?.isEmpty() == true) p.remove(K.VISIBLE_PERIODS)
            bool("autoSync", K.AUTO_SYNC)
            (json["syncIntervalHours"] as? JsonPrimitive)?.intOrNull?.let { p[K.SYNC_INTERVAL_H] = it.coerceIn(1, 24); n++ }
            bool("scrobbleEnabled", K.SCROBBLE)
            strings("allowedPlayers", K.PLAYERS_ALLOWED)
            strings("seenPlayers", K.PLAYERS_SEEN)
            strings("controlBlocked", K.CONTROL_BLOCKED)
            bool("autoCorrect", K.AUTO_CORRECT)
            strings("disabledInfo", K.INFO_DISABLED) { v -> InfoField.entries.any { it.name == v } }
            bool("streakReminder", K.STREAK_REMINDER)
            bool("deezerImages", K.DEEZER_IMAGES)
            bool("weeklyReport", K.WEEKLY_REPORT)
            (json["friends"] as? JsonArray)?.let { p[K.FRIENDS] = encodeFriends(decodeFriends(it.toString())); n++ }
            bool("itunesCovers", K.ITUNES_COVERS)
            bool("musicBrainzCovers", K.MUSICBRAINZ_COVERS)
            bool("lockScreen", K.LOCK_SCREEN)
            strings("hiddenCards", K.HIDDEN_CARDS) { v -> DashCard.entries.any { it.name == v } }
            bool("onThisDay", K.ON_THIS_DAY)
            bool("genreData", K.GENRE_DATA)
            bool("friendsEnabled", K.FRIENDS_ON)
        }
        mirrorLightMode()
        return n
    }

    private suspend fun mirrorLightMode() {
        val light = data.first()[K.LIGHT_MODE] ?: false
        context.getSharedPreferences("ui", Context.MODE_PRIVATE).edit { putBoolean("light_mode", light) }
    }

    /**
     * Removes everything account-related (credentials, session, sync state, friends, scrobbling switch).
     * Device settings – appearance, time ranges, player apps, song infos, sync interval – stay.
     */
    suspend fun logout() {
        context.dataStore.edit { p ->
            val keepBool = listOf(
                K.LIGHT_MODE, K.AUTO_SYNC, K.AUTO_CORRECT, K.STREAK_REMINDER, K.WEEKLY_REPORT, K.DEEZER_IMAGES,
                K.ITUNES_COVERS, K.MUSICBRAINZ_COVERS, K.LOCK_SCREEN, K.ON_THIS_DAY, K.GENRE_DATA, K.FRIENDS_ON, K.PERIODS_V15,
            ).mapNotNull { k -> p[k]?.let { kotlin.Pair(k, it) } }
            val keepSets = listOf(K.VISIBLE_PERIODS, K.PLAYERS_ALLOWED, K.PLAYERS_SEEN, K.CONTROL_BLOCKED, K.INFO_DISABLED, K.HIDDEN_CARDS).mapNotNull { k -> p[k]?.let { kotlin.Pair(k, it) } }
            val accent = p[K.ACCENT]
            val interval = p[K.SYNC_INTERVAL_H]
            val lastPlayer = p[K.LAST_PLAYER]
            p.clear()
            keepBool.forEach { (k, v) -> p[k] = v }
            keepSets.forEach { (k, v) -> p[k] = v }
            accent?.let { p[K.ACCENT] = it }
            interval?.let { p[K.SYNC_INTERVAL_H] = it }
            lastPlayer?.let { p[K.LAST_PLAYER] = it }
        }
    }

    companion object {
        const val BACKUP_FORMAT = 1
        const val MAX_FRIENDS = 20

        fun parsePeriods(raw: Set<String>?): Set<Period> {
            val parsed = raw.orEmpty().mapNotNull { runCatching { Period.valueOf(it) }.getOrNull() }.toSet()
            return parsed.ifEmpty { Period.entries.toSet() }
        }

        /** Pinned entries always stay; of the others only the most recent [MAX_FRIENDS]. */
        fun trimFriends(list: List<SavedFriend>): List<SavedFriend> {
            val pinned = list.filter { it.pinned }
            val others = list.filterNot { it.pinned }.sortedByDescending { it.lastUsed }.take(MAX_FRIENDS)
            return (pinned + others).distinctBy { it.name.lowercase() }
        }

        fun encodeFriends(list: List<SavedFriend>): String = JsonArray(list.map {
            JsonObject(mapOf("name" to JsonPrimitive(it.name), "pinned" to JsonPrimitive(it.pinned), "lastUsed" to JsonPrimitive(it.lastUsed)))
        }).toString()

        fun decodeFriends(raw: String?): List<SavedFriend> = runCatching {
            (kotlinx.serialization.json.Json.parseToJsonElement(raw ?: return emptyList()) as JsonArray).mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val name = (o["name"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                SavedFriend(name, (o["pinned"] as? JsonPrimitive)?.booleanOrNull ?: false, (o["lastUsed"] as? JsonPrimitive)?.longOrNull ?: 0L)
            }
        }.getOrDefault(emptyList())
    }
}

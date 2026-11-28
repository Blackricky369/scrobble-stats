package com.scrobblestats.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.scrobblestats.app.domain.AccentScheme
import com.scrobblestats.app.domain.Credentials
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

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

    suspend fun logout() {
        context.dataStore.edit { p ->
            val accent = p[K.ACCENT]
            p.clear()
            accent?.let { p[K.ACCENT] = it }
        }
    }
}

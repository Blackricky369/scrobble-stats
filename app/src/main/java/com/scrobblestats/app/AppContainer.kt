package com.scrobblestats.app

import android.content.Context
import com.scrobblestats.app.data.Exporter
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.data.StatsRepository
import com.scrobblestats.app.data.StorageManager
import com.scrobblestats.app.data.SyncEngine
import com.scrobblestats.app.data.TagRepository
import com.scrobblestats.app.data.TrackInfoRepository
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.remote.DeezerClient
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.scrobble.ScrobbleRepository
import com.scrobblestats.app.widget.WidgetUpdater
import kotlinx.coroutines.flow.first
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Only Last.fm (API + images) and Deezer (API, covers, previews) may be contacted. Everything
 * else is blocked before a connection is opened – also for image URLs coming from API answers.
 */
class HostAllowlist(private val suffixes: List<String> = ALLOWED) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val host = chain.request().url.host.lowercase()
        if (!isAllowed(host, suffixes)) {
            // once per host and app start, so a changed CDN shows up in the log right away
            if (reported.add(host)) ErrorLog.log("net", "blocked host: $host")
            throw IOException("Blocked host: $host")
        }
        return chain.proceed(chain.request())
    }

    companion object {
        val ALLOWED = listOf("last.fm", "audioscrobbler.com", "deezer.com", "dzcdn.net")

        /**
         * Last.fm's image CDN: lastfm.freetls.fastly.net, since 2026 lastfm-img.freetls.fastly.net
         * (older: lastfm-img2.akamaized.net). Only hosts starting with "lastfm" – not all of Fastly.
         */
        private val LASTFM_CDN = Regex("^lastfm[a-z0-9-]*\\.(freetls\\.fastly\\.net|akamaized\\.net)$")

        private val reported = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

        fun isAllowed(host: String, suffixes: List<String> = ALLOWED) =
            suffixes.any { host == it || host.endsWith(".$it") } || LASTFM_CDN.matches(host)
    }
}

/**
 * Last.fm is moving its images to a new CDN host: an image not yet there answers 404 on one host
 * and loads fine on the other (same path, same bytes). Retry once on the other Last.fm host.
 */
class LastFmImageFallback : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.code != 404) return response
        val other = alternateHost(request.url.host) ?: return response
        response.close()
        return chain.proceed(request.newBuilder().url(request.url.newBuilder().host(other).build()).build())
    }

    companion object {
        const val NEW_HOST = "lastfm-img.freetls.fastly.net"
        const val OLD_HOST = "lastfm.freetls.fastly.net"
        fun alternateHost(host: String): String? = when (host.lowercase()) {
            NEW_HOST -> OLD_HOST
            OLD_HOST -> NEW_HOST
            else -> null
        }
    }
}

/** Hand-rolled dependency container – no DI framework, no Google Play Services. */
class AppContainer(context: Context) {
    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .cache(Cache(File(context.cacheDir, "http"), 50L * 1024 * 1024))
        .addInterceptor(HostAllowlist())
        .addInterceptor(LastFmImageFallback()) // after the allowlist: both hosts are allowed
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", "ScrobbleStats/1.0 (Android)").build())
        }
        .build()

    val settings = SettingsRepository(context)
    val database = AppDatabase.create(context)
    val lastFm = LastFmClient(okHttp)
    val deezer = DeezerClient(okHttp)
    val errors = ErrorMessages(context)
    val syncEngine = SyncEngine(
        settings, lastFm, database.scrobbleDao(),
        errorText = errors::of,
        onSynced = { WidgetUpdater.update(context) },
    )
    val exporter = Exporter(database.scrobbleDao())
    val stats = StatsRepository(database.scrobbleDao(), lastFm, settings)
    val tags = TagRepository(database, lastFm)
    val scrobbles = ScrobbleRepository(settings, lastFm, database, errors::of)
    val trackInfo = TrackInfoRepository(database, deezer, lastFm, context.cacheDir)
    val artwork = com.scrobblestats.app.data.ArtworkRepository(database.infoCacheDao(), deezer, enabled = { settings.deezerImages.first() })
    val storage = StorageManager(context, database, trackInfo, scrobbles, okHttp)
}

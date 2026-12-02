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
        val ALLOWED = listOf(
            "last.fm", "audioscrobbler.com", "deezer.com", "dzcdn.net",
            // optional cover sources (off by default): iTunes search + Apple's image CDN,
            // MusicBrainz + Cover Art Archive (images are served from archive.org)
            "itunes.apple.com", "mzstatic.com", "musicbrainz.org", "coverartarchive.org", "archive.org",
        )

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
 * Last.fm serves its images from two hosts (lastfm-img.freetls.fastly.net, new since Nov. 2026,
 * and lastfm.freetls.fastly.net). An image missing on one host (404) or a host that fails (error
 * status, no connection) is fetched once from the other one – same path, same bytes.
 */
class LastFmImageFallback : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        val other = alternateHost(request.url.host)
        val response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            if (other == null) throw e
            return chain.proceed(request.withHost(other))
        }
        if (other == null || !shouldRetry(response.code)) return response
        response.close()
        return chain.proceed(request.withHost(other))
    }

    private fun okhttp3.Request.withHost(host: String) = newBuilder().url(url.newBuilder().host(host).build()).build()

    companion object {
        const val NEW_HOST = "lastfm-img.freetls.fastly.net"
        const val OLD_HOST = "lastfm.freetls.fastly.net"
        fun alternateHost(host: String): String? = when (host.lowercase()) {
            NEW_HOST -> OLD_HOST
            OLD_HOST -> NEW_HOST
            else -> null
        }

        /** Pure – unit tested. Missing image or server trouble – not "not modified" or a redirect. */
        fun shouldRetry(code: Int) = code == 403 || code == 404 || code == 410 || code >= 500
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
    val scrobbles = ScrobbleRepository(settings, lastFm, database, errors::of, onCorrected = { a, b ->
        com.scrobblestats.app.data.PlayerArtStore.keysFor(a.first, a.second, a.third).zip(com.scrobblestats.app.data.PlayerArtStore.keysFor(b.first, b.second, b.third))
            .forEach { (from, to) -> playerArt.copy(from, to) }
    })
    val trackInfo = TrackInfoRepository(database, deezer, lastFm, context.cacheDir)
    val playerArt = com.scrobblestats.app.data.PlayerArtStore(File(context.filesDir, "player_art"))
    val artwork = com.scrobblestats.app.data.ArtworkRepository(
        database.infoCacheDao(), deezer, sources = { settings.artSources.first() },
        itunes = com.scrobblestats.app.data.remote.ItunesClient(okHttp),
        musicBrainz = com.scrobblestats.app.data.remote.MusicBrainzClient(okHttp),
        playerArt = playerArt,
    )
    val insights = com.scrobblestats.app.data.InsightsRepository(database, stats, tags, settings)
    val storage = StorageManager(context, database, trackInfo, scrobbles, okHttp)
}

package com.scrobblestats.app

import android.content.Context
import com.scrobblestats.app.data.Exporter
import com.scrobblestats.app.data.SettingsRepository
import com.scrobblestats.app.data.StatsRepository
import com.scrobblestats.app.data.SyncEngine
import com.scrobblestats.app.data.TagRepository
import com.scrobblestats.app.data.local.AppDatabase
import com.scrobblestats.app.data.remote.LastFmClient
import com.scrobblestats.app.widget.WidgetUpdater
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Hand-rolled dependency container – no DI framework, no Google Play Services. */
class AppContainer(context: Context) {
    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .cache(Cache(File(context.cacheDir, "http"), 50L * 1024 * 1024))
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", "ScrobbleStats/1.0 (Android)").build())
        }
        .build()

    val settings = SettingsRepository(context)
    val database = AppDatabase.create(context)
    val lastFm = LastFmClient(okHttp)
    val errors = ErrorMessages(context)
    val syncEngine = SyncEngine(
        settings, lastFm, database.scrobbleDao(),
        errorText = errors::of,
        onSynced = { WidgetUpdater.update(context) },
    )
    val exporter = Exporter(database.scrobbleDao())
    val stats = StatsRepository(database.scrobbleDao(), lastFm, settings)
    val tags = TagRepository(database, lastFm)
}

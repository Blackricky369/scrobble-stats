package com.scrobblestats.app

import android.app.Application
import androidx.core.content.edit
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.scrobblestats.app.data.Reports
import com.scrobblestats.app.data.SyncWorker
import com.scrobblestats.app.scrobble.ScrobbleWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ScrobbleStatsApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        ErrorLog.init(this)
        container = AppContainer(this)
        SyncWorker.ensureChannel(this)
        Reports.ensureChannel(this)
        com.scrobblestats.app.widget.LiveMedia.ensureBound(this)
        com.scrobblestats.app.widget.BatteryCheck.record(this)
        if (com.scrobblestats.app.widget.WidgetUpdater.hasWidgets(this)) com.scrobblestats.app.widget.WidgetUpdater.schedule(this)
        appScope.launch {
            val settings = container.settings
            settings.migrateVisiblePeriods()
            // evening reminder / weekly report: alarms (1.5) instead of the drifting periodic jobs
            runCatching { Reports.reschedule(this@ScrobbleStatsApp) }
            // 1.5: track lengths already known from the song info cache feed the listening time
            val prefs = getSharedPreferences("ui", MODE_PRIVATE)
            if (!prefs.getBoolean("lengths_imported_v1", false)) {
                runCatching { container.insights.importLengthsFromCache(container.database.infoCacheDao()) }
                prefs.edit { putBoolean("lengths_imported_v1", true) }
            }
            if (settings.currentCredentials() != null && settings.autoSync.first()) {
                SyncWorker.schedule(this@ScrobbleStatsApp, settings.syncIntervalHours.first())
            }
            // scrobbles recorded before a restart / without network are sent as soon as possible
            if (container.database.queueDao().count() > 0) ScrobbleWorker.enqueue(this@ScrobbleStatsApp, delaySec = 5)
            dailyCleanUp()
        }
    }

    private suspend fun dailyCleanUp() {
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        val last = prefs.getLong("last_cleanup", 0L)
        if (System.currentTimeMillis() - last < 86_400_000L) return
        container.storage.cleanUp()
        prefs.edit { putLong("last_cleanup", System.currentTimeMillis()) }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.okHttp })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.20).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("covers")).maxSizeBytes(150L * 1024 * 1024).build() }
            .crossfade(true)
            .build()
}


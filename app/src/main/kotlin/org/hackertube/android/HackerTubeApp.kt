package org.hackertube.android

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import org.hackertube.android.di.coreModule
import org.hackertube.android.di.viewModelModule
import org.hackertube.data.repository.CatalogRepository
import org.hackertube.data.settings.SettingsStore
import org.hackertube.extractor.YouTubeCookieJar
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import java.io.File

class HackerTubeApp : Application(), SingletonImageLoader.Factory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient: OkHttpClient by inject()
    private val catalogRepo: CatalogRepository by inject()
    private val settingsStore: SettingsStore by inject()
    private val cookieJar: YouTubeCookieJar by inject()

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@HackerTubeApp)
            modules(coreModule, viewModelModule)
        }
        createNotificationChannels()

        // Apply saved custom YouTube cookies and unpack the bundled XZ catalog seed immediately.
        appScope.launch {
            runCatching {
                val s = settingsStore.current()
                if (s.customYouTubeCookies.isNotBlank() && cookieJar.customCookieHeader.isBlank()) {
                    cookieJar.customCookieHeader = s.customYouTubeCookies
                }
            }
            runCatching { catalogRepo.ensureSeeded() }
        }
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CH_PLAYBACK, getString(R.string.channel_playback_name), NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_DOWNLOADS, getString(R.string.channel_downloads_name), NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SYNC, getString(R.string.channel_sync_name), NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { httpClient }))
            }
            .memoryCache {
                MemoryCache.Builder().maxSizePercent(context, 0.20).build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache").toOkioPath())
                    .maxSizeBytes(150L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }

    companion object {
        const val CH_PLAYBACK = "playback"
        const val CH_DOWNLOADS = "downloads"
        const val CH_SYNC = "sync"
    }
}

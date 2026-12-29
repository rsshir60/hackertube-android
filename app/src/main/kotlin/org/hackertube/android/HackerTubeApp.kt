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
import kotlinx.coroutines.CancellationException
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
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant

class HackerTubeApp : Application(), SingletonImageLoader.Factory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient: OkHttpClient by inject()
    private val catalogRepo: CatalogRepository by inject()
    private val settingsStore: SettingsStore by inject()
    private val cookieJar: YouTubeCookieJar by inject()

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()
        startKoin {
            androidContext(this@HackerTubeApp)
            modules(coreModule, viewModelModule)
        }
        createNotificationChannels()

        // Apply saved custom YouTube cookies and unpack the bundled XZ catalog seed immediately.
        appScope.launch {
            try {
                val s = settingsStore.current()
                if (s.customYouTubeCookies.isNotBlank() && cookieJar.customCookieHeader.isBlank()) {
                    cookieJar.customCookieHeader = s.customYouTubeCookies
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            try {
                catalogRepo.ensureSeeded()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                PrintWriter(sw).use { throwable.printStackTrace(it) }
                val report = buildString {
                    appendLine("HackerTube v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine("Time: ${Instant.now()}")
                    appendLine("Thread: ${thread.name}")
                    appendLine()
                    append(sw.toString().take(12_000))
                }
                File(filesDir, CRASH_LOG_FILE).writeText(report, Charsets.UTF_8)
            } catch (_: Exception) {
            }
            previous?.uncaughtException(thread, throwable)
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
        const val CRASH_LOG_FILE = "last_crash.txt"

        fun readLastCrash(filesDir: File): String? = try {
            val f = File(filesDir, CRASH_LOG_FILE)
            if (f.exists() && f.length() > 0L) f.readText(Charsets.UTF_8) else null
        } catch (_: Exception) {
            null
        }

        fun clearLastCrash(filesDir: File) {
            try {
                File(filesDir, CRASH_LOG_FILE).delete()
            } catch (_: Exception) {
            }
        }
    }
}

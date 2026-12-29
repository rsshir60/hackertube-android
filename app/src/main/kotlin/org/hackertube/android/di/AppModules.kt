package org.hackertube.android.di

import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicReference
import org.hackertube.android.download.AppDownloadManager
import org.hackertube.android.player.PlayerController
import org.hackertube.android.ui.viewmodel.DownloadsViewModel
import org.hackertube.android.ui.viewmodel.ExploreViewModel
import org.hackertube.android.ui.viewmodel.HomeViewModel
import org.hackertube.android.ui.viewmodel.LibraryViewModel
import org.hackertube.android.ui.viewmodel.SearchViewModel
import org.hackertube.android.ui.viewmodel.SettingsViewModel
import org.hackertube.android.ui.viewmodel.WatchViewModel
import org.hackertube.data.backup.BackupManager
import org.hackertube.data.db.HackerTubeDatabase
import org.hackertube.data.remote.HackerTubeApiClient
import org.hackertube.data.repository.CatalogRepository
import org.hackertube.data.repository.LibraryRepository
import org.hackertube.data.settings.SettingsStore
import org.hackertube.data.sync.SeedImporter
import org.hackertube.extractor.HttpPoTokenProvider
import org.hackertube.extractor.NewPipeVideoExtractor
import org.hackertube.extractor.OkHttpDownloader
import org.hackertube.extractor.VideoExtractor
import org.hackertube.extractor.YouTubeCookieJar
import org.hackertube.sponsorblock.DeArrowClient
import org.hackertube.sponsorblock.ReturnYouTubeDislikeClient
import org.hackertube.sponsorblock.SponsorBlockClient
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.util.concurrent.TimeUnit

val coreModule = module {
    single { Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true } }
    single {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }
    single { YouTubeCookieJar() }
    single { OkHttpDownloader(get(), get()) }
    single { SettingsStore(androidContext()) }
    single {
        val settings: SettingsStore = get()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val poTokenRef = AtomicReference("")
        scope.launch {
            try {
                settings.settingsFlow.collect { s ->
                    poTokenRef.set(s.poTokenHelperUrl)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        HttpPoTokenProvider(
            httpClient = get(),
            endpointProvider = { poTokenRef.get() },
            json = get()
        )
    }
    single<VideoExtractor> { NewPipeVideoExtractor(get(), get()) }
    single { SponsorBlockClient(get(), get()) }
    single { ReturnYouTubeDislikeClient(get(), get()) }
    single { DeArrowClient(get(), get()) }

    single { HackerTubeDatabase.create(androidContext()) }
    single { get<HackerTubeDatabase>().downloadDao() }
    single {
        val settings: SettingsStore = get()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val baseUrlRef = AtomicReference("https://hackertube.org")
        scope.launch {
            try {
                settings.settingsFlow.collect { s ->
                    baseUrlRef.set(s.hackerTubeBaseUrl.ifBlank { "https://hackertube.org" })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        HackerTubeApiClient(
            httpClient = get(),
            json = get(),
            baseUrlProvider = { baseUrlRef.get() }
        )
    }
    single { SeedImporter(androidContext(), get(), get()) }
    single { CatalogRepository(get(), get(), get(), get()) }
    single { LibraryRepository(get()) }
    single { BackupManager(get(), get()) }

    single { PlayerController(androidContext(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { AppDownloadManager(androidContext(), get(), get(), get(), WorkManager.getInstance(androidContext())) }
}

val viewModelModule = module {
    viewModel { HomeViewModel(get(), get(), get()) }
    viewModel { ExploreViewModel(get()) }
    viewModel { SearchViewModel(get(), get(), get()) }
    viewModel { WatchViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { LibraryViewModel(get(), get()) }
    viewModel { DownloadsViewModel(get(), get()) }
    viewModel { SettingsViewModel(get(), get(), get(), get(), get()) }
}

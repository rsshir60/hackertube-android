package org.hackertube.android.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import okhttp3.OkHttpClient
import org.hackertube.android.MainActivity
import org.hackertube.android.util.isYouTubeHost
import org.hackertube.extractor.OkHttpDownloader
import org.hackertube.extractor.YouTubeCookieJar
import org.koin.android.ext.android.inject

@UnstableApi
class HackerTubePlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val httpClient: OkHttpClient by inject()
    private val cookieJar: YouTubeCookieJar by inject()

    override fun onCreate() {
        super.onCreate()
        // Resolve YouTube/googlevideo cookies dynamically per network hop (including redirects)
        // using strict domain boundaries so cookies never leak to spoofed or third-party hosts.
        val playbackClient = httpClient.newBuilder()
            .addNetworkInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host.lowercase()
                val builder = req.newBuilder()
                if (isYouTubeHost(host)) {
                    builder.header("Referer", "https://www.youtube.com/")
                    builder.header("Origin", "https://www.youtube.com")
                    val cookie = cookieJar.buildHeader(req.header("Cookie"))
                    if (cookie.isNotBlank()) builder.header("Cookie", cookie) else builder.removeHeader("Cookie")
                } else {
                    builder.removeHeader("Cookie")
                    builder.removeHeader("Referer")
                    builder.removeHeader("Origin")
                }
                chain.proceed(builder.build())
            }
            .build()

        val okFactory = OkHttpDataSource.Factory(playbackClient)
            .setUserAgent(OkHttpDownloader.DEFAULT_USER_AGENT)
        val dataSourceFactory = DefaultDataSource.Factory(this, okFactory)
        val delegateFactory = DefaultMediaSourceFactory(dataSourceFactory)

        val mergingFactory = object : MediaSource.Factory {
            override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory {
                delegateFactory.setDrmSessionManagerProvider(drmSessionManagerProvider)
                return this
            }

            override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
                delegateFactory.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                return this
            }

            override fun getSupportedTypes(): IntArray = delegateFactory.supportedTypes

            override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                val extras = mediaItem.requestMetadata.extras
                val audioUrl = extras?.getString(EXTRA_AUDIO_URL)
                val videoSource = delegateFactory.createMediaSource(mediaItem)
                if (audioUrl.isNullOrBlank()) return videoSource
                val audioMime = extras.getString(EXTRA_AUDIO_MIME)
                val audioItem = MediaItem.Builder()
                    .setUri(audioUrl)
                    .apply { if (!audioMime.isNullOrBlank()) setMimeType(audioMime) }
                    .build()
                val audioSource = delegateFactory.createMediaSource(audioItem)
                return MergingMediaSource(videoSource, audioSource)
            }
        }

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mergingFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = mediaSession?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0 ||
            p.playbackState == Player.STATE_ENDED || p.playbackState == Player.STATE_IDLE
        ) {
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_AUDIO_URL = "hackertube_audio_url"
        const val EXTRA_AUDIO_MIME = "hackertube_audio_mime"
    }
}

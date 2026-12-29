package org.hackertube.android.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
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
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.hackertube.android.MainActivity
import org.hackertube.android.util.isYouTubeWebHost
import org.hackertube.extractor.OkHttpDownloader
import org.hackertube.extractor.YouTubeCookieJar
import org.koin.android.ext.android.inject

@UnstableApi
class HackerTubePlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val httpClient: OkHttpClient by inject()
    private val cookieJar: YouTubeCookieJar by inject()
    private val playerController: PlayerController by inject()

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val base = super.onConnect(session, controller)
            val cmds = base.availableSessionCommands.buildUpon()
                .add(CMD_SEEK_BACK_10)
                .add(CMD_SEEK_FWD_10)
                .add(CMD_QUEUE_PREV)
                .add(CMD_QUEUE_NEXT)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(cmds)
                .setAvailablePlayerCommands(base.availablePlayerCommands)
                .build()
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                if (item.localConfiguration != null) item
                else {
                    val uri = item.requestMetadata.mediaUri
                    if (uri != null) item.buildUpon().setUri(uri).build() else item
                }
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val resolved = mediaItems.map { item ->
                if (item.localConfiguration != null) item
                else {
                    val uri = item.requestMetadata.mediaUri
                    if (uri != null) item.buildUpon().setUri(uri).build() else item
                }
            }
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(resolved, startIndex, startPositionMs)
            )
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_SEEK_BACK_10 -> playerController.seekBy(-10_000L)
                ACTION_SEEK_FWD_10 -> playerController.seekBy(10_000L)
                ACTION_QUEUE_PREV -> playerController.playPreviousInQueue()
                ACTION_QUEUE_NEXT -> playerController.playNextInQueue()
                else -> return super.onCustomCommand(session, controller, customCommand, args)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Send YouTube Cookie/Referer/Origin only on youtube.com/youtu.be; strip them from
        // googlevideo.com CDN and all third-party hops so streams only carry User-Agent.
        val playbackClient = httpClient.newBuilder()
            .addNetworkInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host.lowercase()
                val builder = req.newBuilder()
                if (isYouTubeWebHost(host)) {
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
                    .setMediaId("${mediaItem.mediaId}_audio")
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

        val session = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .setCallback(sessionCallback)
            .setMediaButtonPreferences(buildNotificationButtons(hasQueue = false))
            .build()
        mediaSession = session

        serviceScope.launch {
            playerController.state
                .map { it.queue.size > 1 }
                .distinctUntilChanged()
                .collect { hasQueue ->
                    mediaSession?.setMediaButtonPreferences(buildNotificationButtons(hasQueue))
                }
        }
    }

    private fun buildNotificationButtons(hasQueue: Boolean): List<CommandButton> = buildList {
        if (hasQueue) {
            add(
                CommandButton.Builder(CommandButton.ICON_PREVIOUS)
                    .setDisplayName("Previous")
                    .setSessionCommand(CMD_QUEUE_PREV)
                    .build()
            )
        }
        add(
            CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10)
                .setDisplayName("Rewind 10s")
                .setSessionCommand(CMD_SEEK_BACK_10)
                .build()
        )
        add(
            CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_10)
                .setDisplayName("Forward 10s")
                .setSessionCommand(CMD_SEEK_FWD_10)
                .build()
        )
        if (hasQueue) {
            add(
                CommandButton.Builder(CommandButton.ICON_NEXT)
                    .setDisplayName("Next")
                    .setSessionCommand(CMD_QUEUE_NEXT)
                    .build()
            )
        }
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
        serviceScope.cancel()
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

        private const val ACTION_SEEK_BACK_10 = "org.hackertube.android.action.SEEK_BACK_10"
        private const val ACTION_SEEK_FWD_10 = "org.hackertube.android.action.SEEK_FWD_10"
        private const val ACTION_QUEUE_PREV = "org.hackertube.android.action.QUEUE_PREV"
        private const val ACTION_QUEUE_NEXT = "org.hackertube.android.action.QUEUE_NEXT"

        private val CMD_SEEK_BACK_10 = SessionCommand(ACTION_SEEK_BACK_10, Bundle.EMPTY)
        private val CMD_SEEK_FWD_10 = SessionCommand(ACTION_SEEK_FWD_10, Bundle.EMPTY)
        private val CMD_QUEUE_PREV = SessionCommand(ACTION_QUEUE_PREV, Bundle.EMPTY)
        private val CMD_QUEUE_NEXT = SessionCommand(ACTION_QUEUE_NEXT, Bundle.EMPTY)
    }
}

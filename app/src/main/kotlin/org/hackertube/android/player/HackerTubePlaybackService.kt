package org.hackertube.android.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import okhttp3.OkHttpClient
import org.hackertube.android.HackerTubeApp
import org.hackertube.android.MainActivity
import org.hackertube.android.R
import org.hackertube.extractor.OkHttpDownloader
import org.koin.android.ext.android.inject

@UnstableApi
class HackerTubePlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val playerController: PlayerController by inject()
    private val httpClient: OkHttpClient by inject()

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
            val playerCmds = base.availablePlayerCommands.buildUpon()
                .add(Player.COMMAND_PLAY_PAUSE)
                .add(Player.COMMAND_STOP)
                .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_BACK)
                .add(Player.COMMAND_SEEK_FORWARD)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(cmds)
                .setAvailablePlayerCommands(playerCmds)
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
        // Explicit notification provider using our IMPORTANCE_LOW playback channel and monochrome H icon.
        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(HackerTubeApp.CH_PLAYBACK)
            .setChannelName(R.string.channel_playback_name)
            .setNotificationId(NOTIFICATION_ID)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_notification)
        setMediaNotificationProvider(notificationProvider)

        // Wrap shared ExoPlayer so SystemUI / lockscreen / headset Prev/Next/Seek commands route to PlayerController queue.
        val basePlayer = playerController.getOrCreatePlayer()
        val sessionPlayer = object : ForwardingPlayer(basePlayer) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(COMMAND_PLAY_PAUSE)
                    .add(COMMAND_STOP)
                    .add(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    .add(COMMAND_SEEK_TO_PREVIOUS)
                    .add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .add(COMMAND_SEEK_TO_NEXT)
                    .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(COMMAND_SEEK_BACK)
                    .add(COMMAND_SEEK_FORWARD)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean = when (command) {
                COMMAND_PLAY_PAUSE,
                COMMAND_STOP,
                COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                COMMAND_SEEK_TO_PREVIOUS,
                COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                COMMAND_SEEK_TO_NEXT,
                COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                COMMAND_SEEK_BACK,
                COMMAND_SEEK_FORWARD -> true
                else -> super.isCommandAvailable(command)
            }

            override fun seekToPrevious() {
                playerController.playPreviousInQueue()
            }

            override fun seekToPreviousMediaItem() {
                playerController.playPreviousInQueue()
            }

            override fun seekToNext() {
                playerController.playNextInQueue()
            }

            override fun seekToNextMediaItem() {
                playerController.playNextInQueue()
            }

            override fun seekBack() {
                playerController.seekBy(-10_000L)
            }

            override fun seekForward() {
                playerController.seekBy(10_000L)
            }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val artDataSourceFactory = OkHttpDataSource.Factory(httpClient)
            .setUserAgent(OkHttpDownloader.DEFAULT_USER_AGENT)
        val bitmapLoader = CacheBitmapLoader(
            DataSourceBitmapLoader.Builder(this)
                .setDataSourceFactory(artDataSourceFactory)
                .build()
        )

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivity)
            .setCallback(sessionCallback)
            .setBitmapLoader(bitmapLoader)
            .setMediaButtonPreferences(buildNotificationButtons())
            .build()
    }

    private fun buildNotificationButtons(): List<CommandButton> = listOf(
        CommandButton.Builder(CommandButton.ICON_PREVIOUS)
            .setDisplayName("Previous")
            .setSessionCommand(CMD_QUEUE_PREV)
            .setSlots(CommandButton.SLOT_BACK)
            .build(),
        CommandButton.Builder(CommandButton.ICON_NEXT)
            .setDisplayName("Next")
            .setSessionCommand(CMD_QUEUE_NEXT)
            .setSlots(CommandButton.SLOT_FORWARD)
            .build(),
        CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10)
            .setDisplayName("Rewind 10s")
            .setSessionCommand(CMD_SEEK_BACK_10)
            .setSlots(CommandButton.SLOT_BACK_SECONDARY)
            .build(),
        CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_10)
            .setDisplayName("Forward 10s")
            .setSessionCommand(CMD_SEEK_FWD_10)
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY)
            .build()
    )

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
        // Do NOT release ExoPlayer here: PlayerController owns the shared in-process instance.
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_AUDIO_URL = "hackertube_audio_url"
        const val EXTRA_AUDIO_MIME = "hackertube_audio_mime"

        private const val NOTIFICATION_ID = 1001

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

package org.hackertube.android.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.hackertube.android.util.clampPipAspectRatio
import org.hackertube.android.util.isYouTubeWebHost
import org.hackertube.data.db.DownloadDao
import org.hackertube.data.repository.CatalogRepository
import org.hackertube.data.repository.LibraryRepository
import org.hackertube.data.settings.SettingsStore
import org.hackertube.extractor.ExtractedStreamInfo
import org.hackertube.extractor.ExtractionResult
import org.hackertube.extractor.OkHttpDownloader
import org.hackertube.extractor.StreamTrack
import org.hackertube.extractor.SubtitleTrack
import org.hackertube.extractor.VideoChapter
import org.hackertube.extractor.VideoExtractor
import org.hackertube.extractor.YouTubeCookieJar
import org.hackertube.sponsorblock.PlaybackSkipCommand
import org.hackertube.sponsorblock.SponsorBlockClient
import org.hackertube.sponsorblock.SponsorBlockPlaybackController
import org.hackertube.sponsorblock.SponsorSegment

data class ActiveQueueItem(
    val vid: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String
)

data class PlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L
)

data class PlaybackCandidate(
    val uri: String,
    val mimeType: String?,
    val qualityLabel: String,
    val audioOverlayUrl: String? = null,
    val audioOverlayMime: String? = null,
    val preferredAudioLanguage: String? = null
)

data class PlayerUiState(
    val currentVid: String? = null,
    val title: String = "",
    val channel: String = "",
    val thumbnailUrl: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val loadingStage: String? = null,
    val isPlayingOffline: Boolean = false,
    val audioOnly: Boolean = false,
    val videoAspectRatio: Float = 16f / 9f,
    val playbackSpeed: Float = 1.0f,
    val selectedQualityLabel: String = "Auto",
    val activeSubtitleTag: String? = null,
    val audioTracks: List<StreamTrack> = emptyList(),
    val selectedAudioTrackKey: String? = null,
    val selectedAudioTrackLabel: String? = null,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val activeManualSkipSegment: SponsorSegment? = null,
    val undoSkipBanner: Pair<String, Long>? = null, // label, returnPosMs
    val mutedBySponsorBlock: Boolean = false,
    val chapters: List<VideoChapter> = emptyList(),
    val queue: List<ActiveQueueItem> = emptyList(),
    val queueIndex: Int = -1,
    val error: String? = null,
    val captchaUrl: String? = null
)

enum class VideoScaleMode(
    val shortLabel: String,
    val label: String,
    val forcedAspectRatio: Float? = null
) {
    FIT("FIT", "Fit"),
    CROP("CROP", "Crop"),
    STRETCH("FILL", "Stretch"),
    FIT_WIDTH("WIDTH", "Fit width"),
    FIT_HEIGHT("HEIGHT", "Fit height"),
    CENTER("1:1", "Center (original)"),
    RATIO_16_9("16:9", "16:9", forcedAspectRatio = 16f / 9f),
    RATIO_4_3("4:3", "4:3", forcedAspectRatio = 4f / 3f);

    fun next(): VideoScaleMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromName(name: String?): VideoScaleMode =
            entries.firstOrNull { it.name == name } ?: FIT
    }
}

@UnstableApi
class PlayerController(
    private val context: Context,
    private val extractor: VideoExtractor,
    private val sponsorBlockClient: SponsorBlockClient,
    private val catalogRepo: CatalogRepository,
    private val libraryRepo: LibraryRepository,
    private val downloadDao: DownloadDao,
    private val settingsStore: SettingsStore,
    private val httpClient: OkHttpClient,
    private val cookieJar: YouTubeCookieJar
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sbController = SponsorBlockPlaybackController()
    private var exoPlayer: ExoPlayer? = null
    private var serviceStarted = false
    private var tickerJob: Job? = null
    private var loadJob: Job? = null
    private var sponsorJob: Job? = null
    private var undoClearJob: Job? = null
    private var resumeWriteCounter = 0
    private var savedVolumeBeforeMute = 1.0f
    private var urlRefreshedForCurrentVideo = false
    private var playbackCandidates: List<PlaybackCandidate> = emptyList()
    private var candidateIndex = 0
    private var lastPlaybackSpeed = 1.0f
    private var lastMaxHeight = 0
    private var activeSubtitleUrl: String? = null
    private var activeSubtitleLang: String? = null
    private var activeSubtitleExt: String? = null
    private var lastBufferingCheckPos = -1L
    private var bufferingStallTicks = 0
    private var lastStreamInfo: ExtractedStreamInfo? = null
    private var lastUndoneUuid: String? = null
    private var loadedMediaVid: String? = null
    private var activeSubtitleTrack: SubtitleTrack? = null
    private var activePreferredHeight: Int? = null
    private var activeAudioTrack: StreamTrack? = null

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    // Separate high-frequency flow so 200ms ticks only recompose seekbar/time/mini-bar.
    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    // Reactive player handle backed directly by an in-process ExoPlayer (0 ms attach, zero Binder stall).
    private val _playerFlow = MutableStateFlow<Player?>(null)
    val playerFlow: StateFlow<Player?> = _playerFlow.asStateFlow()

    val playerOrNull: Player?
        get() = exoPlayer

    fun getOrCreatePlayer(): ExoPlayer {
        exoPlayer?.let {
            if (tickerJob?.isActive != true) startTicker()
            return it
        }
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
        val dataSourceFactory = DefaultDataSource.Factory(context, okFactory)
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
                val audioUrl = extras?.getString(HackerTubePlaybackService.EXTRA_AUDIO_URL)
                val videoSource = delegateFactory.createMediaSource(mediaItem)
                if (audioUrl.isNullOrBlank()) return videoSource
                val audioMime = extras.getString(HackerTubePlaybackService.EXTRA_AUDIO_MIME)
                val audioItem = MediaItem.Builder()
                    .setMediaId("${mediaItem.mediaId}_audio")
                    .setUri(audioUrl)
                    .apply { if (!audioMime.isNullOrBlank()) setMimeType(audioMime) }
                    .build()
                val audioSource = delegateFactory.createMediaSource(audioItem)
                return MergingMediaSource(videoSource, audioSource)
            }
        }

        val player = ExoPlayer.Builder(context)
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
        player.addListener(playerListener)
        exoPlayer = player
        _playerFlow.value = player
        startTicker()
        return player
    }

    fun ensureConnected(onReady: ((ExoPlayer) -> Unit)? = null) {
        scope.launch {
            val player = getOrCreatePlayer()
            onReady?.invoke(player)
        }
    }

    private fun startPlaybackServiceSafely() {
        if (serviceStarted) return
        val intent = Intent(context, HackerTubePlaybackService::class.java)
        // Use startService (never startForegroundService) so Android 12-16 cannot crash with
        // ForegroundServiceDidNotStartInTimeException when playback buffers/errors within 5s;
        // Media3 MediaSessionService promotes itself to foreground once active playback begins.
        try {
            context.startService(intent)
            serviceStarted = true
        } catch (_: IllegalStateException) {
        } catch (_: SecurityException) {
        }
    }

    private fun stopPlaybackServiceSafely() {
        if (!serviceStarted) return
        serviceStarted = false
        try {
            context.stopService(Intent(context, HackerTubePlaybackService::class.java))
        } catch (_: Exception) {
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.value = _state.value.copy(isPlaying = isPlaying)
            if (isPlaying) {
                resetStallWatchdog()
                startPlaybackServiceSafely()
            } else {
                persistResume()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _state.value = _state.value.copy(
                        isBuffering = true,
                        loadingStage = _state.value.loadingStage ?: "Buffering…"
                    )
                }
                Player.STATE_READY -> {
                    resetStallWatchdog()
                    urlRefreshedForCurrentVideo = false
                    startPlaybackServiceSafely()
                    val dur = exoPlayer?.duration?.coerceAtLeast(0L) ?: 0L
                    val nextProg = _progress.value.copy(durationMs = dur)
                    if (nextProg != _progress.value) _progress.value = nextProg
                    _state.value = _state.value.copy(
                        isBuffering = false,
                        loadingStage = null,
                        error = null
                    )
                }
                Player.STATE_ENDED -> {
                    resetStallWatchdog()
                    _state.value = _state.value.copy(isBuffering = false, loadingStage = null)
                    playNextInQueue()
                }
                Player.STATE_IDLE -> {
                    resetStallWatchdog()
                    if (_state.value.error != null || loadedMediaVid == null) {
                        _state.value = _state.value.copy(isBuffering = false, loadingStage = null)
                    }
                }
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                val ratio = clampPipAspectRatio(videoSize.width, videoSize.height)
                if (kotlin.math.abs(_state.value.videoAspectRatio - ratio) > 0.01f) {
                    _state.value = _state.value.copy(videoAspectRatio = ratio)
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            resetStallWatchdog()
            val httpErr = generateSequence(error.cause) { it.cause }
                .take(8)
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                .firstOrNull()
            val is403 = httpErr?.responseCode == 403
            val vid = loadedMediaVid ?: _state.value.currentVid
            val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _progress.value.positionMs

            // Refresh expired signed URLs once on HTTP 403 before walking backup candidates.
            if (is403 && vid != null && !urlRefreshedForCurrentVideo && !_state.value.isPlayingOffline) {
                urlRefreshedForCurrentVideo = true
                val snapTitle = _state.value.title
                val snapChannel = _state.value.channel
                val snapThumb = _state.value.thumbnailUrl
                val snapAudioOnly = _state.value.audioOnly
                val snapHeight = activePreferredHeight
                val snapSub = activeSubtitleTrack
                val snapAudio = activeAudioTrack
                _state.value = _state.value.copy(
                    isBuffering = true,
                    loadingStage = "Refreshing stream URL…",
                    error = null
                )
                scope.launch {
                    extractor.invalidate(vid)
                    if (_state.value.currentVid == vid) {
                        loadAndPlay(
                            vid = vid,
                            title = snapTitle,
                            channel = snapChannel,
                            thumbnailUrl = snapThumb,
                            startPositionMs = pos,
                            bypassCache = true,
                            audioOnly = snapAudioOnly,
                            preferredQualityHeight = snapHeight,
                            subtitleTrack = snapSub,
                            audioTrack = snapAudio
                        )
                    }
                }
                return
            }

            if (tryNextCandidate(pos)) return

            _state.value = _state.value.copy(
                isBuffering = false,
                loadingStage = null,
                error = error.localizedMessage ?: "Playback failed"
            )
        }
    }

    private fun tryNextCandidate(resumeMs: Long): Boolean {
        if (_state.value.isPlayingOffline) return false
        val vid = loadedMediaVid ?: _state.value.currentVid ?: return false
        val nextIdx = candidateIndex + 1
        if (nextIdx !in playbackCandidates.indices) return false
        candidateIndex = nextIdx
        val next = playbackCandidates[nextIdx]
        resetStallWatchdog()
        _state.value = _state.value.copy(
            isBuffering = true,
            loadingStage = "Trying backup stream (${nextIdx + 1}/${playbackCandidates.size})…",
            error = null
        )
        val item = buildMediaItem(
            vid = vid,
            uri = Uri.parse(next.uri),
            mimeType = next.mimeType,
            title = _state.value.title,
            channel = _state.value.channel,
            thumb = _state.value.thumbnailUrl,
            subtitleUri = activeSubtitleUrl?.let(Uri::parse),
            subtitleLang = activeSubtitleLang,
            subtitleExt = activeSubtitleExt,
            audioOverlayUrl = next.audioOverlayUrl,
            audioOverlayMime = next.audioOverlayMime
        )
        setMediaAndStart(
            vid = vid,
            item = item,
            resumeMs = resumeMs,
            speed = lastPlaybackSpeed,
            offline = false,
            qualityLabel = next.qualityLabel,
            maxHeight = lastMaxHeight,
            preferredAudioLanguage = next.preferredAudioLanguage
        )
        return true
    }

    private fun resetStallWatchdog() {
        lastBufferingCheckPos = -1L
        bufferingStallTicks = 0
    }

    fun playQueue(items: List<ActiveQueueItem>, startIndex: Int, audioOnly: Boolean = false) {
        if (items.isEmpty()) return
        val idx = startIndex.coerceIn(0, items.lastIndex)
        val item = items[idx]
        if (loadedMediaVid != null && loadedMediaVid != item.vid) {
            persistResume()
        }
        restoreVolumeIfMuted()
        sbController.reset()
        lastUndoneUuid = null
        undoClearJob?.cancel()
        sponsorJob?.cancel()
        resetStallWatchdog()
        urlRefreshedForCurrentVideo = false
        playbackCandidates = emptyList()
        candidateIndex = 0
        activePreferredHeight = null
        activeSubtitleTrack = null
        activeAudioTrack = null
        // Set currentVid synchronously so WatchScreen doesn't race and double-load.
        _state.value = _state.value.copy(
            currentVid = item.vid,
            title = item.title,
            channel = item.channel,
            thumbnailUrl = item.thumbnailUrl,
            audioOnly = audioOnly,
            queue = items,
            queueIndex = idx,
            isBuffering = true,
            loadingStage = "Extracting stream…",
            audioTracks = emptyList(),
            selectedAudioTrackKey = null,
            selectedAudioTrackLabel = null,
            sponsorSegments = emptyList(),
            chapters = emptyList(),
            activeManualSkipSegment = null,
            undoSkipBanner = null,
            mutedBySponsorBlock = false,
            error = null,
            captchaUrl = null
        )
        loadJob?.cancel()
        loadJob = scope.launch {
            loadAndPlayInternal(item.vid, item.title, item.channel, item.thumbnailUrl, audioOnly = audioOnly)
        }
    }

    suspend fun loadAndPlay(
        vid: String,
        title: String,
        channel: String,
        thumbnailUrl: String,
        startPositionMs: Long? = null,
        bypassCache: Boolean = false,
        audioOnly: Boolean = false,
        preferredQualityHeight: Int? = null,
        subtitleTrack: SubtitleTrack? = null,
        audioTrack: StreamTrack? = null
    ) {
        // Persist previous video's position before switching currentVid.
        val prevVid = loadedMediaVid
        if (prevVid != null && prevVid != vid) {
            persistResume()
        }
        val isNewVideo = prevVid != vid
        if (!bypassCache && isNewVideo) {
            urlRefreshedForCurrentVideo = false
        }
        resetStallWatchdog()
        playbackCandidates = emptyList()
        candidateIndex = 0
        activePreferredHeight = preferredQualityHeight
        activeSubtitleTrack = subtitleTrack
        activeAudioTrack = audioTrack
        // Update currentVid synchronously before any suspension to prevent WatchScreen double-loads.
        restoreVolumeIfMuted()
        sbController.reset()
        lastUndoneUuid = null
        undoClearJob?.cancel()
        loadJob?.cancel()
        sponsorJob?.cancel()

        _state.value = _state.value.copy(
            currentVid = vid,
            title = title,
            channel = channel,
            thumbnailUrl = thumbnailUrl,
            isBuffering = true,
            loadingStage = if (bypassCache) "Refreshing stream…" else "Extracting stream…",
            audioOnly = audioOnly,
            error = null,
            captchaUrl = null,
            audioTracks = if (isNewVideo) emptyList() else _state.value.audioTracks,
            selectedAudioTrackKey = audioTrack?.let(::audioTrackKey),
            selectedAudioTrackLabel = audioTrack?.let(::audioTrackLabel),
            sponsorSegments = if (isNewVideo) emptyList() else _state.value.sponsorSegments,
            chapters = if (isNewVideo) emptyList() else _state.value.chapters,
            activeManualSkipSegment = null,
            undoSkipBanner = null,
            mutedBySponsorBlock = false
        )

        loadAndPlayInternal(
            vid = vid,
            title = title,
            channel = channel,
            thumbnailUrl = thumbnailUrl,
            startPositionMs = startPositionMs,
            bypassCache = bypassCache,
            audioOnly = audioOnly,
            preferredQualityHeight = preferredQualityHeight,
            subtitleTrack = subtitleTrack,
            audioTrack = audioTrack
        )
    }

    private suspend fun loadAndPlayInternal(
        vid: String,
        title: String,
        channel: String,
        thumbnailUrl: String,
        startPositionMs: Long? = null,
        bypassCache: Boolean = false,
        audioOnly: Boolean = false,
        preferredQualityHeight: Int? = null,
        subtitleTrack: SubtitleTrack? = null,
        audioTrack: StreamTrack? = null
    ) {
        val settings = settingsStore.current()
        if (_state.value.currentVid != vid) return
        val resumeMs = startPositionMs ?: if (settings.rememberResumePosition) {
            libraryRepo.getState(vid)?.resumePositionMs ?: 0L
        } else 0L
        if (_state.value.currentVid != vid) return

        // Load SponsorBlock segments in parallel (cached fallback works offline).
        sponsorJob?.cancel()
        sponsorJob = scope.launch {
            val cached = catalogRepo.getCachedSponsorSegments(vid)
            if (_state.value.currentVid == vid && !cached.isNullOrEmpty()) {
                _state.value = _state.value.copy(sponsorSegments = cached)
            }
            if (settings.sponsorBlockEnabled) {
                val fresh = sponsorBlockClient.fetchSegments(
                    videoId = vid,
                    categories = settings.sponsorBlockCategoryActions.keys,
                    baseUrl = settings.sponsorBlockMirrorUrl
                )
                if (_state.value.currentVid == vid && (fresh.isNotEmpty() || cached == null)) {
                    _state.value = _state.value.copy(sponsorSegments = fresh)
                    catalogRepo.cacheSponsorSegments(vid, fresh)
                }
            }
        }

        // Prefer completed local download for instant zero-data offline playback (verify URI still exists).
        val offline = downloadDao.getCompletedForVideo(vid)
        val offlineUri = offline?.localUri?.let(Uri::parse)
        val offlineReadable = offlineUri != null && withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openAssetFileDescriptor(offlineUri, "r")?.use { true } ?: false
            } catch (_: Exception) {
                false
            }
        }
        if (_state.value.currentVid != vid) return
        if (offline != null && offlineUri != null && offlineReadable) {
            val offlineMime = when (offline.container.lowercase()) {
                "m4a" -> MimeTypes.AUDIO_MP4
                "webm" -> if (offline.mode == "AUDIO") MimeTypes.AUDIO_WEBM else MimeTypes.VIDEO_WEBM
                "mp4" -> MimeTypes.VIDEO_MP4
                else -> null
            }
            val subUri = offline.subtitleLocalUri?.let(Uri::parse)
            val subExt = offline.subtitleLocalUri?.substringAfterLast('.', "")
            val mediaItem = buildMediaItem(
                vid = vid,
                uri = offlineUri,
                mimeType = offlineMime,
                title = title,
                channel = channel,
                thumb = thumbnailUrl,
                subtitleUri = subUri,
                subtitleLang = offline.subtitleLang,
                subtitleExt = subExt
            )
            setMediaAndStart(
                vid = vid,
                item = mediaItem,
                resumeMs = resumeMs,
                speed = settings.defaultPlaybackSpeed,
                offline = true,
                qualityLabel = "Offline ${offline.qualityLabel}",
                maxHeight = 0
            )
            libraryRepo.markWatched(vid)
            return
        }

        when (val result = extractor.fetchStream(vid, bypassCache = bypassCache)) {
            is ExtractionResult.CaptchaRequired -> {
                if (_state.value.currentVid == vid) {
                    _state.value = _state.value.copy(isBuffering = false, loadingStage = null, captchaUrl = result.url)
                }
            }
            is ExtractionResult.RateLimited -> {
                if (_state.value.currentVid == vid) {
                    _state.value = _state.value.copy(isBuffering = false, loadingStage = null, error = result.message)
                }
            }
            is ExtractionResult.Unavailable -> {
                if (_state.value.currentVid == vid) {
                    _state.value = _state.value.copy(isBuffering = false, loadingStage = null, error = result.reason)
                }
            }
            is ExtractionResult.NetworkError -> {
                if (_state.value.currentVid == vid) {
                    _state.value = _state.value.copy(isBuffering = false, loadingStage = null, error = result.message)
                }
            }
            is ExtractionResult.Success -> {
                if (_state.value.currentVid != vid) return
                val info = result.data
                lastStreamInfo = info
                scope.launch {
                    catalogRepo.enrichStatsFromExtractor(
                        vid = vid,
                        durationS = info.durationSeconds,
                        views = info.viewCount,
                        likes = info.likeCount ?: 0L,
                        published = info.uploadDate.orEmpty()
                    )
                }

                val maxH = preferredQualityHeight ?: settings.defaultMaxHeight
                val audioOptions = extractor.listAudioLanguageOptions(info)
                val matchedAudio = audioTrack?.let { wanted ->
                    val wantedKey = audioTrackKey(wanted)
                    audioOptions.firstOrNull { audioTrackKey(it) == wantedKey } ?: wanted
                }
                val candidates = buildPlaybackCandidates(
                    info = info,
                    audioOnly = audioOnly,
                    maxHeight = maxH,
                    preferredCodec = settings.preferredCodec,
                    activeAudioTrack = matchedAudio,
                    defaultAudio = extractor.selectBestAudio(info, preferM4a = true)
                )
                if (candidates.isEmpty()) {
                    _state.value = _state.value.copy(
                        isBuffering = false,
                        loadingStage = null,
                        error = "No playable stream URLs returned"
                    )
                    return
                }

                playbackCandidates = candidates
                candidateIndex = 0
                val source = candidates.first()
                lastPlaybackSpeed = settings.defaultPlaybackSpeed
                lastMaxHeight = if (audioOnly) 0 else maxH
                activeSubtitleUrl = subtitleTrack?.url?.takeIf { it.isNotBlank() }
                activeSubtitleLang = subtitleTrack?.languageTag
                activeSubtitleExt = subtitleTrack?.extension

                val mediaItem = buildMediaItem(
                    vid = vid,
                    uri = Uri.parse(source.uri),
                    mimeType = source.mimeType,
                    title = info.title.ifBlank { title },
                    channel = info.uploader.ifBlank { channel },
                    thumb = thumbnailUrl.ifBlank { info.thumbnailUrl },
                    subtitleUri = activeSubtitleUrl?.let(Uri::parse),
                    subtitleLang = activeSubtitleLang,
                    subtitleExt = activeSubtitleExt,
                    audioOverlayUrl = source.audioOverlayUrl,
                    audioOverlayMime = source.audioOverlayMime
                )
                _state.value = _state.value.copy(
                    title = info.title.ifBlank { title },
                    channel = info.uploader.ifBlank { channel },
                    chapters = info.chapters,
                    loadingStage = "Loading stream…",
                    activeSubtitleTag = subtitleTrack?.languageTag,
                    audioTracks = audioOptions,
                    selectedAudioTrackKey = matchedAudio?.let(::audioTrackKey),
                    selectedAudioTrackLabel = matchedAudio?.let(::audioTrackLabel)
                )
                setMediaAndStart(
                    vid = vid,
                    item = mediaItem,
                    resumeMs = resumeMs,
                    speed = settings.defaultPlaybackSpeed,
                    offline = false,
                    qualityLabel = source.qualityLabel,
                    maxHeight = lastMaxHeight,
                    preferredAudioLanguage = source.preferredAudioLanguage
                )
                libraryRepo.markWatched(vid, info.durationSeconds * 1000L)
            }
        }
    }

    private fun resolveSubtitleMime(uri: Uri, extension: String?): String {
        val ext = extension?.lowercase()?.trimStart('.').orEmpty()
        val raw = uri.toString().lowercase()
        return when {
            ext == "vtt" || ext == "webvtt" || ".vtt" in raw || "fmt=vtt" in raw -> MimeTypes.TEXT_VTT
            ext == "srt" || ".srt" in raw || "fmt=srt" in raw -> MimeTypes.APPLICATION_SUBRIP
            ext == "ttml" || ext == "xml" || ext == "srv3" || ".ttml" in raw || "fmt=ttml" in raw || "fmt=srv3" in raw -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.TEXT_VTT
        }
    }

    private fun buildMediaItem(
        vid: String,
        uri: Uri,
        mimeType: String?,
        title: String,
        channel: String,
        thumb: String,
        subtitleUri: Uri?,
        subtitleLang: String?,
        subtitleExt: String? = null,
        audioOverlayUrl: String? = null,
        audioOverlayMime: String? = null
    ): MediaItem {
        val displayTitle = title.ifBlank { vid }
        val displayArtist = channel.ifBlank { "HackerTube" }
        val artworkUrl = thumb.ifBlank { "https://i.ytimg.com/vi/$vid/hq2.jpg" }
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(displayTitle)
            .setDisplayTitle(displayTitle)
            .setArtist(displayArtist)
            .setSubtitle(displayArtist)
            .setArtworkUri(Uri.parse(artworkUrl))

        val reqMetaBuilder = MediaItem.RequestMetadata.Builder().setMediaUri(uri)
        if (!audioOverlayUrl.isNullOrBlank()) {
            val extras = Bundle().apply {
                putString(HackerTubePlaybackService.EXTRA_AUDIO_URL, audioOverlayUrl)
                if (!audioOverlayMime.isNullOrBlank()) {
                    putString(HackerTubePlaybackService.EXTRA_AUDIO_MIME, audioOverlayMime)
                }
            }
            reqMetaBuilder.setExtras(extras)
        }

        val builder = MediaItem.Builder()
            .setMediaId(vid)
            .setUri(uri)
            .setMediaMetadata(metadataBuilder.build())
            .setRequestMetadata(reqMetaBuilder.build())
        if (!mimeType.isNullOrBlank()) builder.setMimeType(mimeType)
        if (subtitleUri != null && subtitleUri.toString().isNotBlank()) {
            val subMime = resolveSubtitleMime(subtitleUri, subtitleExt)
            builder.setSubtitleConfigurations(
                listOf(
                    MediaItem.SubtitleConfiguration.Builder(subtitleUri)
                        .setMimeType(subMime)
                        .setLanguage(subtitleLang ?: "en")
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build()
                )
            )
        }
        return builder.build()
    }

    private fun applyTrackSelectionParams(ctrl: ExoPlayer, maxHeight: Int, preferredAudioLanguage: String?) {
        val params = ctrl.trackSelectionParameters.buildUpon().apply {
            if (maxHeight > 0) {
                setMaxVideoSize(Int.MAX_VALUE, maxHeight)
            } else {
                clearVideoSizeConstraints()
            }
            if (!preferredAudioLanguage.isNullOrBlank()) {
                setPreferredAudioLanguage(preferredAudioLanguage)
            } else {
                setPreferredAudioLanguage(null)
            }
        }.build()
        ctrl.trackSelectionParameters = params
    }

    private fun setMediaAndStart(
        vid: String,
        item: MediaItem,
        resumeMs: Long,
        speed: Float,
        offline: Boolean,
        qualityLabel: String,
        maxHeight: Int,
        preferredAudioLanguage: String? = null
    ) {
        if (_state.value.currentVid != vid) return
        val ctrl = getOrCreatePlayer()
        loadedMediaVid = vid
        applyTrackSelectionParams(ctrl, maxHeight, preferredAudioLanguage)
        ctrl.setMediaItem(item, resumeMs.coerceAtLeast(0L))
        ctrl.setPlaybackSpeed(speed)
        ctrl.prepare()
        ctrl.playWhenReady = true
        startPlaybackServiceSafely()
        _state.value = _state.value.copy(
            isPlayingOffline = offline,
            selectedQualityLabel = qualityLabel,
            playbackSpeed = speed
        )
    }

    private fun restoreVolumeIfMuted() {
        if (_state.value.mutedBySponsorBlock) {
            exoPlayer?.volume = savedVolumeBeforeMute
            _state.value = _state.value.copy(mutedBySponsorBlock = false)
        }
    }

    fun dismissCaptcha() {
        _state.value = _state.value.copy(captchaUrl = null)
    }

    fun reportPlaybackError(message: String) {
        resetStallWatchdog()
        _state.value = _state.value.copy(
            isBuffering = false,
            loadingStage = null,
            error = message
        )
    }

    fun togglePlayPause() {
        exoPlayer?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        exoPlayer?.seekTo(clamped)
        _progress.value = _progress.value.copy(positionMs = clamped)
    }

    fun seekBy(deltaMs: Long) {
        val ctrl = exoPlayer ?: return
        val target = (ctrl.currentPosition + deltaMs).coerceIn(0L, ctrl.duration.coerceAtLeast(0L))
        ctrl.seekTo(target)
    }

    fun setSpeed(speed: Float) {
        exoPlayer?.setPlaybackSpeed(speed)
        _state.value = _state.value.copy(playbackSpeed = speed)
    }

    fun switchQuality(height: Int) {
        val info = lastStreamInfo ?: return
        val vid = _state.value.currentVid ?: return
        if (_state.value.isPlayingOffline) return
        val pos = exoPlayer?.currentPosition ?: 0L
        val sub = activeSubtitleTrack
        val audio = activeAudioTrack
        loadJob?.cancel()
        loadJob = scope.launch {
            loadAndPlay(
                vid = vid,
                title = info.title.ifBlank { _state.value.title },
                channel = info.uploader.ifBlank { _state.value.channel },
                thumbnailUrl = _state.value.thumbnailUrl,
                startPositionMs = pos,
                preferredQualityHeight = height,
                audioOnly = false,
                subtitleTrack = sub,
                audioTrack = audio
            )
        }
    }

    fun toggleAudioOnly() {
        val vid = _state.value.currentVid ?: return
        val pos = exoPlayer?.currentPosition ?: 0L
        val nextAudioOnly = !_state.value.audioOnly
        val height = activePreferredHeight
        val sub = activeSubtitleTrack
        val audio = activeAudioTrack
        loadJob?.cancel()
        loadJob = scope.launch {
            loadAndPlay(
                vid = vid,
                title = _state.value.title,
                channel = _state.value.channel,
                thumbnailUrl = _state.value.thumbnailUrl,
                startPositionMs = pos,
                audioOnly = nextAudioOnly,
                preferredQualityHeight = height,
                subtitleTrack = sub,
                audioTrack = audio
            )
        }
    }

    fun selectSubtitle(track: SubtitleTrack?) {
        val vid = _state.value.currentVid ?: return
        val pos = exoPlayer?.currentPosition ?: 0L
        val audioOnly = _state.value.audioOnly
        val height = activePreferredHeight
        val audio = activeAudioTrack
        loadJob?.cancel()
        loadJob = scope.launch {
            loadAndPlay(
                vid = vid,
                title = _state.value.title,
                channel = _state.value.channel,
                thumbnailUrl = _state.value.thumbnailUrl,
                startPositionMs = pos,
                audioOnly = audioOnly,
                preferredQualityHeight = height,
                subtitleTrack = track,
                audioTrack = audio
            )
        }
    }

    fun selectAudioTrack(track: StreamTrack?) {
        val vid = _state.value.currentVid ?: return
        if (_state.value.isPlayingOffline) return
        val pos = exoPlayer?.currentPosition ?: 0L
        val audioOnly = _state.value.audioOnly
        val height = activePreferredHeight
        val sub = activeSubtitleTrack
        loadJob?.cancel()
        loadJob = scope.launch {
            loadAndPlay(
                vid = vid,
                title = _state.value.title,
                channel = _state.value.channel,
                thumbnailUrl = _state.value.thumbnailUrl,
                startPositionMs = pos,
                audioOnly = audioOnly,
                preferredQualityHeight = height,
                subtitleTrack = sub,
                audioTrack = track
            )
        }
    }

    fun skipActiveSegment() {
        val seg = _state.value.activeManualSkipSegment ?: return
        sbController.suppressSegment(seg.uuid)
        seekTo(seg.endMs)
        _state.value = _state.value.copy(activeManualSkipSegment = null)
    }

    fun undoLastAutoSkip() {
        val banner = _state.value.undoSkipBanner ?: return
        lastUndoneUuid?.let { sbController.suppressSegment(it) }
        undoClearJob?.cancel()
        seekTo(banner.second)
        _state.value = _state.value.copy(undoSkipBanner = null)
    }

    fun playNextInQueue() {
        val q = _state.value.queue
        val next = _state.value.queueIndex + 1
        if (next in q.indices) {
            playQueue(q, next, _state.value.audioOnly)
        }
    }

    fun playPreviousInQueue() {
        val pos = exoPlayer?.currentPosition ?: _progress.value.positionMs
        if (pos > 4_000L) {
            seekTo(0L)
            return
        }
        val q = _state.value.queue
        val prev = _state.value.queueIndex - 1
        if (prev in q.indices) {
            playQueue(q, prev, _state.value.audioOnly)
        } else {
            seekTo(0L)
        }
    }

    fun dismissMiniPlayer() {
        persistResume()
        loadJob?.cancel()
        sponsorJob?.cancel()
        undoClearJob?.cancel()
        restoreVolumeIfMuted()
        sbController.reset()
        resetStallWatchdog()
        playbackCandidates = emptyList()
        candidateIndex = 0
        urlRefreshedForCurrentVideo = false
        activeSubtitleUrl = null
        activeSubtitleLang = null
        activeSubtitleExt = null
        loadedMediaVid = null
        activePreferredHeight = null
        activeSubtitleTrack = null
        activeAudioTrack = null
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        stopPlaybackServiceSafely()
        _progress.value = PlaybackProgress()
        _state.value = PlayerUiState()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val ctrl = exoPlayer
                if (ctrl != null && _state.value.currentVid != null) {
                    val pos = ctrl.currentPosition.coerceAtLeast(0L)
                    val dur = ctrl.duration.coerceAtLeast(0L)
                    val buf = ctrl.bufferedPosition.coerceAtLeast(0L)
                    val nextProg = PlaybackProgress(pos, dur, buf)
                    if (nextProg != _progress.value) _progress.value = nextProg

                    // 15s buffering stall watchdog: auto-advance to backup stream or fail visibly.
                    if (ctrl.playWhenReady && ctrl.playbackState == Player.STATE_BUFFERING && _state.value.error == null) {
                        if (pos == lastBufferingCheckPos) {
                            bufferingStallTicks++
                            if (bufferingStallTicks >= BUFFERING_STALL_TICKS) {
                                resetStallWatchdog()
                                if (!tryNextCandidate(pos)) {
                                    _state.value = _state.value.copy(
                                        isBuffering = false,
                                        loadingStage = null,
                                        error = "Stream stalled while buffering. Tap Retry to try again."
                                    )
                                }
                            }
                        } else {
                            lastBufferingCheckPos = pos
                            bufferingStallTicks = 0
                        }
                    } else if (bufferingStallTicks != 0 || lastBufferingCheckPos != -1L) {
                        resetStallWatchdog()
                    }

                    if (ctrl.isPlaying) {
                        val settings = settingsStore.current()
                        val eval = sbController.evaluate(
                            positionMs = pos,
                            segments = _state.value.sponsorSegments,
                            categoryActions = settings.sponsorBlockCategoryActions,
                            enabled = settings.sponsorBlockEnabled
                        )
                        if (eval.unmuteRequired) {
                            ctrl.volume = savedVolumeBeforeMute
                            _state.value = _state.value.copy(mutedBySponsorBlock = false)
                        }
                        when (eval.command) {
                            PlaybackSkipCommand.SKIP_TO_END -> {
                                val seg = eval.segment!!
                                lastUndoneUuid = seg.uuid
                                ctrl.seekTo(seg.endMs)
                                if (settings.sponsorBlockShowUndoToast) {
                                    undoClearJob?.cancel()
                                    _state.value = _state.value.copy(
                                        undoSkipBanner = "Skipped ${seg.category.label}" to pos,
                                        activeManualSkipSegment = null
                                    )
                                    undoClearJob = scope.launch {
                                        delay(4500L)
                                        if (_state.value.undoSkipBanner?.second == pos) {
                                            _state.value = _state.value.copy(undoSkipBanner = null)
                                        }
                                    }
                                }
                            }
                            PlaybackSkipCommand.MUTE_ACTIVE -> {
                                if (!_state.value.mutedBySponsorBlock) {
                                    savedVolumeBeforeMute = ctrl.volume
                                    ctrl.volume = 0f
                                    _state.value = _state.value.copy(mutedBySponsorBlock = true)
                                }
                            }
                            PlaybackSkipCommand.SHOW_SKIP_BUTTON -> {
                                _state.value = _state.value.copy(activeManualSkipSegment = eval.segment)
                            }
                            PlaybackSkipCommand.NONE -> {
                                if (_state.value.activeManualSkipSegment != null) {
                                    _state.value = _state.value.copy(activeManualSkipSegment = null)
                                }
                            }
                        }

                        resumeWriteCounter++
                        if (resumeWriteCounter >= 25) { // every ~5s
                            resumeWriteCounter = 0
                            persistResume()
                        }
                    } else if (_state.value.mutedBySponsorBlock) {
                        // Restore volume when paused/stopped so user never gets stuck muted on seek/switch.
                        restoreVolumeIfMuted()
                    }
                }
                delay(200L)
            }
        }
    }

    fun persistResume() {
        val vid = loadedMediaVid ?: return
        val ctrl = exoPlayer ?: return
        val pState = ctrl.playbackState
        if (pState == Player.STATE_IDLE) return
        val pos = ctrl.currentPosition.coerceAtLeast(0L)
        val dur = ctrl.duration.coerceAtLeast(0L)
        scope.launch(Dispatchers.IO) {
            if (settingsStore.current().rememberResumePosition) {
                libraryRepo.saveResumePosition(vid, pos, dur)
            }
        }
    }

    companion object {
        private const val BUFFERING_STALL_TICKS = 75 // 75 * 200ms = 15s

        fun audioTrackKey(track: StreamTrack): String {
            val base = track.audioTrackId ?: track.audioLanguageTag ?: track.audioTrackName ?: track.itag.toString()
            return "$base:${if (track.isAutoDubbed) "dub" else "orig"}"
        }

        fun audioTrackLabel(track: StreamTrack): String =
            track.audioTrackName?.takeIf { it.isNotBlank() }
                ?: track.audioLanguageTag?.takeIf { it.isNotBlank() }
                ?: "Track ${track.itag}"

        internal fun normalizeStreamMime(rawMime: String?, fallback: String): String {
            val m = rawMime?.lowercase()?.substringBefore(';')?.trim().orEmpty()
            return when {
                m == "video/mp4" || m == "video/webm" || m == "audio/mp4" || m == "audio/webm" -> m
                m == "audio/m4a" || m == "audio/x-m4a" -> MimeTypes.AUDIO_MP4
                m == MimeTypes.APPLICATION_M3U8 || m == "application/x-mpegurl" -> MimeTypes.APPLICATION_M3U8
                m == MimeTypes.APPLICATION_MPD -> MimeTypes.APPLICATION_MPD
                else -> fallback
            }
        }

        private fun streamCodecRank(codec: String, preferred: String): Int {
            val c = codec.lowercase()
            val p = preferred.uppercase()
            return when {
                p == "AV1" && c.startsWith("av01") -> 4
                p == "VP9" && (c.startsWith("vp9") || c.startsWith("vp09")) -> 4
                p == "H264" && c.startsWith("avc1") -> 4
                c.startsWith("avc1") -> 3
                c.startsWith("vp9") || c.startsWith("vp09") -> 2
                c.startsWith("av01") -> 1
                else -> 0
            }
        }

        internal fun buildPlaybackCandidates(
            info: ExtractedStreamInfo,
            audioOnly: Boolean,
            maxHeight: Int,
            preferredCodec: String,
            activeAudioTrack: StreamTrack?,
            defaultAudio: StreamTrack? = null
        ): List<PlaybackCandidate> {
            val out = mutableListOf<PlaybackCandidate>()
            val seen = mutableSetOf<Triple<String, String?, String?>>()
            fun addUnique(c: PlaybackCandidate) {
                if (c.uri.isBlank()) return
                val key = Triple(c.uri, c.audioOverlayUrl, c.mimeType)
                if (seen.add(key)) out += c
            }

            val bestAudio = defaultAudio?.takeIf { it.url.isNotBlank() }
                ?: info.audioStreams.filter { it.url.isNotBlank() && !it.isAutoDubbed }
                    .ifEmpty { info.audioStreams.filter { it.url.isNotBlank() } }
                    .sortedWith(compareByDescending<StreamTrack> { it.isMp4MuxCompatible }.thenByDescending { it.bitrate })
                    .firstOrNull()

            if (audioOnly) {
                val primary = activeAudioTrack?.takeIf { it.url.isNotBlank() } ?: bestAudio
                if (primary != null) {
                    val suffix = activeAudioTrack?.let { " • ${audioTrackLabel(it)}" }.orEmpty()
                    addUnique(
                        PlaybackCandidate(
                            uri = primary.url,
                            mimeType = normalizeStreamMime(primary.mimeType, MimeTypes.AUDIO_MP4),
                            qualityLabel = "Audio ${primary.bitrate / 1000}k$suffix"
                        )
                    )
                }
                if (!info.hlsUrl.isNullOrBlank()) {
                    addUnique(
                        PlaybackCandidate(
                            uri = info.hlsUrl!!,
                            mimeType = MimeTypes.APPLICATION_M3U8,
                            qualityLabel = "Audio HLS",
                            preferredAudioLanguage = activeAudioTrack?.audioLanguageTag
                        )
                    )
                }
                return out
            }

            val cap = if (maxHeight <= 0) Int.MAX_VALUE else maxHeight
            val sortedVideoOnly = info.videoOnlyStreams
                .filter { it.url.isNotBlank() && it.height in 1..cap }
                .sortedWith(
                    compareByDescending<StreamTrack> { it.height }
                        .thenByDescending { streamCodecRank(it.codec, preferredCodec) }
                        .thenByDescending { it.fps }
                )
            val bestVideoOnly = sortedVideoOnly.firstOrNull()
            val safeH264VideoOnly = info.videoOnlyStreams
                .filter { it.url.isNotBlank() && it.codec.startsWith("avc1", true) && it.height in 1..minOf(cap, 720) }
                .sortedWith(compareByDescending<StreamTrack> { it.height }.thenByDescending { it.fps })
                .firstOrNull()
            val bestMuxed = info.muxedVideoStreams
                .filter { it.url.isNotBlank() && it.height in 1..cap }
                .maxByOrNull { it.height }
                ?: info.muxedVideoStreams.filter { it.url.isNotBlank() }.minByOrNull { it.height }
            val safeMuxed = info.muxedVideoStreams
                .filter { it.url.isNotBlank() && it.height in 1..480 }
                .maxByOrNull { it.height }

            if (activeAudioTrack != null && activeAudioTrack.url.isNotBlank()) {
                val trackLabel = audioTrackLabel(activeAudioTrack)
                if (bestVideoOnly != null) {
                    addUnique(
                        PlaybackCandidate(
                            uri = bestVideoOnly.url,
                            mimeType = normalizeStreamMime(bestVideoOnly.mimeType, MimeTypes.VIDEO_MP4),
                            qualityLabel = "${bestVideoOnly.height}p • $trackLabel",
                            audioOverlayUrl = activeAudioTrack.url,
                            audioOverlayMime = normalizeStreamMime(activeAudioTrack.mimeType, MimeTypes.AUDIO_MP4),
                            preferredAudioLanguage = activeAudioTrack.audioLanguageTag
                        )
                    )
                }
                if (!info.hlsUrl.isNullOrBlank()) {
                    val lbl = if (info.isLive) "LIVE HLS • $trackLabel" else "HLS • $trackLabel"
                    addUnique(
                        PlaybackCandidate(
                            uri = info.hlsUrl!!,
                            mimeType = MimeTypes.APPLICATION_M3U8,
                            qualityLabel = lbl,
                            preferredAudioLanguage = activeAudioTrack.audioLanguageTag
                        )
                    )
                }
                if (safeH264VideoOnly != null) {
                    addUnique(
                        PlaybackCandidate(
                            uri = safeH264VideoOnly.url,
                            mimeType = normalizeStreamMime(safeH264VideoOnly.mimeType, MimeTypes.VIDEO_MP4),
                            qualityLabel = "${safeH264VideoOnly.height}p H.264 • $trackLabel",
                            audioOverlayUrl = activeAudioTrack.url,
                            audioOverlayMime = normalizeStreamMime(activeAudioTrack.mimeType, MimeTypes.AUDIO_MP4),
                            preferredAudioLanguage = activeAudioTrack.audioLanguageTag
                        )
                    )
                }
                if (bestMuxed != null) {
                    addUnique(
                        PlaybackCandidate(
                            uri = bestMuxed.url,
                            mimeType = normalizeStreamMime(bestMuxed.mimeType, MimeTypes.VIDEO_MP4),
                            qualityLabel = "${bestMuxed.height}p"
                        )
                    )
                }
                return out
            }

            // Default path: prefer HLS first (adaptive bitrate + native multi-language audio,
            // zero MergingMediaSource cross-container risk, works even if audioStreams is empty).
            if (!info.hlsUrl.isNullOrBlank()) {
                val hlsLabel = when {
                    info.isLive -> "LIVE HLS"
                    maxHeight > 0 -> "Auto ≤${maxHeight}p"
                    else -> "Auto HLS"
                }
                addUnique(
                    PlaybackCandidate(
                        uri = info.hlsUrl!!,
                        mimeType = MimeTypes.APPLICATION_M3U8,
                        qualityLabel = hlsLabel
                    )
                )
            }
            if (bestVideoOnly != null && bestAudio != null) {
                addUnique(
                    PlaybackCandidate(
                        uri = bestVideoOnly.url,
                        mimeType = normalizeStreamMime(bestVideoOnly.mimeType, MimeTypes.VIDEO_MP4),
                        qualityLabel = "${bestVideoOnly.height}p",
                        audioOverlayUrl = bestAudio.url,
                        audioOverlayMime = normalizeStreamMime(bestAudio.mimeType, MimeTypes.AUDIO_MP4)
                    )
                )
            }
            if (bestMuxed != null) {
                addUnique(
                    PlaybackCandidate(
                        uri = bestMuxed.url,
                        mimeType = normalizeStreamMime(bestMuxed.mimeType, MimeTypes.VIDEO_MP4),
                        qualityLabel = "${bestMuxed.height}p"
                    )
                )
            }
            if (!info.dashMpdUrl.isNullOrBlank()) {
                val dashLabel = if (maxHeight > 0) "DASH ≤${maxHeight}p" else "Auto DASH"
                addUnique(
                    PlaybackCandidate(
                        uri = info.dashMpdUrl!!,
                        mimeType = MimeTypes.APPLICATION_MPD,
                        qualityLabel = dashLabel
                    )
                )
            }
            if (safeH264VideoOnly != null && bestAudio != null) {
                addUnique(
                    PlaybackCandidate(
                        uri = safeH264VideoOnly.url,
                        mimeType = normalizeStreamMime(safeH264VideoOnly.mimeType, MimeTypes.VIDEO_MP4),
                        qualityLabel = "${safeH264VideoOnly.height}p H.264",
                        audioOverlayUrl = bestAudio.url,
                        audioOverlayMime = normalizeStreamMime(bestAudio.mimeType, MimeTypes.AUDIO_MP4)
                    )
                )
            }
            if (safeMuxed != null) {
                addUnique(
                    PlaybackCandidate(
                        uri = safeMuxed.url,
                        mimeType = normalizeStreamMime(safeMuxed.mimeType, MimeTypes.VIDEO_MP4),
                        qualityLabel = "${safeMuxed.height}p"
                    )
                )
            }
            return out
        }
    }
}

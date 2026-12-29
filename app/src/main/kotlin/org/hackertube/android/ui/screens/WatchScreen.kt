package org.hackertube.android.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.util.TypedValue
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.flow.StateFlow
import org.hackertube.android.player.PlaybackProgress
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import org.hackertube.android.player.PlayerController
import org.hackertube.android.player.VideoScaleMode
import org.hackertube.android.ui.components.DownloadOptionsSheet
import org.hackertube.android.ui.components.HtChip
import org.hackertube.android.ui.components.HtIcons
import org.hackertube.android.ui.components.PlaylistPickerSheet
import org.hackertube.android.ui.components.SponsorSeekBar
import org.hackertube.android.ui.components.StanceBadge
import org.hackertube.android.ui.components.VideoCard
import org.hackertube.android.ui.theme.LocalHtColors
import org.hackertube.android.ui.viewmodel.WatchViewModel
import org.hackertube.android.util.formatCount
import org.hackertube.android.util.formatDuration
import org.hackertube.android.util.formatDurationMs
import org.koin.compose.koinInject

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun WatchScreen(
    vid: String,
    playlistSlug: String?,
    vm: WatchViewModel,
    isExpanded: Boolean = false,
    isInPipMode: Boolean = false,
    onShowMessage: (String) -> Unit = {},
    onOpenVideo: (String) -> Unit,
    onOpenCategory: (String) -> Unit,
    onEnterPip: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalHtColors.current
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val ui by vm.ui.collectAsState()
    val playerState by vm.playerState.collectAsState()
    val settings by vm.settings.collectAsState()
    val completedDl by vm.completedDownload.collectAsState()
    val playerController: PlayerController = koinInject()
    val connectedPlayer by playerController.playerFlow.collectAsState()
    val playerPrefs = remember(ctx) { ctx.getSharedPreferences("player_prefs", Context.MODE_PRIVATE) }

    var showControls by remember { mutableStateOf(true) }
    var isFullscreen by remember { mutableStateOf(false) }
    var scaleMode by remember {
        mutableStateOf(VideoScaleMode.fromName(playerPrefs.getString("video_scale_mode", null)))
    }
    var videoPixelSize by remember { mutableStateOf(IntSize.Zero) }
    var boxPixelSize by remember { mutableStateOf(IntSize.Zero) }
    var subtitleSizeSp by remember { mutableFloatStateOf(playerPrefs.getFloat("subtitle_size_sp", 15f)) }
    var touchLocked by remember { mutableStateOf(false) }
    var descExpanded by remember { mutableStateOf(false) }
    var showDownloadSheet by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showScaleSheet by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var gestureHud by remember { mutableStateOf<String?>(null) }

    val applyScaleMode: (VideoScaleMode) -> Unit = { next ->
        scaleMode = next
        playerPrefs.edit().putString("video_scale_mode", next.name).apply()
        gestureHud = next.label
    }

    LaunchedEffect(connectedPlayer) {
        val vs = connectedPlayer?.videoSize
        if (vs != null && vs.width > 0 && vs.height > 0) {
            videoPixelSize = IntSize(vs.width, vs.height)
        }
    }
    DisposableEffect(connectedPlayer) {
        val p = connectedPlayer
        val sizeListener = object : androidx.media3.common.Player.Listener {
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoPixelSize = IntSize(videoSize.width, videoSize.height)
                }
            }
        }
        p?.addListener(sizeListener)
        onDispose { p?.removeListener(sizeListener) }
    }

    LaunchedEffect(vid) {
        playerController.ensureConnected()
        vm.openVideo(vid, playlistSlug)
    }

    LaunchedEffect(showControls, playerState.isPlaying) {
        if (showControls && playerState.isPlaying && !touchLocked) {
            delay(3500L)
            showControls = false
        }
    }

    LaunchedEffect(gestureHud) {
        if (gestureHud != null) {
            delay(900L)
            gestureHud = null
        }
    }

    LaunchedEffect(ui.message) {
        ui.message?.let {
            onShowMessage(it)
            vm.consumeMessage()
        }
    }

    // Never leak custom brightness override to other screens.
    DisposableEffect(Unit) {
        onDispose {
            activity?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = lp
            }
        }
    }

    BackHandler(enabled = isFullscreen || touchLocked) {
        if (touchLocked) {
            gestureHud = "Tap lock icon to unlock"
        } else if (isFullscreen) {
            isFullscreen = false
        }
    }

    DisposableEffect(isFullscreen) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (isFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (isFullscreen) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val audioManager = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var brightnessLevel by remember { mutableFloatStateOf(0.5f) }

    val playerBox: @Composable (Modifier) -> Unit = { boxMod ->
        Box(
            modifier = boxMod
                .background(Color.Black)
                .clipToBounds()
                .onSizeChanged { boxPixelSize = it }
                .pointerInput(touchLocked) {
                    detectTapGestures(
                        onTap = { showControls = !showControls },
                        onDoubleTap = { offset ->
                            if (touchLocked) return@detectTapGestures
                            val forward = offset.x > size.width / 2f
                            playerController.seekBy(if (forward) 10_000L else -10_000L)
                            gestureHud = if (forward) "+10s" else "−10s"
                        }
                    )
                }
                .pointerInput(touchLocked) {
                    detectVerticalDragGestures { change, dragAmount ->
                        if (touchLocked) return@detectVerticalDragGestures
                        val delta = -dragAmount / size.height.toFloat()
                        if (change.position.x < size.width / 2f) {
                            // Brightness (left half)
                            brightnessLevel = (brightnessLevel + delta).coerceIn(0.05f, 1f)
                            activity?.window?.let { w ->
                                val lp = w.attributes
                                lp.screenBrightness = brightnessLevel
                                w.attributes = lp
                            }
                            gestureHud = "Brightness ${(brightnessLevel * 100).toInt()}%"
                        } else {
                            // Volume (right half)
                            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            if (kotlin.math.abs(delta) > 0.03f) {
                                val next = (cur + if (delta > 0) 1 else -1).coerceIn(0, max)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                gestureHud = "Volume ${(next * 100) / max}%"
                            }
                        }
                    }
                }
                .pointerInput(touchLocked, isFullscreen) {
                    if (!isFullscreen) return@pointerInput
                    awaitEachGesture {
                        do {
                            val event = awaitPointerEvent()
                            if (!touchLocked && event.changes.size >= 2) {
                                val zoom = event.calculateZoom()
                                if (zoom > 1.12f && scaleMode != VideoScaleMode.CROP) {
                                    applyScaleMode(VideoScaleMode.CROP)
                                    event.changes.forEach { it.consume() }
                                } else if (zoom < 0.88f && scaleMode != VideoScaleMode.FIT) {
                                    applyScaleMode(VideoScaleMode.FIT)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
        ) {
            if (!playerState.audioOnly) {
                val media3ResizeMode = when (scaleMode) {
                    VideoScaleMode.FIT, VideoScaleMode.CENTER, VideoScaleMode.RATIO_16_9, VideoScaleMode.RATIO_4_3 ->
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    VideoScaleMode.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    VideoScaleMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    VideoScaleMode.FIT_WIDTH -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                    VideoScaleMode.FIT_HEIGHT -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
                }
                val contentFrame = { pv: PlayerView ->
                    pv.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
                }
                AndroidView(
                    factory = { c ->
                        PlayerView(c).apply {
                            useController = false
                            resizeMode = media3ResizeMode
                            player = connectedPlayer
                            subtitleView?.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleSizeSp)
                            keepScreenOn = playerState.isPlaying
                        }
                    },
                    update = { pv ->
                        if (pv.player !== connectedPlayer) {
                            pv.player = connectedPlayer
                        }
                        if (pv.resizeMode != media3ResizeMode) pv.resizeMode = media3ResizeMode
                        val frame = contentFrame(pv)
                        val forcedAr = scaleMode.forcedAspectRatio
                        val rawAr = if (videoPixelSize.width > 0 && videoPixelSize.height > 0) {
                            videoPixelSize.width.toFloat() / videoPixelSize.height.toFloat()
                        } else {
                            0f
                        }
                        if (frame != null) {
                            val targetAr = forcedAr ?: rawAr
                            if (targetAr > 0f) frame.setAspectRatio(targetAr)
                            val targetResize = if (forcedAr != null) {
                                AspectRatioFrameLayout.RESIZE_MODE_FILL
                            } else {
                                media3ResizeMode
                            }
                            if (frame.resizeMode != targetResize) frame.resizeMode = targetResize
                        }
                        if (scaleMode == VideoScaleMode.CENTER && videoPixelSize.width > 0 && videoPixelSize.height > 0 &&
                            boxPixelSize.width > 0 && boxPixelSize.height > 0
                        ) {
                            val fitScale = minOf(
                                boxPixelSize.width.toFloat() / videoPixelSize.width.toFloat(),
                                boxPixelSize.height.toFloat() / videoPixelSize.height.toFloat()
                            ).coerceAtLeast(0.01f)
                            val centerFactor = (1f / fitScale).coerceIn(0.25f, 1.0f)
                            frame?.scaleX = centerFactor
                            frame?.scaleY = centerFactor
                        } else {
                            frame?.scaleX = 1f
                            frame?.scaleY = 1f
                        }
                        pv.subtitleView?.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleSizeSp)
                        pv.keepScreenOn = playerState.isPlaying
                    },
                    onRelease = { pv ->
                        pv.keepScreenOn = false
                        pv.player = null
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(HtIcons.Headphones, contentDescription = null, tint = colors.accent, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("Audio-only mode", color = Color.White, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }

            if (playerState.isBuffering && playerState.error == null && !isInPipMode) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        modifier = Modifier.size(38.dp)
                    )
                    playerState.loadingStage?.takeIf { it.isNotBlank() }?.let { stage ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stage,
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x99000000))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (gestureHud != null && !isInPipMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(gestureHud!!, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }

            if (playerState.mutedBySponsorBlock && !isInPipMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xCCFF6600))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("Muted by SponsorBlock", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }

            if (!isInPipMode) playerState.activeManualSkipSegment?.let { seg ->
                Button(
                    onClick = { playerController.skipActiveSegment() },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 54.dp, end = 12.dp)
                ) {
                    Text("Skip ${seg.category.label}", color = Color.White, fontSize = 12.sp)
                }
            }

            if (!isInPipMode) playerState.undoSkipBanner?.let { (label, _) ->
                Surface(
                    color = Color(0xE6202020),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 54.dp, start = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 4.dp)) {
                        Text(label, color = Color.White, fontSize = 12.sp)
                        TextButton(onClick = { playerController.undoLastAutoSkip() }) {
                            Text("Undo", color = colors.accent, fontSize = 12.sp)
                        }
                    }
                }
            }

            if (showControls && !isInPipMode) {
                Box(modifier = Modifier.fillMaxSize().background(Color(0x66000000))) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!touchLocked) {
                            IconButton(onClick = { if (isFullscreen) isFullscreen = false else onBack() }) {
                                Icon(
                                    HtIcons.Back,
                                    contentDescription = if (isFullscreen) "Exit fullscreen" else "Minimize to mini-player",
                                    tint = Color.White
                                )
                            }
                            Text(
                                playerState.selectedQualityLabel,
                                color = Color.White,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0x66FFFFFF))
                                    .clickable(enabled = !playerState.isPlayingOffline) { showQualitySheet = true }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { showSubtitleSheet = true }) {
                                Icon(
                                    HtIcons.Subtitles,
                                    contentDescription = "Audio & Subtitles",
                                    tint = if (playerState.activeSubtitleTag != null || playerState.selectedAudioTrackKey != null) colors.accent else Color.White
                                )
                            }
                            IconButton(onClick = { showSpeedSheet = true }) {
                                Text("${playerState.playbackSpeed}x", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            if (!playerState.audioOnly) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (scaleMode == VideoScaleMode.FIT) Color(0x44FFFFFF) else colors.accent.copy(alpha = 0.85f))
                                        .combinedClickable(
                                            onClick = { applyScaleMode(scaleMode.next()) },
                                            onLongClick = { showScaleSheet = true }
                                        )
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text(scaleMode.shortLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            IconButton(onClick = onEnterPip) {
                                Icon(HtIcons.Pip, contentDescription = "Picture-in-Picture", tint = Color.White)
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        IconButton(onClick = { touchLocked = !touchLocked }) {
                            Icon(HtIcons.Lock, contentDescription = "Lock controls", tint = if (touchLocked) colors.accent else Color.White)
                        }
                    }

                    if (!touchLocked) {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { playerController.seekBy(-10_000L) }) {
                                Icon(HtIcons.Replay10, contentDescription = "Back 10s", tint = Color.White, modifier = Modifier.size(32.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x99000000))
                                    .clickable { playerController.togglePlayPause() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (playerState.isPlaying) HtIcons.Pause else HtIcons.Play,
                                    contentDescription = "Play/Pause",
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            IconButton(onClick = { playerController.seekBy(10_000L) }) {
                                Icon(HtIcons.Forward10, contentDescription = "Forward 10s", tint = Color.White, modifier = Modifier.size(32.dp))
                            }
                        }

                        WatchSeekBarSection(
                            progressFlow = vm.playerProgress,
                            segments = playerState.sponsorSegments,
                            chapters = playerState.chapters,
                            isFullscreen = isFullscreen,
                            onToggleFullscreen = { isFullscreen = !isFullscreen },
                            onSeek = { playerController.seekTo(it) },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (playerState.error != null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color(0xDD111111)).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(playerState.error!!, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.retryPlayback() },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                        ) { Text("Retry", color = Color.White) }
                        OutlinedButton(onClick = {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$vid")))
                            }.onFailure { onShowMessage("No app available to open YouTube") }
                        }) { Text("Open YT", color = Color.White) }
                    }
                }
            }
        }
    }

    val video = ui.video
    val displayTitle = ui.deArrow?.title?.takeIf { settings.deArrowEnabled }
        ?: video?.title
        ?: ui.streamInfo?.title
        ?: vid

    val metadataContent: @Composable () -> Unit = {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(displayTitle, style = MaterialTheme.typography.titleLarge, color = colors.text)
            Spacer(Modifier.height(4.dp))
            val statsParts = buildList {
                val views = video?.views?.takeIf { it > 0 } ?: ui.streamInfo?.viewCount ?: 0L
                if (views > 0) add("${formatCount(views)} views")
                val pub = video?.published?.takeIf { it.isNotBlank() } ?: ui.streamInfo?.uploadDate.orEmpty()
                if (pub.isNotBlank()) add(pub)
                if (video != null && video.hnRecommenders > 0) {
                    add("${video.hnRecommenders} HN rec${if (video.hnRecommenders == 1) "" else "s"} (${video.hnFirstYear}–${video.hnLastYear})")
                        }
                    }
                    Text(statsParts.joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        video?.channel ?: ui.streamInfo?.uploader.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.text
                    )
                    Spacer(Modifier.height(12.dp))

                    // Action pills row matching hackertube.org + native extras
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val liked = ui.libraryState?.liked == true
                        val disliked = ui.libraryState?.disliked == true
                        val likeLabel = ui.rydInfo?.likes?.takeIf { it > 0 }?.let(::formatCount)
                            ?: ui.streamInfo?.likeCount?.takeIf { it > 0 }?.let(::formatCount)
                            ?: video?.likes?.takeIf { it > 0 }?.let(::formatCount)
                            ?: "Like"
                        val dislikeLabel = ui.rydInfo?.dislikes?.takeIf { it > 0 }?.let(::formatCount) ?: ""

                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(colors.bg2),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.fillMaxHeight().clickable { vm.toggleLike() }.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(HtIcons.ThumbUp, contentDescription = "Like", tint = if (liked) colors.good else colors.text, modifier = Modifier.size(18.dp))
                                Text(likeLabel, color = if (liked) colors.good else colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                            Box(modifier = Modifier.width(1.dp).height(20.dp).background(colors.bg3))
                            Row(
                                modifier = Modifier.fillMaxHeight().clickable { vm.toggleDislike() }.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(HtIcons.ThumbDown, contentDescription = "Dislike", tint = if (disliked) colors.good else colors.text, modifier = Modifier.size(18.dp))
                                if (dislikeLabel.isNotEmpty()) {
                                    Text(dislikeLabel, color = if (disliked) colors.good else colors.text, fontSize = 13.sp)
                                }
                            }
                        }

                        ActionPill(
                            icon = if (completedDl != null) HtIcons.Check else HtIcons.Download,
                            label = if (completedDl != null) "Downloaded" else "Download",
                            highlighted = completedDl != null,
                            onClick = { showDownloadSheet = true }
                        )
                        ActionPill(
                            icon = if (ui.libraryState?.watchLater == true) HtIcons.Check else HtIcons.WatchLater,
                            label = if (ui.libraryState?.watchLater == true) "Saved" else "Watch later",
                            highlighted = ui.libraryState?.watchLater == true,
                            onClick = { vm.toggleWatchLater() }
                        )
                        ActionPill(
                            icon = HtIcons.Headphones,
                            label = if (playerState.audioOnly) "Video mode" else "Audio only",
                            highlighted = playerState.audioOnly,
                            onClick = { playerController.toggleAudioOnly() }
                        )
                        ActionPill(
                            icon = HtIcons.Playlists,
                            label = "Save",
                            onClick = {
                                vm.refreshUserPlaylists()
                                showPlaylistSheet = true
                            }
                        )
                        ActionPill(
                            icon = HtIcons.Share,
                            label = "Share",
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "https://hackertube.org/watch/$vid")
                                }
                                runCatching {
                                    ctx.startActivity(Intent.createChooser(send, "Share video"))
                                }.onFailure { onShowMessage("No app available to share") }
                            }
                        )
                        ActionPill(
                            icon = HtIcons.OpenExternal,
                            label = "HackerTube",
                            onClick = {
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://hackertube.org/watch/$vid")))
                                }.onFailure { onShowMessage("No browser available") }
                            }
                        )
                    }

                    // Description / why_hn box matching hackertube.org .desc
                    if (video != null || ui.streamInfo != null) {
                        Spacer(Modifier.height(12.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.bg2)
                                .clickable { descExpanded = !descExpanded }
                                .padding(12.dp)
                        ) {
                            if (video != null && video.whyHn.isNotBlank()) {
                                Text("Why Hacker News recommends it", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(3.dp))
                                Text(video.whyHn, color = colors.text, style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.height(8.dp))
                            }
                            val summaryText = video?.summary?.ifBlank { ui.streamInfo?.description.orEmpty() }
                                ?: ui.streamInfo?.description.orEmpty()
                            if (summaryText.isNotBlank()) {
                                Text(
                                    summaryText,
                                    color = colors.muted,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = if (descExpanded) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (descExpanded && video != null) {
                                Spacer(Modifier.height(10.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    video.categoryIdsCsv.split(',').filter { it.isNotBlank() }.forEach { catId ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(colors.bg3)
                                                .clickable { onOpenCategory(catId) }
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(catId.replace('-', ' '), color = colors.text, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                    video.tagsCsv.split(',').filter { it.isNotBlank() }.take(8).forEach { tag ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(colors.bg3)
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(tag, color = colors.muted, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }

        }
    }

    val tabContent: LazyListScope.() -> Unit = {
        // Tab selector
        item {
            val tabs = listOf(
                    "HN (${ui.mentions.size})",
                    "Related (${ui.htRelated.size})",
                    "YouTube",
                    "YT Comments",
                    "Chapters (${playerState.chapters.size})"
                )
                SecondaryScrollableTabRow(
                    selectedTabIndex = ui.activeTab,
                    containerColor = colors.bg,
                    contentColor = colors.text,
                    edgePadding = 12.dp
                ) {
                    tabs.forEachIndexed { idx, label ->
                        Tab(
                            selected = ui.activeTab == idx,
                            onClick = { vm.selectTab(idx) },
                            text = { Text(label, color = if (ui.activeTab == idx) colors.accent else colors.muted, fontSize = 13.sp) }
                        )
                    }
                }
            }

            when (ui.activeTab) {
                0 -> {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("" to "All", "strong_rec" to "Strong rec", "rec" to "Recommends", "reference" to "Cites", "critical" to "Critical").forEach { (k, lbl) ->
                                HtChip(lbl, ui.stanceFilter == k, onClick = { vm.setStanceFilter(k) })
                            }
                        }
                    }
                    val filtered = ui.mentions
                        .filter { ui.stanceFilter.isBlank() || it.stance == ui.stanceFilter }
                        .distinctBy { it.id }
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                if (ui.loadingDetail) "Loading HN mentions…" else "No Hacker News comments for this filter.",
                                color = colors.muted,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    } else {
                        items(filtered, key = { it.id }) { m ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        runCatching {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://news.ycombinator.com/item?id=${m.id}")))
                                        }.onFailure { onShowMessage("No browser available") }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(m.author.ifBlank { "HN user" }, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(m.ym, color = colors.muted, fontSize = 12.sp)
                                    StanceBadge(m.stance)
                                }
                                if (m.why.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(m.why, color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                                val body = m.text.ifBlank { m.quote }
                                if (body.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(body, color = colors.muted, style = MaterialTheme.typography.bodySmall)
                                }
                                if (m.storyTitle.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text("Thread: ${m.storyTitle}", color = colors.good, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            HorizontalDivider(color = colors.line)
                        }
                    }
                }
                1 -> {
                    items(ui.htRelated.distinctBy { it.vid }, key = { it.vid }) { rel ->
                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            VideoCard(rel, settings.thumbnailSource, onClick = { onOpenVideo(rel.vid) })
                        }
                    }
                }
                2 -> {
                    val itemsYt = ui.streamInfo?.relatedItems.orEmpty().distinctBy { it.videoId }
                    items(itemsYt, key = { it.videoId }) { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onOpenVideo(item.videoId) }.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(modifier = Modifier.width(140.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(colors.bg2)) {
                                AsyncImage(item.thumbnailUrl, item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                if (item.durationSeconds > 0) {
                                    Box(modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(3.dp)).background(colors.overlayBadgeBg).padding(horizontal = 4.dp)) {
                                        Text(formatDuration(item.durationSeconds), color = Color.White, fontSize = 10.sp)
                                    }
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, color = colors.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("${item.channel} • ${formatCount(item.viewCount)}", color = colors.muted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                3 -> {
                    if (ui.ytCommentsWarning != null) {
                        item { Text(ui.ytCommentsWarning!!, color = colors.accent, fontSize = 12.sp, modifier = Modifier.padding(16.dp)) }
                    }
                    if (ui.ytCommentsDisabled) {
                        item { Text("Comments are disabled for this video.", color = colors.muted, modifier = Modifier.padding(16.dp)) }
                    }
                    items(ui.ytComments.distinctBy { it.id }, key = { it.id }) { c ->
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(c.author, color = if (c.isChannelOwner) colors.accent else colors.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(c.publishedTime, color = colors.muted, fontSize = 11.sp)
                                if (c.isPinned) Text("Pinned", color = colors.muted, fontSize = 11.sp)
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(c.text, color = colors.text, style = MaterialTheme.typography.bodySmall)
                            if (c.likeCount > 0 || c.replyCount > 0) {
                                Spacer(Modifier.height(3.dp))
                                Text("${formatCount(c.likeCount.toLong())} likes • ${c.replyCount} replies", color = colors.muted, fontSize = 11.sp)
                            }
                            if (c.replyCount > 0 && c.repliesPage != null) {
                                val expanded = c.id in ui.expandedReplyIds
                                val loadingReplies = c.id in ui.loadingReplyIds
                                TextButton(
                                    onClick = { vm.toggleCommentReplies(c) },
                                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        if (expanded) "Hide replies" else "View ${c.replyCount} ${if (c.replyCount == 1) "reply" else "replies"}",
                                        color = colors.good,
                                        fontSize = 12.sp
                                    )
                                }
                                if (expanded) {
                                    if (loadingReplies) {
                                        CircularProgressIndicator(
                                            color = colors.accent,
                                            modifier = Modifier.padding(start = 12.dp, top = 4.dp).size(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        ui.commentReplies[c.id].orEmpty().forEach { rep ->
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 14.dp, top = 6.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(colors.bg2)
                                                    .padding(8.dp)
                                            ) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Text(rep.author, color = if (rep.isChannelOwner) colors.accent else colors.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                                    Text(rep.publishedTime, color = colors.muted, fontSize = 10.sp)
                                                }
                                                Spacer(Modifier.height(2.dp))
                                                Text(rep.text, color = colors.text, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = colors.line)
                    }
                    if (ui.ytCommentsLoading) {
                        item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(24.dp)) } }
                    } else if (ui.ytCommentsNextPage != null) {
                        item {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                TextButton(onClick = { vm.loadYtComments(reset = false) }) { Text("Load more comments", color = colors.accent) }
                            }
                        }
                    }
                }
                4 -> {
                    if (playerState.chapters.isEmpty()) {
                        item { Text("No chapters available for this video.", color = colors.muted, modifier = Modifier.padding(16.dp)) }
                    } else {
                        items(playerState.chapters) { ch ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { playerController.seekTo(ch.startMs) }.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    formatDurationMs(ch.startMs),
                                    color = colors.accent,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(64.dp)
                                )
                                Text(ch.title, color = colors.text, style = MaterialTheme.typography.bodyMedium)
                            }
                            HorizontalDivider(color = colors.line)
                        }
                    }
                }
            }
    }

    if (isFullscreen || isInPipMode) {
        playerBox(Modifier.fillMaxSize())
    } else if (isExpanded) {
        // Two-column tablet/desktop Watch layout matching hackertube.org (~62% player + desc, ~38% tabs).
        Row(modifier = Modifier.fillMaxSize().background(colors.bg)) {
            Column(
                modifier = Modifier
                    .weight(0.62f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
            ) {
                playerBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                metadataContent()
            }
            LazyColumn(
                modifier = Modifier.weight(0.38f).fillMaxHeight(),
                contentPadding = PaddingValues(bottom = 40.dp),
                content = tabContent
            )
        }
    } else {
        Column(modifier = Modifier.fillMaxSize().background(colors.bg)) {
            playerBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 40.dp)
            ) {
                item { metadataContent() }
                tabContent()
            }
        }
    }

    if (!isInPipMode && showDownloadSheet) {
        DownloadOptionsSheet(
            options = ui.downloadOptions,
            subtitles = ui.streamInfo?.subtitles.orEmpty(),
            onSelect = { opt, sub -> vm.startDownload(opt, sub) },
            onDismiss = { showDownloadSheet = false }
        )
    }

    if (!isInPipMode && showPlaylistSheet) {
        PlaylistPickerSheet(
            playlists = ui.userPlaylists,
            containingIds = ui.containingPlaylistIds,
            onToggle = { vm.toggleInUserPlaylist(it) },
            onCreate = { vm.createAndAddPlaylist(it) },
            onDismiss = { showPlaylistSheet = false }
        )
    }

    if (!isInPipMode && showSpeedSheet) {
        ModalBottomSheet(onDismissRequest = { showSpeedSheet = false }, containerColor = colors.bg) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text("Playback speed", style = MaterialTheme.typography.titleLarge, color = colors.text)
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f).forEach { spd ->
                        HtChip("${spd}x", playerState.playbackSpeed == spd, onClick = {
                            playerController.setSpeed(spd)
                            showSpeedSheet = false
                        })
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (!isInPipMode && showQualitySheet) {
        ModalBottomSheet(onDismissRequest = { showQualitySheet = false }, containerColor = colors.bg) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text("Video quality", style = MaterialTheme.typography.titleLarge, color = colors.text)
                Spacer(Modifier.height(10.dp))
                listOf(0 to "Auto Adaptive", 2160 to "Up to 2160p (4K)", 1440 to "Up to 1440p", 1080 to "Up to 1080p", 720 to "Up to 720p", 480 to "Up to 480p", 360 to "Up to 360p").forEach { (h, lbl) ->
                    Text(
                        lbl,
                        color = colors.text,
                        modifier = Modifier.fillMaxWidth().clickable {
                            playerController.switchQuality(h)
                            showQualitySheet = false
                        }.padding(vertical = 12.dp)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text("VIDEO DISPLAY / SCALE", color = colors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoScaleMode.entries.forEach { mode ->
                        HtChip(mode.label, scaleMode == mode, onClick = {
                            applyScaleMode(mode)
                            showQualitySheet = false
                        })
                    }
                }
            }
        }
    }

    if (!isInPipMode && showScaleSheet) {
        ModalBottomSheet(onDismissRequest = { showScaleSheet = false }, containerColor = colors.bg) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text("Video scale / aspect", style = MaterialTheme.typography.titleLarge, color = colors.text)
                Spacer(Modifier.height(10.dp))
                VideoScaleMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                applyScaleMode(mode)
                                showScaleSheet = false
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            mode.label,
                            color = if (scaleMode == mode) colors.accent else colors.text,
                            fontWeight = if (scaleMode == mode) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        Text(mode.shortLabel, color = colors.muted, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (!isInPipMode && showSubtitleSheet) {
        ModalBottomSheet(onDismissRequest = { showSubtitleSheet = false }, containerColor = colors.bg) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text("Audio & Subtitles", style = MaterialTheme.typography.titleLarge, color = colors.text)
                if (!playerState.isPlayingOffline && (playerState.audioTracks.size > 1 || playerState.selectedAudioTrackKey != null)) {
                    Spacer(Modifier.height(12.dp))
                    Text("AUDIO LANGUAGE", color = colors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                playerController.selectAudioTrack(null)
                                showSubtitleSheet = false
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Default (Original)",
                            color = if (playerState.selectedAudioTrackKey == null) colors.accent else colors.text,
                            fontWeight = if (playerState.selectedAudioTrackKey == null) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        if (playerState.selectedAudioTrackKey == null) {
                            Icon(HtIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                    playerState.audioTracks.forEach { track ->
                        val key = PlayerController.audioTrackKey(track)
                        val label = PlayerController.audioTrackLabel(track)
                        val selected = playerState.selectedAudioTrackKey == key
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playerController.selectAudioTrack(track)
                                    showSubtitleSheet = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (track.isAutoDubbed) "$label (dubbed)" else label,
                                    color = if (selected) colors.accent else colors.text,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(
                                    "${track.codecLabel} • ${track.bitrate / 1000} kbps",
                                    color = colors.muted,
                                    fontSize = 11.sp
                                )
                            }
                            if (selected) {
                                Icon(HtIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 12.dp))
                } else {
                    Spacer(Modifier.height(12.dp))
                }
                Text("CAPTION SIZE", color = colors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(12f to "Small", 15f to "Medium", 19f to "Large").forEach { (sp, lbl) ->
                        HtChip(lbl, subtitleSizeSp == sp, onClick = {
                            subtitleSizeSp = sp
                            playerPrefs.edit().putFloat("subtitle_size_sp", sp).apply()
                        })
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("CAPTIONS / SUBTITLES", color = colors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            playerController.selectSubtitle(null)
                            showSubtitleSheet = false
                        }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Off",
                        color = if (playerState.activeSubtitleTag == null) colors.accent else colors.text,
                        fontWeight = if (playerState.activeSubtitleTag == null) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                    if (playerState.activeSubtitleTag == null) {
                        Icon(HtIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                    }
                }
                ui.streamInfo?.subtitles.orEmpty().forEach { sub ->
                    val selected = playerState.activeSubtitleTag == sub.languageTag
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                playerController.selectSubtitle(sub)
                                showSubtitleSheet = false
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${sub.displayName}${if (sub.isAutoGenerated) " (auto)" else ""}",
                            color = if (selected) colors.accent else colors.text,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Icon(HtIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // In-app WebView ReCaptcha verification dialog if YouTube demands bot check
    if (!isInPipMode) playerState.captchaUrl?.let { captchaUrl ->
        AlertDialog(
            onDismissRequest = { playerController.dismissCaptcha() },
            title = { Text("YouTube Verification Required") },
            text = {
                AndroidView(
                    factory = { c ->
                        WebView(c).apply {
                            this@apply.settings.javaScriptEnabled = true
                            this@apply.settings.domStorageEnabled = true
                            this@apply.settings.allowFileAccess = false
                            this@apply.settings.allowContentAccess = false
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = WebViewClient()
                            loadUrl(captchaUrl)
                        }
                    },
                    onRelease = { wv ->
                        wv.stopLoading()
                        wv.destroy()
                    },
                    modifier = Modifier.fillMaxWidth().height(340.dp)
                )
            },
            confirmButton = {
                Button(onClick = {
                    val cm = CookieManager.getInstance()
                    cm.flush()
                    val cookies = cm.getCookie("https://www.youtube.com").orEmpty()
                    vm.onCaptchaCookiesSolved(cookies)
                }) { Text("Done & Retry") }
            },
            dismissButton = {
                TextButton(onClick = { playerController.dismissCaptcha() }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun WatchSeekBarSection(
    progressFlow: StateFlow<PlaybackProgress>,
    segments: List<org.hackertube.sponsorblock.SponsorSegment>,
    chapters: List<org.hackertube.extractor.VideoChapter>,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val prog by progressFlow.collectAsState()
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${formatDurationMs(prog.positionMs)} / ${formatDurationMs(prog.durationMs)}",
                color = Color.White,
                fontSize = 11.sp
            )
            IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (isFullscreen) HtIcons.FullscreenExit else HtIcons.Fullscreen,
                    contentDescription = "Fullscreen",
                    tint = Color.White
                )
            }
        }
        SponsorSeekBar(
            positionMs = prog.positionMs,
            durationMs = prog.durationMs,
            bufferedMs = prog.bufferedMs,
            segments = segments,
            chapters = chapters,
            onSeek = onSeek
        )
    }
}

@Composable
private fun ActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val colors = LocalHtColors.current
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (highlighted) colors.accent.copy(alpha = 0.18f) else colors.bg2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = if (highlighted) colors.accent else colors.text, modifier = Modifier.size(18.dp))
        Text(label, color = if (highlighted) colors.accent else colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

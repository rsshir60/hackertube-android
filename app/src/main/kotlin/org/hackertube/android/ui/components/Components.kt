package org.hackertube.android.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.flow.StateFlow
import org.hackertube.android.player.PlaybackProgress
import org.hackertube.android.util.formatDurationMs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import org.hackertube.android.player.PlayerUiState
import org.hackertube.android.ui.theme.LocalHtColors
import org.hackertube.android.util.formatBytes
import org.hackertube.android.util.formatCount
import org.hackertube.android.util.formatDuration
import org.hackertube.data.db.LibraryStateEntity
import org.hackertube.data.db.UserPlaylistEntity
import org.hackertube.data.db.VideoEntity
import org.hackertube.data.model.ThumbnailSource
import org.hackertube.data.model.VideoFilter
import org.hackertube.data.model.VideoSort
import org.hackertube.data.model.thumbnailUrlFor
import org.hackertube.extractor.DownloadOption
import org.hackertube.extractor.SubtitleTrack
import org.hackertube.extractor.VideoChapter
import org.hackertube.sponsorblock.SponsorSegment

@Composable
fun HackerTubeWordmark(modifier: Modifier = Modifier) {
    val colors = LocalHtColors.current
    Text(
        modifier = modifier,
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = colors.text, fontWeight = FontWeight.Bold)) {
                append("Hacker")
            }
            withStyle(SpanStyle(color = colors.accent, fontWeight = FontWeight.Bold)) {
                append("Tube")
            }
        },
        fontSize = 20.sp,
        letterSpacing = (-0.7).sp,
        maxLines = 1
    )
}

@Composable
fun HtChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalHtColors.current
    Box(
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.chipActiveBg else colors.chipBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) colors.chipActiveText else colors.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
fun VideoCard(
    video: VideoEntity,
    thumbnailSource: ThumbnailSource,
    libraryState: LibraryStateEntity? = null,
    onClick: () -> Unit,
    onToggleWatchLater: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val colors = LocalHtColors.current
    val thumbUrl = remember(video.vid, thumbnailSource) {
        thumbnailUrlFor(video.vid, thumbnailSource, video.thumbnailUrl)
    }
    val fallbackUrl = remember(video.vid) {
        "https://i.ytimg.com/vi/${video.vid}/hqdefault.jpg"
    }
    var currentModel by remember(thumbUrl) { mutableStateOf(thumbUrl) }

    val progress = remember(libraryState) {
        val pos = libraryState?.resumePositionMs ?: 0L
        val dur = libraryState?.durationMs ?: 0L
        if (dur > 0L && pos > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.bg2)
        ) {
            AsyncImage(
                model = currentModel,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                onError = {
                    if (currentModel != fallbackUrl) currentModel = fallbackUrl
                },
                modifier = Modifier.fillMaxSize()
            )
            if (onToggleWatchLater != null) {
                val saved = libraryState?.watchLater == true
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(30.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (saved) colors.accent else colors.overlayBadgeBg)
                        .clickable { onToggleWatchLater() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (saved) HtIcons.Check else HtIcons.WatchLater,
                        contentDescription = "Watch later",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (video.durationS > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.overlayBadgeBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = formatDuration(video.durationS),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            if (progress > 0.02f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color(0x66FFFFFF))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(colors.accent)
                    )
                }
            }
        }
        Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
        Text(
            text = video.title,
            color = colors.text,
            style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        val metaParts = buildList {
            if (video.channel.isNotBlank()) add(video.channel)
            if (video.views > 0L) add("${formatCount(video.views)} views")
            if (video.publishedYear > 0) add(video.publishedYear.toString())
        }
        if (metaParts.isNotEmpty()) {
            Text(
                text = metaParts.joinToString(" • "),
                color = colors.muted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!compact && (video.hnRecommenders > 0 || video.whyHn.isNotBlank())) {
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (video.hnRecommenders > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.bg2)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${video.hnRecommenders} HN rec${if (video.hnRecommenders == 1) "" else "s"}",
                            color = colors.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (video.shelfLife == "evergreen") {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.bg2)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "Evergreen",
                            color = colors.muted,
                            fontSize = 11.sp
                        )
                    }
                }
                if (video.contentType.isNotBlank()) {
                    Text(
                        text = video.contentType.replaceFirstChar { it.uppercase() },
                        color = colors.muted,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun MosaicThumbnail(
    coverVids: List<String>,
    count: Int,
    modifier: Modifier = Modifier
) {
    val colors = LocalHtColors.current
    val four = (coverVids + listOf("", "", "", "")).take(4)
    Box(
        modifier = modifier
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bg2)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                four.take(2).forEach { vid ->
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().padding(0.5.dp)) {
                        if (vid.isNotBlank()) {
                            AsyncImage(
                                model = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                four.drop(2).take(2).forEach { vid ->
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().padding(0.5.dp)) {
                        if (vid.isNotBlank()) {
                            AsyncImage(
                                model = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.overlayBadgeBg)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = "$count videos",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun StanceBadge(stance: String, modifier: Modifier = Modifier) {
    val colors = LocalHtColors.current
    val (label, bg, fg) = when (stance) {
        "strong_rec" -> Triple("Strongly recommends", colors.accent.copy(alpha = 0.16f), colors.accent)
        "rec" -> Triple("Recommends", colors.good.copy(alpha = 0.16f), colors.good)
        "reference" -> Triple("Cites", colors.bg3, colors.muted)
        "joke" -> Triple("Joke", colors.bg3, colors.muted)
        "critical" -> Triple("Critical", colors.danger.copy(alpha = 0.16f), colors.danger)
        else -> Triple(stance, colors.bg3, colors.muted)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(text = label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun VideoCardSkeleton(modifier: Modifier = Modifier) {
    val colors = LocalHtColors.current
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.bg2.copy(alpha = alpha))
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .height(14.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.bg2.copy(alpha = alpha))
        )
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.58f)
                .height(12.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.bg2.copy(alpha = alpha))
        )
    }
}

@Composable
fun MiniPlayer(
    playerState: PlayerUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalHtColors.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onExpand),
        color = colors.bg2,
        shadowElevation = 6.dp
    ) {
        Column {
            MiniPlayerProgressBar(progressFlow)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = playerState.thumbnailUrl.ifBlank {
                        playerState.currentVid?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(78.dp)
                        .height(44.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.bg3)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playerState.title,
                        color = colors.text,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(playerState.channel)
                            if (playerState.audioOnly) append(" • Audio")
                            if (playerState.isPlayingOffline) append(" • Offline")
                        },
                        color = colors.muted,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onTogglePlay) {
                    Icon(
                        imageVector = if (playerState.isPlaying) HtIcons.Pause else HtIcons.Play,
                        contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                        tint = colors.text
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(HtIcons.Close, contentDescription = "Close player", tint = colors.muted)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(progressFlow: StateFlow<PlaybackProgress>) {
    val colors = LocalHtColors.current
    val prog by progressFlow.collectAsState()
    val fraction = if (prog.durationMs > 0L) {
        (prog.positionMs.toFloat() / prog.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    LinearProgressIndicator(
        progress = { fraction },
        modifier = Modifier.fillMaxWidth().height(2.dp),
        color = colors.accent,
        trackColor = colors.bg3
    )
}

@Composable
fun SponsorSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    segments: List<SponsorSegment>,
    chapters: List<VideoChapter>,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalHtColors.current
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    var widthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    val fraction = if (dragging) dragFraction else if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val bufFraction = if (durationMs > 0L) {
        (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val scrubMs = (dragFraction * durationMs).toLong().coerceAtLeast(0L)
    val activeChapter = remember(scrubMs, chapters) {
        chapters.lastOrNull { it.startMs <= scrubMs }?.title.orEmpty()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { widthPx = it.width }
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    if (durationMs > 0L) {
                        val f = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onSeek((f * durationMs).toLong())
                    }
                }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        dragFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragging = false
                        if (durationMs > 0L) onSeek((dragFraction * durationMs).toLong())
                    },
                    onDragCancel = { dragging = false }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (dragging && durationMs > 0L) {
            val pillLabel = if (activeChapter.isNotBlank()) {
                "${formatDurationMs(scrubMs)} • $activeChapter"
            } else {
                formatDurationMs(scrubMs)
            }
            val estHalfWidth = with(density) { 48.dp.roundToPx() }
            val maxOffset = (widthPx - estHalfWidth * 2).coerceAtLeast(0)
            val offsetX = ((dragFraction * widthPx).toInt() - estHalfWidth).coerceIn(0, maxOffset)
            val offsetY = with(density) { (-34).dp.roundToPx() }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(offsetX, offsetY) }
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xE6141414))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = pillLabel,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(20.dp)) {
            val cy = size.height / 2f
            val trackH = 4.dp.toPx()
            val top = cy - trackH / 2f
            // Base track
            drawRect(color = Color(0x66FFFFFF), topLeft = Offset(0f, top), size = Size(size.width, trackH))
            // Buffered bar
            drawRect(color = Color(0x99FFFFFF), topLeft = Offset(0f, top), size = Size(size.width * bufFraction, trackH))
            // SponsorBlock colored segment bands
            if (durationMs > 0L) {
                segments.forEach { seg ->
                    val s = (seg.startMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    val e = (seg.endMs.toFloat() / durationMs.toFloat()).coerceIn(s, 1f)
                    val w = ((e - s) * size.width).coerceAtLeast(3.dp.toPx())
                    drawRect(
                        color = Color(seg.category.colorArgb).copy(alpha = 0.85f),
                        topLeft = Offset(s * size.width, top - 1.dp.toPx()),
                        size = Size(w, trackH + 2.dp.toPx())
                    )
                }
                // Chapter tick markers
                chapters.forEach { ch ->
                    val x = (ch.startMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) * size.width
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(x, top - 1.dp.toPx()),
                        size = Size(2.dp.toPx(), trackH + 2.dp.toPx())
                    )
                }
            }
            // Played bar
            drawRect(color = colors.accent, topLeft = Offset(0f, top), size = Size(size.width * fraction, trackH))
            // Thumb
            drawCircle(
                color = colors.accent,
                radius = if (dragging) 8.dp.toPx() else 6.dp.toPx(),
                center = Offset(size.width * fraction, cy)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(
    current: VideoFilter,
    onApply: (VideoFilter) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalHtColors.current
    var draft by remember(current) { mutableStateOf(current) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.bg) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Filters & Sort", style = MaterialTheme.typography.titleLarge, color = colors.text)
                TextButton(onClick = { draft = VideoFilter(areaId = draft.areaId, categoryId = draft.categoryId) }) {
                    Text("Reset", color = colors.accent)
                }
            }
            Spacer(Modifier.height(10.dp))

            FilterGroupTitle("Upload date")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("" to "Any", "year" to "Past year", "2020s" to "2020s", "2010s" to "2010s", "2000s" to "2000s").forEach { (k, lbl) ->
                    HtChip(lbl, draft.date == k, onClick = { draft = draft.copy(date = k) })
                }
            }

            Spacer(Modifier.height(14.dp))
            FilterGroupTitle("Type")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "" to "Any", "talk" to "Talk", "lecture" to "Lecture", "course" to "Course",
                    "explainer" to "Explainer", "tutorial" to "Tutorial", "documentary" to "Documentary",
                    "interview" to "Interview", "demo" to "Demo", "commentary" to "Commentary",
                    "comedy" to "Comedy", "music" to "Music"
                ).forEach { (k, lbl) ->
                    HtChip(lbl, draft.contentType == k, onClick = { draft = draft.copy(contentType = k) })
                }
            }

            Spacer(Modifier.height(14.dp))
            FilterGroupTitle("Duration")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("" to "Any", "short" to "< 4 min", "medium" to "4–20 min", "long" to "20–60 min", "xlong" to "> 1 hour").forEach { (k, lbl) ->
                    HtChip(lbl, draft.duration == k, onClick = { draft = draft.copy(duration = k) })
                }
            }

            Spacer(Modifier.height(14.dp))
            FilterGroupTitle("Features")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HtChip("Hidden gems", draft.gemsOnly, onClick = { draft = draft.copy(gemsOnly = !draft.gemsOnly) })
                HtChip("Evergreen only", draft.evergreenOnly, onClick = { draft = draft.copy(evergreenOnly = !draft.evergreenOnly) })
            }

            Spacer(Modifier.height(14.dp))
            FilterGroupTitle("Sort by")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoSort.entries.forEach { sort ->
                    HtChip(sort.label, draft.sort == sort, onClick = { draft = draft.copy(sort = sort) })
                }
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { onApply(draft); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Apply filters", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun FilterGroupTitle(title: String) {
    Text(
        text = title.uppercase(),
        color = LocalHtColors.current.muted,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadOptionsSheet(
    options: List<DownloadOption>,
    subtitles: List<SubtitleTrack>,
    onSelect: (DownloadOption, SubtitleTrack?) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalHtColors.current
    var includeSub by remember { mutableStateOf(false) }
    val preferredSub = remember(subtitles) {
        subtitles.firstOrNull { it.languageTag.startsWith("en") && !it.isAutoGenerated }
            ?: subtitles.firstOrNull { it.languageTag.startsWith("en") }
            ?: subtitles.firstOrNull()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.bg) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text("Download video / audio", style = MaterialTheme.typography.titleLarge, color = colors.text)
            Text(
                "Saved to Downloads/HackerTube • remuxed cleanly on-device",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted
            )
            if (preferredSub != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { includeSub = !includeSub }
                ) {
                    Checkbox(checked = includeSub, onCheckedChange = { includeSub = it })
                    Text("Include subtitles (${preferredSub.displayName})", color = colors.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(10.dp))
            if (options.isEmpty()) {
                Text("Streams are still extracting… please try again in a moment.", color = colors.muted)
            } else {
                val videoOpts = options.filter { !it.isAudioOnly }
                val audioOpts = options.filter { it.isAudioOnly }
                if (videoOpts.isNotEmpty()) {
                    FilterGroupTitle("Video")
                    videoOpts.forEach { opt ->
                        DownloadOptionRow(opt) {
                            onSelect(opt, if (includeSub) preferredSub else null)
                            onDismiss()
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (audioOpts.isNotEmpty()) {
                    FilterGroupTitle("Audio only")
                    audioOpts.forEach { opt ->
                        DownloadOptionRow(opt) {
                            onSelect(opt, null)
                            onDismiss()
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun DownloadOptionRow(option: DownloadOption, onClick: () -> Unit) {
    val colors = LocalHtColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(colors.bg2),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (option.isAudioOnly) HtIcons.Headphones else HtIcons.Download,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(option.label, color = colors.text, style = MaterialTheme.typography.titleSmall)
            Text(option.subLabel, color = colors.muted, style = MaterialTheme.typography.bodySmall)
        }
        if (option.estimatedBytes > 0L) {
            Text(
                formatBytes(option.estimatedBytes),
                color = colors.muted,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistPickerSheet(
    playlists: List<UserPlaylistEntity>,
    containingIds: Set<Long>,
    onToggle: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalHtColors.current
    var newName by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.bg) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Text("Save to playlist", style = MaterialTheme.typography.titleLarge, color = colors.text)
            Spacer(Modifier.height(12.dp))
            playlists.forEach { pl ->
                val checked = pl.id in containingIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggle(pl.id) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = checked, onCheckedChange = { onToggle(pl.id) })
                    Text(pl.name, color = colors.text, style = MaterialTheme.typography.bodyLarge)
                }
            }
            HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("New playlist name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = {
                        if (newName.isNotBlank()) {
                            onCreate(newName)
                            newName = ""
                        }
                    }
                ) { Text("Create") }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun HorizontalChipBar(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        content()
    }
}

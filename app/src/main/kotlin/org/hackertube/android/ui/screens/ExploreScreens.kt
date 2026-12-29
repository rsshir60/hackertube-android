package org.hackertube.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.hackertube.android.download.AppDownloadManager
import org.hackertube.android.download.BatchDownloadRequest
import org.hackertube.android.player.ActiveQueueItem
import org.hackertube.android.player.PlayerController
import org.hackertube.android.ui.components.FilterSheet
import org.hackertube.android.ui.components.HorizontalChipBar
import org.hackertube.android.ui.components.HtChip
import org.hackertube.android.ui.components.HtIcons
import org.hackertube.android.ui.components.MosaicThumbnail
import org.hackertube.android.ui.components.VideoCard
import org.hackertube.android.ui.theme.LocalHtColors
import org.hackertube.android.ui.viewmodel.ExploreViewModel
import org.hackertube.data.model.ThumbnailSource
import org.hackertube.data.model.VideoFilter
import org.hackertube.data.model.thumbnailUrlFor
import org.koin.compose.koinInject

@Composable
fun CategoriesScreen(
    vm: ExploreViewModel,
    onOpenArea: (String) -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenLongs: () -> Unit
) {
    val colors = LocalHtColors.current
    val areas by vm.areas.collectAsState()
    val loading by vm.loading.collectAsState()

    LaunchedEffect(Unit) {
        if (areas.isEmpty()) vm.loadAllAreas()
    }

    if (loading && areas.isEmpty()) {
        Box(Modifier.fillMaxSize().background(colors.bg), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = colors.accent)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Categories", style = MaterialTheme.typography.headlineSmall, color = colors.text)
                    Text("${areas.size} areas • ${areas.sumOf { it.categories.size }} topics", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                }
                OutlinedButton(onClick = onOpenLongs) {
                    Icon(HtIcons.Longs, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Longs 1h+")
                }
            }
        }
        items(areas, key = { it.area.id }) { awc ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bg2)
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenArea(awc.area.id) }
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        awc.area.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.text,
                        modifier = Modifier.weight(1f)
                    )
                    Text("${awc.area.videoCount}", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                }
                awc.categories.forEach { cat ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onOpenCategory(cat.id) }
                            .padding(vertical = 5.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(cat.name, style = MaterialTheme.typography.bodyMedium, color = colors.muted, modifier = Modifier.weight(1f))
                        Text("${cat.videoCount}", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    }
                }
            }
        }
    }
}

@Composable
fun ScopedVideoListScreen(
    loadKey: String,
    title: String,
    subtitle: String?,
    vm: ExploreViewModel,
    columns: Int,
    thumbnailSource: ThumbnailSource,
    subCategories: List<Pair<String, String>> = emptyList(),
    onOpenCategory: ((String) -> Unit)? = null,
    onOpenVideo: (String) -> Unit,
    onBack: () -> Unit,
    onLoad: () -> Unit,
    onApplyFilter: (VideoFilter) -> Unit
) {
    val colors = LocalHtColors.current
    val feed by vm.areaFeed.collectAsState()
    var showFilters by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val total = gridState.layoutInfo.totalItemsCount
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && last >= total - 6
        }
    }

    LaunchedEffect(loadKey) { onLoad() }
    LaunchedEffect(nearEnd) { if (nearEnd) vm.loadMoreScoped() }

    Column(modifier = Modifier.fillMaxSize().background(colors.bg)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(HtIcons.Back, contentDescription = "Back", tint = colors.text) }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 1)
                }
            }
            HtChip("Filters", feed.filter.activeCount > 0, onClick = { showFilters = true }, modifier = Modifier.padding(end = 8.dp))
        }
        if (subCategories.isNotEmpty() && onOpenCategory != null) {
            HorizontalChipBar {
                subCategories.forEach { (id, name) ->
                    HtChip(name, false, onClick = { onOpenCategory(id) })
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(feed.items.distinctBy { it.vid }, key = { it.vid }) { v ->
                VideoCard(
                    video = v,
                    thumbnailSource = thumbnailSource,
                    onClick = { onOpenVideo(v.vid) }
                )
            }
        }
    }

    if (showFilters) {
        FilterSheet(feed.filter, onApply = onApplyFilter, onDismiss = { showFilters = false })
    }
}

@Composable
fun PlaylistsScreen(
    vm: ExploreViewModel,
    columns: Int,
    onOpenPlaylist: (String) -> Unit
) {
    val colors = LocalHtColors.current
    val playlists by vm.playlists.collectAsState()
    val startHere = remember(playlists) { playlists.filter { it.tier == "start" } }
    val deepDives = remember(playlists) { playlists.filter { it.tier != "start" } }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Text("Playlists", style = MaterialTheme.typography.headlineSmall, color = colors.text)
            Text(
                "Curated from what Hacker News recommends, each in a deliberate order.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted
            )
        }
        if (startHere.isNotEmpty()) {
            item { Text("Start here", style = MaterialTheme.typography.titleLarge, color = colors.text) }
            items(startHere.chunked(columns.coerceAtMost(2))) { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { pl ->
                        PlaylistCard(pl, onClick = { onOpenPlaylist(pl.slug) }, modifier = Modifier.weight(1f))
                    }
                    if (row.size < columns.coerceAtMost(2)) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (deepDives.isNotEmpty()) {
            item { Text("Deep dives", style = MaterialTheme.typography.titleLarge, color = colors.text) }
            items(deepDives.chunked(columns.coerceAtMost(2))) { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { pl ->
                        PlaylistCard(pl, onClick = { onOpenPlaylist(pl.slug) }, modifier = Modifier.weight(1f))
                    }
                    if (row.size < columns.coerceAtMost(2)) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PlaylistCard(
    pl: org.hackertube.data.db.PlaylistEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalHtColors.current
    Column(modifier = modifier.clickable(onClick = onClick)) {
        MosaicThumbnail(coverVids = pl.coverVidsCsv.split(',').filter { it.isNotBlank() }, count = pl.count)
        Spacer(Modifier.height(8.dp))
        Text(pl.title, style = MaterialTheme.typography.titleMedium, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val hours = pl.minutes / 60
        val mins = pl.minutes % 60
        Text(
            if (hours > 0) "${hours}h ${mins}m • ${pl.count} videos" else "${mins}m • ${pl.count} videos",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted
        )
        if (pl.pitch.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(pl.pitch, style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun PlaylistDetailScreen(
    slug: String,
    vm: ExploreViewModel,
    thumbnailSource: ThumbnailSource,
    onOpenVideo: (String, String) -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalHtColors.current
    val detail by vm.playlistDetail.collectAsState()
    val playerController: PlayerController = koinInject()
    val downloadManager: AppDownloadManager = koinInject()
    val scope = rememberCoroutineScope()
    var batchStatus by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(slug) { vm.loadPlaylist(slug) }

    val pair = detail
    if (pair == null || pair.first.slug != slug) {
        Box(Modifier.fillMaxSize().background(colors.bg), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = colors.accent)
        }
        return
    }
    val (pl, items) = pair

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.bg),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item {
            Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(HtIcons.Back, contentDescription = "Back", tint = colors.text) }
                Text("Playlists", color = colors.muted, style = MaterialTheme.typography.bodyMedium)
            }
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                MosaicThumbnail(pl.coverVidsCsv.split(',').filter { it.isNotBlank() }, pl.count)
                Spacer(Modifier.height(14.dp))
                Text(pl.title, style = MaterialTheme.typography.headlineSmall, color = colors.text)
                Spacer(Modifier.height(6.dp))
                if (pl.intro.isNotBlank() || pl.pitch.isNotBlank()) {
                    Text(pl.intro.ifBlank { pl.pitch }, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (items.isNotEmpty()) {
                                val queue = items.map {
                                    ActiveQueueItem(it.video.vid, it.video.title, it.video.channel, thumbnailUrlFor(it.video.vid, thumbnailSource))
                                }
                                playerController.playQueue(queue, 0)
                                onOpenVideo(items.first().video.vid, slug)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                    ) {
                        Icon(HtIcons.Play, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play all", color = Color.White)
                    }
                    OutlinedButton(onClick = {
                        if (items.isNotEmpty()) {
                            val shuffled = items.shuffled()
                            val queue = shuffled.map {
                                ActiveQueueItem(it.video.vid, it.video.title, it.video.channel, thumbnailUrlFor(it.video.vid, thumbnailSource))
                            }
                            playerController.playQueue(queue, 0)
                            onOpenVideo(shuffled.first().video.vid, slug)
                        }
                    }) {
                        Icon(HtIcons.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle")
                    }
                    IconButton(onClick = {
                        batchStatus = "Queueing ${items.size} downloads…"
                        scope.launch {
                            val reqs = items.map { item ->
                                BatchDownloadRequest(
                                    vid = item.video.vid,
                                    title = item.video.title,
                                    channel = item.video.channel,
                                    thumbnailUrl = thumbnailUrlFor(item.video.vid, thumbnailSource)
                                )
                            }
                            val ok = downloadManager.enqueueQuickBatch(reqs)
                            batchStatus = "Queued $ok/${items.size} downloads (sequential)"
                        }
                    }) {
                        Icon(HtIcons.Download, contentDescription = "Download all", tint = colors.text)
                    }
                }
                if (batchStatus != null) {
                    Text(batchStatus!!, color = colors.accent, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        itemsIndexed(items.distinctBy { it.video.vid }, key = { _, it -> it.video.vid }) { index, item ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenVideo(item.video.vid, slug) }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Text("${index + 1}", color = colors.muted, modifier = Modifier.width(24.dp), style = MaterialTheme.typography.bodySmall)
                    Column(modifier = Modifier.weight(1f)) {
                        VideoCard(
                            video = item.video,
                            thumbnailSource = thumbnailSource,
                            onClick = { onOpenVideo(item.video.vid, slug) },
                            compact = true
                        )
                        if (item.note.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                item.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.text.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.bg2)
                                    .padding(8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

package org.hackertube.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.hackertube.android.ui.components.FilterSheet
import org.hackertube.android.ui.components.HorizontalChipBar
import org.hackertube.android.ui.components.HtChip
import org.hackertube.android.ui.components.HtIcons
import org.hackertube.android.ui.components.VideoCard
import org.hackertube.android.ui.components.VideoCardSkeleton
import org.hackertube.android.ui.theme.LocalHtColors
import org.hackertube.android.ui.viewmodel.HomeViewModel
import org.hackertube.data.model.VideoFilter
import org.hackertube.data.model.VideoSort

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: HomeViewModel,
    columns: Int,
    scrollToTopTick: Int = 0,
    onOpenVideo: (String) -> Unit
) {
    val colors = LocalHtColors.current
    val feed by vm.feed.collectAsState()
    val settings by vm.settings.collectAsState()
    val importState by vm.importState.collectAsState()
    val libStates by vm.libraryStates.collectAsState()
    val areas by vm.areas.collectAsState()
    val catalogError by vm.catalogError.collectAsState()
    var showFilters by remember { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val total = gridState.layoutInfo.totalItemsCount
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && last >= total - 6
        }
    }
    LaunchedEffect(nearEnd) {
        if (nearEnd) vm.loadMore()
    }
    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > 0) gridState.animateScrollToItem(0)
    }

    Column(modifier = Modifier.fillMaxSize().background(colors.bg)) {
        if (importState.running) {
            Column(modifier = Modifier.fillMaxWidth().background(colors.bg2).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(importState.stage, color = colors.text, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { importState.progress },
                    color = colors.accent,
                    trackColor = colors.bg3,
                    modifier = Modifier.fillMaxWidth().height(3.dp)
                )
            }
        }

        catalogError?.let { err ->
            Row(
                modifier = Modifier.fillMaxWidth().background(colors.danger.copy(alpha = 0.14f)).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(err, color = colors.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 2)
                androidx.compose.material3.TextButton(onClick = {
                    vm.clearCatalogError()
                    vm.refresh(newSeed = false)
                }) { Text("Retry", color = colors.accent) }
                androidx.compose.material3.TextButton(onClick = { vm.clearCatalogError() }) {
                    Text("Dismiss", color = colors.muted)
                }
            }
        }

        HorizontalChipBar {
            HtChip(
                label = if (feed.filter.activeCount > 0) "Filters (${feed.filter.activeCount})" else "Filters",
                selected = feed.filter.activeCount > 0,
                onClick = { showFilters = true }
            )
            HtChip(
                label = "All",
                selected = feed.filter.activeCount == 0 && feed.filter.areaId.isBlank(),
                onClick = { vm.applyFilter(VideoFilter()) }
            )
            HtChip(
                label = "Evergreen",
                selected = feed.filter.evergreenOnly,
                onClick = { vm.applyFilter(feed.filter.copy(evergreenOnly = !feed.filter.evergreenOnly)) }
            )
            HtChip(
                label = "Hidden gems",
                selected = feed.filter.gemsOnly,
                onClick = { vm.applyFilter(feed.filter.copy(gemsOnly = !feed.filter.gemsOnly)) }
            )
            HtChip(
                label = "Top HN",
                selected = feed.filter.sort == VideoSort.HN,
                onClick = {
                    val next = if (feed.filter.sort == VideoSort.HN) VideoSort.BEST else VideoSort.HN
                    vm.applyFilter(feed.filter.copy(sort = next))
                }
            )
            HtChip(
                label = "Longs (1h+)",
                selected = feed.filter.duration == "xlong",
                onClick = {
                    val next = if (feed.filter.duration == "xlong") "" else "xlong"
                    vm.applyFilter(feed.filter.copy(duration = next))
                }
            )
            listOf("talk" to "Talks", "lecture" to "Lectures", "documentary" to "Docs").forEach { (k, lbl) ->
                HtChip(
                    label = lbl,
                    selected = feed.filter.contentType == k,
                    onClick = {
                        val next = if (feed.filter.contentType == k) "" else k
                        vm.applyFilter(feed.filter.copy(contentType = next))
                    }
                )
            }
            areas.take(8).forEach { area ->
                HtChip(
                    label = area.name.substringBefore(',').substringBefore('&').trim(),
                    selected = feed.filter.areaId == area.id,
                    onClick = {
                        val next = if (feed.filter.areaId == area.id) "" else area.id
                        vm.applyFilter(feed.filter.copy(areaId = next))
                    }
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = feed.loading,
            onRefresh = { vm.refresh(newSeed = true) },
            modifier = Modifier.fillMaxSize()
        ) {
            if (feed.items.isEmpty() && (feed.loading || importState.running)) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    userScrollEnabled = false,
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(6) { VideoCardSkeleton() }
                }
            } else if (feed.items.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(HtIcons.Info, contentDescription = null, tint = colors.muted, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "No videos match these filters.",
                            color = colors.muted
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(feed.items, key = { it.vid }) { video ->
                        VideoCard(
                            video = video,
                            thumbnailSource = settings.thumbnailSource,
                            libraryState = libStates[video.vid],
                            onClick = { onOpenVideo(video.vid) },
                            onToggleWatchLater = { vm.toggleWatchLater(video.vid) }
                        )
                    }
                    if (feed.loadingMore) {
                        item(span = { GridItemSpan(columns) }) {
                            Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilters) {
        FilterSheet(
            current = feed.filter,
            onApply = { vm.applyFilter(it) },
            onDismiss = { showFilters = false }
        )
    }
}

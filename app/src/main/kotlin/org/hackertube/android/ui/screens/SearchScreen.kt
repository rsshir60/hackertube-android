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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import org.hackertube.android.ui.components.FilterSheet
import org.hackertube.android.ui.components.HtChip
import org.hackertube.android.ui.components.HtIcons
import org.hackertube.android.ui.components.VideoCard
import org.hackertube.android.ui.theme.LocalHtColors
import org.hackertube.android.ui.viewmodel.SearchViewModel
import org.hackertube.android.util.formatCount
import org.hackertube.android.util.formatDuration
import org.hackertube.data.model.ThumbnailSource

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    vm: SearchViewModel,
    thumbnailSource: ThumbnailSource,
    onOpenVideo: (String) -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalHtColors.current
    val state by vm.state.collectAsState()
    val recent by vm.recentSearches.collectAsState()
    var showFilters by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(colors.bg)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(HtIcons.Back, contentDescription = "Back", tint = colors.text) }
            OutlinedTextField(
                value = state.query,
                onValueChange = { vm.setQuery(it) },
                placeholder = { Text("Search HackerTube or YouTube…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.submitSearch() }),
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { vm.setQuery("") }) {
                            Icon(HtIcons.Close, contentDescription = "Clear", tint = colors.muted)
                        }
                    } else {
                        IconButton(onClick = { vm.submitSearch() }) {
                            Icon(HtIcons.Search, contentDescription = "Search", tint = colors.muted)
                        }
                    }
                },
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { showFilters = true }) {
                Icon(HtIcons.Filter, contentDescription = "Filters", tint = if (state.filter.activeCount > 0) colors.accent else colors.text)
            }
        }

        val tabs = listOf("Offline FTS", "Semantic (Live)", "YouTube")
        SecondaryTabRow(
            selectedTabIndex = state.tab,
            containerColor = colors.bg,
            contentColor = colors.text
        ) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = state.tab == idx,
                    onClick = { vm.setTab(idx) },
                    text = { Text(label, maxLines = 1, color = if (state.tab == idx) colors.accent else colors.muted) }
                )
            }
        }

        if (state.query.isBlank() && recent.isNotEmpty()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent searches", style = MaterialTheme.typography.titleSmall, color = colors.muted)
                    TextButton(onClick = { vm.clearRecent() }) { Text("Clear", color = colors.accent) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    recent.forEach { q ->
                        HtChip(q, false, onClick = { vm.setQuery(q); vm.submitSearch() })
                    }
                }
            }
        } else if (state.loading && state.localResults.isEmpty() && state.semanticResults.isEmpty() && state.ytResults.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent)
            }
        } else if (state.error != null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(state.error!!, color = colors.danger)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                when (state.tab) {
                    0 -> items(state.localResults.distinctBy { it.vid }, key = { it.vid }) { v ->
                        VideoCard(v, thumbnailSource, onClick = { onOpenVideo(v.vid) }, onToggleWatchLater = { vm.toggleWatchLater(v.vid) })
                    }
                    1 -> items(state.semanticResults.distinctBy { it.vid }, key = { it.vid }) { v ->
                        VideoCard(v, thumbnailSource, onClick = { onOpenVideo(v.vid) }, onToggleWatchLater = { vm.toggleWatchLater(v.vid) })
                    }
                    2 -> {
                        items(state.ytResults.distinctBy { it.videoId }, key = { it.videoId }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenVideo(item.videoId) },
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(150.dp)
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.bg2)
                                ) {
                                    AsyncImage(
                                        model = item.thumbnailUrl,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (item.durationSeconds > 0L) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(4.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(colors.overlayBadgeBg)
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text(formatDuration(item.durationSeconds), color = Color.White, fontSize = 10.sp)
                                        }
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "${item.channel} • ${formatCount(item.viewCount)} views",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.muted,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (state.ytNextPage != null) {
                            item {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    TextButton(onClick = { vm.loadMoreYouTube() }) { Text("Load more", color = colors.accent) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilters) {
        FilterSheet(state.filter, onApply = { vm.setFilter(it) }, onDismiss = { showFilters = false })
    }
}

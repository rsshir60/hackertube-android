package org.hackertube.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import coil3.compose.AsyncImage
import org.hackertube.android.player.ActiveQueueItem
import org.hackertube.android.player.PlayerController
import org.hackertube.android.ui.components.HtIcons
import org.hackertube.android.ui.components.VideoCard
import org.hackertube.android.ui.theme.LocalHtColors
import org.hackertube.android.ui.viewmodel.DownloadsViewModel
import org.hackertube.android.ui.viewmodel.LibraryViewModel
import org.hackertube.android.util.formatBytes
import org.hackertube.android.util.formatEta
import org.hackertube.data.db.DownloadEntity
import org.hackertube.data.db.UserPlaylistEntity
import org.hackertube.data.model.ThumbnailSource
import org.hackertube.data.model.thumbnailUrlFor
import org.koin.compose.koinInject

@OptIn(UnstableApi::class)
@Composable
fun LibraryScreen(
    vm: LibraryViewModel,
    thumbnailSource: ThumbnailSource,
    onShowMessage: (String) -> Unit = {},
    onOpenVideo: (String) -> Unit,
    onOpenDownloads: () -> Unit
) {
    val colors = LocalHtColors.current
    val playerController: PlayerController = koinInject()
    val liked by vm.liked.collectAsState()
    val watchLater by vm.watchLater.collectAsState()
    val history by vm.history.collectAsState()
    val playlists by vm.userPlaylists.collectAsState()
    val message by vm.message.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var newPlaylistName by remember { mutableStateOf("") }
    var selectedPlaylist by remember { mutableStateOf<UserPlaylistEntity?>(null) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var playlistPendingDelete by remember { mutableStateOf<UserPlaylistEntity?>(null) }

    LaunchedEffect(message) {
        message?.let {
            onShowMessage(it)
            vm.consumeMessage()
        }
    }

    BackHandler(enabled = tab == 3 && selectedPlaylist != null) {
        selectedPlaylist = null
    }

    Column(modifier = Modifier.fillMaxSize().background(colors.bg)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Library", style = MaterialTheme.typography.headlineSmall, color = colors.text)
            TextButton(onClick = onOpenDownloads) {
                Icon(HtIcons.Download, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Downloads", color = colors.accent)
            }
        }

        val tabs = listOf("Watch later (${watchLater.size})", "Liked (${liked.size})", "History", "Lists")
        SecondaryTabRow(selectedTabIndex = tab, containerColor = colors.bg, contentColor = colors.text) {
            tabs.forEachIndexed { idx, lbl ->
                Tab(
                    selected = tab == idx,
                    onClick = { tab = idx },
                    text = { Text(lbl, maxLines = 1, fontSize = 12.sp, color = if (tab == idx) colors.accent else colors.muted) }
                )
            }
        }

        when (tab) {
            0 -> {
                if (watchLater.isEmpty()) {
                    EmptyHint("Nothing saved to Watch later yet.")
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        item {
                            TextButton(onClick = { vm.queueWatchLaterDownloads() }) {
                                Icon(HtIcons.Download, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Download all Watch later", color = colors.accent)
                            }
                        }
                        items(watchLater.distinctBy { it.vid }, key = { it.vid }) { v ->
                            VideoCard(v, thumbnailSource, onClick = { onOpenVideo(v.vid) }, onToggleWatchLater = { vm.toggleWatchLater(v.vid) })
                        }
                    }
                }
            }
            1 -> {
                if (liked.isEmpty()) EmptyHint("Videos you like appear here.")
                else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    items(liked.distinctBy { it.vid }, key = { it.vid }) { v ->
                        VideoCard(v, thumbnailSource, onClick = { onOpenVideo(v.vid) })
                    }
                }
            }
            2 -> {
                if (history.isEmpty()) EmptyHint("Your watch history is empty.")
                else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    item {
                        TextButton(onClick = { confirmClearHistory = true }) { Text("Clear history", color = colors.danger) }
                    }
                    items(history.distinctBy { it.vid }, key = { it.vid }) { v ->
                        VideoCard(v, thumbnailSource, onClick = { onOpenVideo(v.vid) })
                    }
                }
            }
            3 -> {
                val activePl = selectedPlaylist
                if (activePl != null) {
                    val plVideos by remember(activePl.id) { vm.observeUserPlaylistVideos(activePl.id) }.collectAsState(initial = emptyList())
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        item {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { selectedPlaylist = null }) {
                                    Icon(HtIcons.Back, contentDescription = "Back to playlists", tint = colors.text)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(activePl.name, style = MaterialTheme.typography.titleLarge, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${plVideos.size} video${if (plVideos.size == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                                }
                                IconButton(onClick = { playlistPendingDelete = activePl }) {
                                    Icon(HtIcons.Delete, contentDescription = "Delete playlist", tint = colors.muted)
                                }
                            }
                            if (plVideos.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            val queue = plVideos.map {
                                                ActiveQueueItem(it.vid, it.title, it.channel, thumbnailUrlFor(it.vid, thumbnailSource, it.thumbnailUrl))
                                            }
                                            playerController.playQueue(queue, 0)
                                            onOpenVideo(plVideos.first().vid)
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                                    ) {
                                        Icon(HtIcons.Play, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Play all", color = Color.White)
                                    }
                                    OutlinedButton(onClick = {
                                        val shuffled = plVideos.shuffled()
                                        val queue = shuffled.map {
                                            ActiveQueueItem(it.vid, it.title, it.channel, thumbnailUrlFor(it.vid, thumbnailSource, it.thumbnailUrl))
                                        }
                                        playerController.playQueue(queue, 0)
                                        onOpenVideo(shuffled.first().vid)
                                    }) {
                                        Icon(HtIcons.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Shuffle")
                                    }
                                }
                            }
                        }
                        if (plVideos.isEmpty()) {
                            item {
                                Text("No videos in this playlist yet. Save videos from Watch screen.", color = colors.muted, modifier = Modifier.padding(top = 24.dp))
                            }
                        } else {
                            items(plVideos.distinctBy { it.vid }, key = { it.vid }) { v ->
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                    VideoCard(
                                        video = v,
                                        thumbnailSource = thumbnailSource,
                                        onClick = { onOpenVideo(v.vid) },
                                        compact = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { vm.toggleVideoInPlaylist(activePl.id, v.vid) }) {
                                        Icon(HtIcons.Close, contentDescription = "Remove from playlist", tint = colors.muted)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newPlaylistName,
                                    onValueChange = { newPlaylistName = it },
                                    placeholder = { Text("New custom playlist") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        if (newPlaylistName.isNotBlank()) {
                                            vm.createPlaylist(newPlaylistName)
                                            newPlaylistName = ""
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                                ) { Text("Add", color = Color.White) }
                            }
                        }
                        if (playlists.isEmpty()) {
                            item {
                                Text("Create a playlist above to organize favorite videos.", color = colors.muted, modifier = Modifier.padding(top = 20.dp))
                            }
                        }
                        items(playlists, key = { it.id }) { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.bg2)
                                    .clickable { selectedPlaylist = pl }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(HtIcons.Playlists, contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.name, style = MaterialTheme.typography.titleMedium, color = colors.text)
                                    if (pl.description.isNotBlank()) Text(pl.description, style = MaterialTheme.typography.bodySmall, color = colors.muted)
                                }
                                IconButton(onClick = { playlistPendingDelete = pl }) {
                                    Icon(HtIcons.Delete, contentDescription = "Delete playlist", tint = colors.muted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("Clear watch history?") },
            text = { Text("This removes your local watch history and resume positions.") },
            confirmButton = {
                Button(
                    onClick = {
                        vm.clearHistory()
                        confirmClearHistory = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.danger)
                ) { Text("Clear", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) { Text("Cancel") }
            }
        )
    }

    playlistPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { playlistPendingDelete = null },
            title = { Text("Delete \"${target.name}\"?") },
            text = { Text("Removes this custom playlist and its saved list of videos.") },
            confirmButton = {
                Button(
                    onClick = {
                        vm.deletePlaylist(target.id)
                        if (selectedPlaylist?.id == target.id) selectedPlaylist = null
                        playlistPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.danger)
                ) { Text("Delete", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { playlistPendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun DownloadsScreen(
    vm: DownloadsViewModel,
    onShowMessage: (String) -> Unit = {},
    onOpenVideo: (String) -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalHtColors.current
    val ctx = LocalContext.current
    val downloads by vm.downloads.collectAsState()
    val totalBytes by vm.totalBytes.collectAsState()
    var pendingDelete by remember { mutableStateOf<DownloadEntity?>(null) }
    var deleteDiskFile by remember { mutableStateOf(true) }

    Column(modifier = Modifier.fillMaxSize().background(colors.bg)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(HtIcons.Back, contentDescription = "Back", tint = colors.text) }
            Column(modifier = Modifier.weight(1f)) {
                Text("Downloads", style = MaterialTheme.typography.titleLarge, color = colors.text)
                Text("Offline storage used: ${formatBytes(totalBytes)}", style = MaterialTheme.typography.bodySmall, color = colors.muted)
            }
        }

        if (downloads.isEmpty()) {
            EmptyHint("No downloads yet. Open any video and tap Download.")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(downloads, key = { it.id }) { item ->
                    val progress = if (item.totalBytes > 0L) (item.downloadedBytes.toFloat() / item.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                    val itemMime = if (item.mode == "AUDIO") {
                        if (item.container.equals("m4a", true)) "audio/mp4" else "audio/webm"
                    } else {
                        "video/mp4"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.bg2)
                            .clickable(enabled = item.status == "COMPLETED") {
                                vm.playOffline(item)
                                onOpenVideo(item.vid)
                            }
                            .padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(
                                model = item.thumbnailUrl,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.width(104.dp).height(58.dp).clip(RoundedCornerShape(8.dp)).background(colors.bg3)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, color = colors.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.qualityLabel} • ${item.container.uppercase()} • ${item.status}",
                                    color = if (item.status == "COMPLETED") colors.accent else colors.muted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                if (item.status == "DOWNLOADING") {
                                    val eta = formatEta((item.totalBytes - item.downloadedBytes).coerceAtLeast(0L), item.speedBytesPerSec)
                                    val line = buildString {
                                        append("${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)} • ${formatBytes(item.speedBytesPerSec)}/s")
                                        if (eta.isNotEmpty()) append(" • $eta")
                                    }
                                    Text(line, color = colors.muted, fontSize = 11.sp)
                                }
                                if (item.errorMessage != null) {
                                    Text(item.errorMessage!!, color = colors.danger, fontSize = 11.sp, maxLines = 2)
                                }
                            }
                            if (item.status == "DOWNLOADING" || item.status == "QUEUED") {
                                IconButton(onClick = { vm.pause(item.id) }) { Icon(HtIcons.Pause, contentDescription = "Pause", tint = colors.text) }
                            } else if (item.status == "PAUSED" || item.status == "FAILED") {
                                IconButton(onClick = { vm.resume(item.id) }) { Icon(HtIcons.Refresh, contentDescription = "Retry/Resume", tint = colors.accent) }
                            } else if (item.status == "COMPLETED" && !item.localUri.isNullOrBlank()) {
                                val fileUri = Uri.parse(item.localUri)
                                IconButton(onClick = {
                                    val open = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(fileUri, itemMime)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { ctx.startActivity(open) }
                                        .onFailure { onShowMessage("No external player available") }
                                }) {
                                    Icon(HtIcons.OpenExternal, contentDescription = "Open externally", tint = colors.text)
                                }
                                IconButton(onClick = {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = itemMime
                                        putExtra(Intent.EXTRA_STREAM, fileUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { ctx.startActivity(Intent.createChooser(share, "Share downloaded file")) }
                                        .onFailure { onShowMessage("No app available to share file") }
                                }) {
                                    Icon(HtIcons.Share, contentDescription = "Share file", tint = colors.text)
                                }
                            }
                            IconButton(onClick = {
                                deleteDiskFile = true
                                pendingDelete = item
                            }) {
                                Icon(HtIcons.Delete, contentDescription = "Delete", tint = colors.muted)
                            }
                        }
                        if (item.status == "DOWNLOADING" || item.status == "MUXING" || item.status == "QUEUED") {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { if (item.status == "MUXING") 1f else progress },
                                color = colors.accent,
                                trackColor = colors.bg3,
                                modifier = Modifier.fillMaxWidth().height(3.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove download?") },
            text = {
                Column {
                    Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { deleteDiskFile = !deleteDiskFile }
                    ) {
                        Checkbox(checked = deleteDiskFile, onCheckedChange = { deleteDiskFile = it })
                        Text("Also delete file from device storage")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.delete(item.id, deleteFile = deleteDiskFile)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.danger)
                ) { Text("Remove", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = LocalHtColors.current.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

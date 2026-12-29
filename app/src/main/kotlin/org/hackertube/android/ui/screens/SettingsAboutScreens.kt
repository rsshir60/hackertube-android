package org.hackertube.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.hackertube.android.BuildConfig
import org.hackertube.android.DeveloperInfo
import org.hackertube.android.ui.components.HackerTubeWordmark
import org.hackertube.android.ui.components.HtChip
import org.hackertube.android.ui.components.HtIcons
import org.hackertube.android.ui.theme.LocalHtColors
import org.hackertube.android.ui.viewmodel.SettingsViewModel
import org.hackertube.data.model.ThemeMode
import org.hackertube.data.model.ThumbnailSource
import org.hackertube.data.sync.SeedImporter
import org.hackertube.sponsorblock.SegmentAction
import org.hackertube.sponsorblock.SponsorCategory

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    onShowMessage: (String) -> Unit = {},
    onOpenAbout: () -> Unit
) {
    val colors = LocalHtColors.current
    val ctx = LocalContext.current
    val settings by vm.settings.collectAsState()
    val videoCount by vm.videoCount.collectAsState()
    val syncMeta by vm.syncMeta.collectAsState()
    val statusMsg by vm.statusMessage.collectAsState()
    val scope = rememberCoroutineScope()

    var sbMirror by remember(settings.sponsorBlockMirrorUrl) { mutableStateOf(settings.sponsorBlockMirrorUrl) }
    var poTokenUrl by remember(settings.poTokenHelperUrl) { mutableStateOf(settings.poTokenHelperUrl) }
    var confirmResetSettings by remember { mutableStateOf(false) }

    LaunchedEffect(statusMsg) {
        statusMsg?.let {
            onShowMessage(it)
            vm.consumeMessage()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                val jsonStr = withContext(Dispatchers.IO) { vm.exportBackupJson() }
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use {
                        it.write(jsonStr.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open output file")
                }
                }.onSuccess {
                    vm.postStatus("Backup exported")
                }.onFailure {
                    vm.postStatus("Export failed: ${it.message}")
                }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    }
                }.onSuccess { raw ->
                    if (raw.isNotBlank()) vm.importBackupJson(raw)
                    else vm.postStatus("Selected backup file is empty")
                }.onFailure {
                    vm.postStatus("Could not read backup file: ${it.message}")
                }
            }
        }
    }
    val safFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }.onSuccess {
                vm.update { it.copy(downloadSafTreeUri = uri.toString()) }
                vm.postStatus("Download folder updated")
            }.onFailure {
                vm.postStatus("Could not persist folder permission: ${it.message}")
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Settings", style = MaterialTheme.typography.headlineSmall, color = colors.text)
                OutlinedButton(onClick = onOpenAbout) {
                    Icon(HtIcons.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("About")
                }
            }
        }

        // Appearance
        item {
            SectionCard("Appearance") {
                Text("Theme", style = MaterialTheme.typography.titleSmall, color = colors.text)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        HtChip(mode.label, settings.themeMode == mode, onClick = { vm.update { it.copy(themeMode = mode) } })
                    }
                }
                Spacer(Modifier.height(12.dp))
                SwitchRow("Material You dynamic colors", "Override HackerTube palette with Android 12+ wallpaper colors", settings.dynamicColor) { v ->
                    vm.update { it.copy(dynamicColor = v) }
                }
                Spacer(Modifier.height(8.dp))
                Text("Thumbnails", style = MaterialTheme.typography.titleSmall, color = colors.text)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThumbnailSource.entries.forEach { src ->
                        HtChip(src.label, settings.thumbnailSource == src, onClick = { vm.update { it.copy(thumbnailSource = src) } })
                    }
                }
                Spacer(Modifier.height(8.dp))
                SwitchRow("Hide short-lived news videos", "Matches hackertube.org default", settings.hideNewsShelfLife) { v ->
                    vm.update { it.copy(hideNewsShelfLife = v) }
                }
            }
        }

        // Playback
        item {
            SectionCard("Playback") {
                Text("Default max quality", style = MaterialTheme.typography.titleSmall, color = colors.text)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Auto", 2160 to "4K", 1440 to "1440p", 1080 to "1080p", 720 to "720p", 480 to "480p").forEach { (h, lbl) ->
                        HtChip(lbl, settings.defaultMaxHeight == h, onClick = { vm.update { it.copy(defaultMaxHeight = h) } })
                    }
                }
                Spacer(Modifier.height(10.dp))
                SwitchRow("Auto Picture-in-Picture", "Enter PiP on Home gesture (Android 12+)", settings.autoEnterPip) { v ->
                    vm.update { it.copy(autoEnterPip = v) }
                }
                SwitchRow("Remember playback position", "Resume videos where you left off", settings.rememberResumePosition) { v ->
                    vm.update { it.copy(rememberResumePosition = v) }
                }
            }
        }

        // SponsorBlock
        item {
            SectionCard("SponsorBlock") {
                SwitchRow("Enable SponsorBlock", "Privacy-preserving SHA-256 hash prefix lookup", settings.sponsorBlockEnabled) { v ->
                    vm.update { it.copy(sponsorBlockEnabled = v) }
                }
                SwitchRow("Show Undo toast on skip", "Lets you jump back if a skip was unwanted", settings.sponsorBlockShowUndoToast) { v ->
                    vm.update { it.copy(sponsorBlockShowUndoToast = v) }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = sbMirror,
                    onValueChange = { sbMirror = it },
                    label = { Text("SponsorBlock server URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = {
                    val trimmed = sbMirror.trim()
                    if (trimmed.isNotBlank() && !trimmed.startsWith("https://")) {
                        vm.postStatus("SponsorBlock URL must start with https://")
                    } else {
                        val effective = trimmed.ifBlank { org.hackertube.sponsorblock.SponsorBlockClient.DEFAULT_BASE_URL }
                        vm.update { it.copy(sponsorBlockMirrorUrl = effective) }
                        vm.postStatus("SponsorBlock server saved")
                    }
                }) {
                    Text("Save mirror URL", color = colors.accent)
                }
                HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 8.dp))
                Text("Category actions (tap to cycle)", style = MaterialTheme.typography.labelMedium, color = colors.muted)
                Spacer(Modifier.height(6.dp))
                SponsorCategory.entries.filter { it != SponsorCategory.CHAPTER }.forEach { cat ->
                    val current = settings.sponsorBlockCategoryActions[cat] ?: cat.defaultAction
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                val nextIdx = (SegmentAction.entries.indexOf(current) + 1) % SegmentAction.entries.size
                                val next = SegmentAction.entries[nextIdx]
                                vm.update { s ->
                                    s.copy(sponsorBlockCategoryActions = s.sponsorBlockCategoryActions + (cat to next))
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(Color(cat.colorArgb)))
                        Spacer(Modifier.width(10.dp))
                        Text(cat.label, color = colors.text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(current.label, color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        // Downloads
        item {
            SectionCard("Downloads") {
                SwitchRow("Wi-Fi only downloads", "Pause queued downloads on cellular data", settings.downloadWifiOnly) { v ->
                    vm.update { it.copy(downloadWifiOnly = v) }
                }
                Spacer(Modifier.height(8.dp))
                Text("Preferred audio format", style = MaterialTheme.typography.titleSmall, color = colors.text)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("M4A", "OPUS").forEach { fmt ->
                        HtChip(fmt, settings.downloadAudioFormat == fmt, onClick = { vm.update { it.copy(downloadAudioFormat = fmt) } })
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { safFolderLauncher.launch(null) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (settings.downloadSafTreeUri.isBlank()) "Default: Downloads/HackerTube (Change folder)" else "Custom folder selected (Change)")
                }
                if (settings.downloadSafTreeUri.isNotBlank()) {
                    TextButton(onClick = {
                        vm.update { it.copy(downloadSafTreeUri = "") }
                        vm.postStatus("Reset to Downloads/HackerTube")
                    }) {
                        Text("Reset to default folder", color = colors.muted)
                    }
                }
            }
        }

        // Extras & Extractor
        item {
            SectionCard("Extractor & Extras") {
                SwitchRow("Return YouTube Dislike", "Display estimated dislike count on Watch screen", settings.returnYouTubeDislikeEnabled) { v ->
                    vm.update { it.copy(returnYouTubeDislikeEnabled = v) }
                }
                SwitchRow("DeArrow titles (optional)", "Off by default since HackerTube curates HN titles", settings.deArrowEnabled) { v ->
                    vm.update { it.copy(deArrowEnabled = v) }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = poTokenUrl,
                    onValueChange = { poTokenUrl = it },
                    label = { Text("Optional PoToken helper URL (anti-403/HD)") },
                    placeholder = { Text("https://bg-helper.example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val trimmed = poTokenUrl.trim()
                        if (trimmed.isNotBlank() && !trimmed.startsWith("https://")) {
                            vm.postStatus("PoToken URL must start with https://")
                        } else {
                            vm.update { it.copy(poTokenHelperUrl = trimmed) }
                            vm.postStatus(if (trimmed.isBlank()) "PoToken helper cleared" else "PoToken helper saved")
                        }
                    }) { Text("Save", color = colors.accent) }
                    TextButton(onClick = { vm.clearStreamCache() }) { Text("Clear stream cache") }
                    TextButton(onClick = { vm.clearCookies() }) { Text("Clear cookies", color = colors.danger) }
                }
            }
        }

        // Catalog & Backup
        item {
            SectionCard("Catalog & Backup") {
                Text(
                    "$videoCount videos indexed offline • ${syncMeta[SeedImporter.KEY_MENTION_COUNT] ?: "0"} HN comments • Export ${syncMeta[SeedImporter.KEY_ARCHIVE_DATE] ?: "bundled"}",
                    color = colors.muted,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { vm.syncCatalogRemote() },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Sync latest catalog from hackertube.org", color = Color.White) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { exportLauncher.launch("hackertube-backup.json") }, modifier = Modifier.weight(1f)) {
                        Text("Export backup")
                    }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json")) }, modifier = Modifier.weight(1f)) {
                        Text("Import backup")
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { confirmResetSettings = true }) {
                    Text("Reset settings to defaults", color = colors.danger)
                }
            }
        }
    }

    if (confirmResetSettings) {
        AlertDialog(
            onDismissRequest = { confirmResetSettings = false },
            title = { Text("Reset settings?") },
            text = { Text("Restores appearance, playback, SponsorBlock, and download preferences to defaults. Your library and downloads are kept.") },
            confirmButton = {
                Button(
                    onClick = {
                        vm.update { org.hackertube.data.settings.AppSettings() }
                        vm.postStatus("Settings reset to defaults")
                        confirmResetSettings = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.danger)
                ) { Text("Reset", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetSettings = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun AboutScreen(
    onShowMessage: (String) -> Unit = {},
    onBack: () -> Unit
) {
    val colors = LocalHtColors.current
    val ctx = LocalContext.current

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(HtIcons.Back, contentDescription = "Back", tint = colors.text) }
                Text("About", style = MaterialTheme.typography.titleLarge, color = colors.text)
            }
        }
        item {
            SectionCard("") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(colors.accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("H", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    }
                    Column {
                        HackerTubeWordmark()
                        Text("v${BuildConfig.VERSION_NAME} • Android 12+", color = colors.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(DeveloperInfo.TAGLINE, color = colors.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item {
            SectionCard("Developer") {
                Text(DeveloperInfo.DEVELOPER_NAME, color = colors.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(DeveloperInfo.DEVELOPER_ROLE, color = colors.accent, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.bg3).clickable {
                        runCatching {
                            ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${DeveloperInfo.DEVELOPER_EMAIL}")))
                        }.onFailure { onShowMessage("No email app available") }
                    }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(DeveloperInfo.DEVELOPER_EMAIL, color = colors.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Icon(HtIcons.OpenExternal, contentDescription = "Email developer", tint = colors.accent, modifier = Modifier.size(18.dp))
                }
            }
        }
        item {
            SectionCard("Mission & Aim") {
                Text(DeveloperInfo.APP_AIM, color = colors.text, style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp)
            }
        }
        item {
            SectionCard("Data Source & Open-Source Licenses") {
                Text(DeveloperInfo.DATA_SOURCE_CREDIT, color = colors.muted, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        runCatching {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DeveloperInfo.DATA_SOURCE_URL)))
                        }.onFailure { onShowMessage("No browser available") }
                    }) {
                        Text("Visit hackertube.org")
                    }
                    OutlinedButton(onClick = {
                        runCatching {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DeveloperInfo.REPO_URL)))
                        }.onFailure { onShowMessage("No browser available") }
                    }) {
                        Text("GitHub")
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(DeveloperInfo.LICENSE_SUMMARY, color = colors.muted, style = MaterialTheme.typography.bodySmall, lineHeight = 19.sp)
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    val colors = LocalHtColors.current
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.bg2).padding(16.dp)
    ) {
        if (title.isNotBlank()) {
            Text(title, color = colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
        }
        content()
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    val colors = LocalHtColors.current
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onToggle(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = colors.text, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, color = colors.muted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = colors.accent)
        )
    }
}

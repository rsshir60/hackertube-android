package org.hackertube.android.download

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.hackertube.android.HackerTubeApp
import org.hackertube.android.MainActivity
import org.hackertube.android.util.formatBytes
import org.hackertube.android.util.formatEta
import org.hackertube.android.util.isYouTubeHost
import org.hackertube.android.util.sanitizeFileName
import org.hackertube.data.db.DownloadDao
import org.hackertube.data.db.DownloadEntity
import org.hackertube.data.repository.CatalogRepository
import org.hackertube.data.settings.SettingsStore
import org.hackertube.extractor.ExtractionResult
import org.hackertube.extractor.OkHttpDownloader
import org.hackertube.extractor.VideoExtractor
import org.hackertube.extractor.YouTubeCookieJar
import org.hackertube.sponsorblock.SponsorBlockClient
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params), KoinComponent {

    private val downloadDao: DownloadDao by inject()
    private val httpClient: OkHttpClient by inject()
    private val cookieJar: YouTubeCookieJar by inject()
    private val extractor: VideoExtractor by inject()
    private val settingsStore: SettingsStore by inject()
    private val sponsorBlockClient: SponsorBlockClient by inject()
    private val catalogRepo: CatalogRepository by inject()

    // Scope YouTube cookies/Referer per network hop (including redirects) using strict domain boundaries.
    private val downloadClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .addNetworkInterceptor { chain ->
                val req = chain.request()
                val builder = req.newBuilder()
                if (isYouTubeHost(req.url.host)) {
                    builder.header("Referer", "https://www.youtube.com/")
                    val cookie = cookieJar.buildHeader(req.header("Cookie"))
                    if (cookie.isNotBlank()) builder.header("Cookie", cookie) else builder.removeHeader("Cookie")
                } else {
                    builder.removeHeader("Cookie")
                    builder.removeHeader("Referer")
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val downloadId = inputData.getString(KEY_DOWNLOAD_ID) ?: return@withContext Result.failure()
        var row = downloadDao.getById(downloadId) ?: return@withContext Result.failure()

        val tempDir = File(applicationContext.filesDir, "dl_tmp/$downloadId").apply { mkdirs() }
        val videoTmp = File(tempDir, "video.part")
        val audioTmp = File(tempDir, "audio.part")
        val muxedTmp = File(tempDir, "muxed.mp4")

        try {
            trySetForeground(buildForegroundInfo(downloadId, row.title, 0, "Preparing…"))
            downloadDao.updateStatus(downloadId, "DOWNLOADING", null)

            // Refresh stream URLs if missing or stale (mitigates HTTP 403 expiry).
            var videoUrl = row.videoUrl
            var audioUrl = row.audioUrl
            var subtitleUrl = row.subtitleUrl
            if ((row.mode == "VIDEO" && videoUrl.isNullOrBlank()) || (audioUrl.isNullOrBlank() && row.mode == "AUDIO")) {
                val refreshed = refreshUrls(row)
                if (!refreshed.exactMatch) {
                    videoTmp.delete()
                    audioTmp.delete()
                }
                videoUrl = refreshed.videoUrl
                audioUrl = refreshed.audioUrl
                if (subtitleUrl.isNullOrBlank()) subtitleUrl = refreshed.subtitleUrl
                row = row.copy(videoUrl = videoUrl, audioUrl = audioUrl, subtitleUrl = subtitleUrl)
                if (!isStopped) downloadDao.upsert(row)
            }

            val totalEstimate = row.totalBytes.coerceAtLeast(1L)
            var bytesCompletedBefore = 0L

            if (row.mode == "VIDEO" && !videoUrl.isNullOrBlank()) {
                val (vSize, updatedRow) = downloadTrackWithRefresh(
                    initialUrl = videoUrl,
                    isVideo = true,
                    target = videoTmp,
                    row = row,
                    downloadId = downloadId,
                    baseDownloaded = 0L,
                    grandTotal = totalEstimate,
                    otherTemp = audioTmp
                )
                row = updatedRow
                audioUrl = row.audioUrl
                if (subtitleUrl.isNullOrBlank()) subtitleUrl = row.subtitleUrl
                bytesCompletedBefore += vSize
            }

            if (!audioUrl.isNullOrBlank()) {
                val (_, updatedRow) = downloadTrackWithRefresh(
                    initialUrl = audioUrl,
                    isVideo = false,
                    target = audioTmp,
                    row = row,
                    downloadId = downloadId,
                    baseDownloaded = bytesCompletedBefore,
                    grandTotal = totalEstimate.coerceAtLeast(bytesCompletedBefore + 1L),
                    otherTemp = videoTmp
                )
                row = updatedRow
                if (subtitleUrl.isNullOrBlank()) subtitleUrl = row.subtitleUrl
            }

            val finalFile: File
            val mimeType: String
            if (row.mode == "VIDEO" && videoTmp.exists() && audioTmp.exists()) {
                downloadDao.updateStatus(downloadId, "MUXING", null)
                trySetForeground(buildForegroundInfo(downloadId, row.title, 99, "Muxing MP4…"))
                Media3StreamMuxer.muxVideoAndAudio(videoTmp, audioTmp, muxedTmp)
                finalFile = muxedTmp
                mimeType = "video/mp4"
            } else if (row.mode == "VIDEO" && videoTmp.exists()) {
                finalFile = videoTmp
                mimeType = "video/mp4"
            } else if (audioTmp.exists()) {
                finalFile = audioTmp
                mimeType = if (row.container.equals("m4a", true)) "audio/mp4" else "audio/webm"
            } else {
                error("No media downloaded")
            }

            val qualitySuffix = sanitizeFileName(row.qualityLabel)
            val safeName = "${sanitizeFileName(row.title)} [$qualitySuffix].${row.container}"
            val publishedUri = publishOutput(finalFile, safeName, mimeType)

            // Download optional subtitle sidecar
            var subLocalUri: String? = null
            if (!subtitleUrl.isNullOrBlank()) {
                val subExt = resolveSubtitleExtension(subtitleUrl)
                val subFile = File(applicationContext.filesDir, "subtitles/${row.vid}.${row.subtitleLang ?: "en"}.$subExt")
                try {
                    subFile.parentFile?.mkdirs()
                    downloadSimple(subtitleUrl, subFile)
                    if (subFile.exists() && subFile.length() > 0L) {
                        subLocalUri = Uri.fromFile(subFile).toString()
                    } else {
                        subFile.delete()
                    }
                } catch (e: CancellationException) {
                    subFile.delete()
                    throw e
                } catch (_: Exception) {
                    subFile.delete()
                }
            }

            // Cache SponsorBlock segments for offline playback!
            try {
                val s = settingsStore.current()
                if (s.sponsorBlockEnabled) {
                    val segs = sponsorBlockClient.fetchSegments(row.vid, baseUrl = s.sponsorBlockMirrorUrl)
                    catalogRepo.cacheSponsorSegments(row.vid, segs)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }

            val finalSize = finalFile.length()
            downloadDao.markCompleted(
                id = downloadId,
                localUri = publishedUri.toString(),
                subtitleUri = subLocalUri,
                completedAt = System.currentTimeMillis()
            )
            downloadDao.updateProgress(downloadId, finalSize, finalSize, 0L, "COMPLETED")
            tempDir.deleteRecursively()
            Result.success()
        } catch (e: CancellationException) {
            if (isStopped) {
                withContext(NonCancellable) {
                    downloadDao.updateStatus(downloadId, "PAUSED", null)
                }
                Result.success()
            } else {
                throw e
            }
        } catch (e: Exception) {
            if (isStopped) {
                withContext(NonCancellable) {
                    downloadDao.updateStatus(downloadId, "PAUSED", null)
                }
                Result.success()
            } else if (isTransientFailure(e) && runAttemptCount < MAX_TRANSIENT_RETRIES) {
                downloadDao.updateStatus(downloadId, "QUEUED", "Retrying after network error…")
                Result.retry()
            } else {
                downloadDao.updateStatus(downloadId, "FAILED", e.message ?: "Download failed")
                Result.failure()
            }
        }
    }

    private fun isTransientFailure(e: Throwable): Boolean =
        e is IOException || (e is StreamHttpException && e.code in 500..599)

    private data class RefreshedUrls(
        val videoUrl: String?,
        val audioUrl: String?,
        val subtitleUrl: String?,
        val exactMatch: Boolean
    )

    private suspend fun refreshUrls(row: DownloadEntity): RefreshedUrls {
        return when (val res = extractor.fetchStream(row.vid, bypassCache = true)) {
            is ExtractionResult.Success -> {
                val info = res.data
                val opts = extractor.listDownloadOptions(info)
                val exact = opts.firstOrNull {
                    it.isAudioOnly == (row.mode == "AUDIO") && it.label == row.qualityLabel
                }
                val match = exact ?: opts.firstOrNull { it.isAudioOnly == (row.mode == "AUDIO") }
                RefreshedUrls(
                    videoUrl = match?.videoTrack?.url,
                    audioUrl = match?.audioTrack?.url ?: extractor.selectBestAudio(info, preferM4a = row.container.equals("m4a", true))?.url,
                    subtitleUrl = info.subtitles.firstOrNull { it.languageTag.startsWith("en") }?.url,
                    exactMatch = exact != null
                )
            }
            else -> RefreshedUrls(row.videoUrl, row.audioUrl, row.subtitleUrl, exactMatch = true)
        }
    }

    private suspend fun downloadTrackWithRefresh(
        initialUrl: String,
        isVideo: Boolean,
        target: File,
        row: DownloadEntity,
        downloadId: String,
        baseDownloaded: Long,
        grandTotal: Long,
        otherTemp: File
    ): Pair<Long, DownloadEntity> {
        var currentRow = row
        var url = initialUrl
        var refreshedOnce = false
        while (true) {
            try {
                val bytes = downloadWithResume(
                    url = url,
                    target = target,
                    downloadId = downloadId,
                    title = currentRow.title,
                    baseDownloaded = baseDownloaded,
                    grandTotal = grandTotal
                )
                return bytes to currentRow
            } catch (e: StreamHttpException) {
                if ((e.code == 403 || e.code == 410) && !refreshedOnce) {
                    refreshedOnce = true
                    val refreshed = refreshUrls(currentRow)
                    val nextUrl = if (isVideo) refreshed.videoUrl else refreshed.audioUrl
                    if (!nextUrl.isNullOrBlank()) {
                        if (!refreshed.exactMatch) {
                            target.delete()
                            otherTemp.delete()
                        }
                        url = nextUrl
                        currentRow = currentRow.copy(
                            videoUrl = refreshed.videoUrl ?: currentRow.videoUrl,
                            audioUrl = refreshed.audioUrl ?: currentRow.audioUrl,
                            subtitleUrl = currentRow.subtitleUrl ?: refreshed.subtitleUrl
                        )
                        if (!isStopped) downloadDao.upsert(currentRow)
                        continue
                    }
                }
                throw e
            }
        }
    }

    private class StreamHttpException(val code: Int, message: String) : IllegalStateException(message)

    private suspend fun downloadWithResume(
        url: String,
        target: File,
        downloadId: String,
        title: String,
        baseDownloaded: Long,
        grandTotal: Long
    ): Long {
        var retried416 = false
        while (true) {
            var existing = if (target.exists()) target.length() else 0L
            var lastEmit = 0L
            var lastBytes = existing
            var lastTime = System.currentTimeMillis()

            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", OkHttpDownloader.DEFAULT_USER_AGENT)
            if (existing > 0L) {
                reqBuilder.header("Range", "bytes=$existing-")
            }

            val shouldRestartFromZero = downloadClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 416) {
                    // Range not satisfiable: check if existing partial file is already complete.
                    val contentRange = resp.header("Content-Range").orEmpty()
                    val totalFromHeader = contentRange.substringAfter('/', "").toLongOrNull()
                    if (totalFromHeader != null && totalFromHeader == existing && existing > 0L) {
                        return existing
                    }
                    if (!retried416) {
                        retried416 = true
                        target.delete()
                        return@use true
                    }
                    throw StreamHttpException(416, "HTTP 416 downloading stream")
                }
                if (!resp.isSuccessful && resp.code != 206) {
                    throw StreamHttpException(resp.code, "HTTP ${resp.code} downloading stream")
                }
                val appending = resp.code == 206 && existing > 0L
                if (!appending) existing = 0L
                val remaining = resp.body.contentLength().coerceAtLeast(0L)
                val streamTotal = if (remaining > 0L) existing + remaining else 0L
                val effTotal = maxOf(grandTotal, baseDownloaded + streamTotal)

                resp.body.byteStream().use { input ->
                    val raf = RandomAccessFile(target, "rw")
                    raf.use { out ->
                        if (appending) out.seek(existing) else out.setLength(0L)
                        val buf = ByteArray(64 * 1024)
                        var read = input.read(buf)
                        var current = existing
                        var smoothedSpeed = 0L
                        while (read >= 0) {
                            if (isStopped) throw InterruptedException("Paused by user")
                            out.write(buf, 0, read)
                            current += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 500L) {
                                val dt = (now - lastTime).coerceAtLeast(1L)
                                val instantSpeed = ((current - lastBytes) * 1000L) / dt
                                smoothedSpeed = if (smoothedSpeed <= 0L) instantSpeed else {
                                    ((smoothedSpeed * 7L) + (instantSpeed * 3L)) / 10L
                                }
                                lastEmit = now
                                lastTime = now
                                lastBytes = current
                                val agg = baseDownloaded + current
                                val pct = if (effTotal > 0L) ((agg * 100L) / effTotal).toInt().coerceIn(0, 99) else 0
                                val eta = formatEta((effTotal - agg).coerceAtLeast(0L), smoothedSpeed)
                                val statusLine = buildString {
                                    append("${formatBytes(agg)} / ${formatBytes(effTotal)} • ${formatBytes(smoothedSpeed)}/s")
                                    if (eta.isNotEmpty()) append(" • $eta")
                                }
                                downloadDao.updateProgress(downloadId, agg, effTotal, smoothedSpeed, "DOWNLOADING")
                                trySetForeground(buildForegroundInfo(downloadId, title, pct, statusLine))
                            }
                            read = input.read(buf)
                        }
                        return current
                    }
                }
            }
            if (!shouldRestartFromZero) break
        }
        error("Unexpected download retry exit")
    }

    private fun resolveSubtitleExtension(url: String): String {
        val lower = url.lowercase()
        return when {
            "fmt=srt" in lower || lower.substringBefore('?').endsWith(".srt") -> "srt"
            "fmt=ttml" in lower || "fmt=srv3" in lower || lower.substringBefore('?').endsWith(".ttml") -> "ttml"
            else -> "vtt"
        }
    }

    private fun downloadSimple(url: String, dest: File) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", OkHttpDownloader.DEFAULT_USER_AGENT)
            .build()
        downloadClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return
            resp.body.byteStream().use { input ->
                FileOutputStream(dest).use { out -> input.copyTo(out) }
            }
        }
    }

    private suspend fun publishOutput(source: File, fileName: String, mimeType: String): Uri {
        val safUriStr = settingsStore.current().downloadSafTreeUri
        if (safUriStr.isNotBlank()) {
            val tree = DocumentFile.fromTreeUri(applicationContext, Uri.parse(safUriStr))
            if (tree != null && tree.canWrite()) {
                val doc = tree.createFile(mimeType, fileName)
                if (doc != null) {
                    try {
                        applicationContext.contentResolver.openOutputStream(doc.uri)?.use { out ->
                            source.inputStream().use { it.copyTo(out) }
                        } ?: error("Could not open SAF output stream")
                        return doc.uri
                    } catch (e: Exception) {
                        try { doc.delete() } catch (_: Exception) {}
                        throw e
                    }
                }
            }
        }

        // Scoped storage (Android 12+): publish directly into Downloads/HackerTube.
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/HackerTube")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = applicationContext.contentResolver
        val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create MediaStore download entry")
        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            } ?: error("Could not open MediaStore output stream")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)
            return itemUri
        } catch (e: Exception) {
            try { resolver.delete(itemUri, null, null) } catch (_: Exception) {}
            throw e
        }
    }

    private suspend fun trySetForeground(info: ForegroundInfo) {
        // Android 12+ throws ForegroundServiceStartNotAllowedException (IllegalStateException)
        // when a worker starts or updates FGS from the background; Android 15+ caps dataSync at 6h
        // and may throw ForegroundServiceDidNotStartInTimeException (RemoteServiceException).
        try {
            setForeground(info)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalStateException) {
        } catch (_: SecurityException) {
        } catch (_: RuntimeException) {
        }
    }

    private fun buildForegroundInfo(downloadId: String, title: String, progress: Int, text: String): ForegroundInfo {
        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            downloadId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelPi = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        val notification = NotificationCompat.Builder(applicationContext, HackerTubeApp.CH_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, progress, progress == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Pause / Cancel", cancelPi)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(downloadId.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(downloadId.hashCode(), notification)
        }
    }

    companion object {
        const val KEY_DOWNLOAD_ID = "download_id"
        private const val MAX_TRANSIENT_RETRIES = 3
    }
}

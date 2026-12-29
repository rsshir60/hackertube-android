package org.hackertube.android.download

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import org.hackertube.data.db.DownloadDao
import org.hackertube.data.db.DownloadEntity
import org.hackertube.data.settings.SettingsStore
import org.hackertube.extractor.DownloadOption
import org.hackertube.extractor.ExtractedStreamInfo
import org.hackertube.extractor.ExtractionResult
import org.hackertube.extractor.SubtitleTrack
import org.hackertube.extractor.VideoExtractor
import java.io.File
import java.util.UUID

class AppDownloadManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val extractor: VideoExtractor,
    private val settingsStore: SettingsStore,
    private val workManager: WorkManager = WorkManager.getInstance(context)
) {
    fun observeAll(): Flow<List<DownloadEntity>> = downloadDao.observeAll()
    fun observeCompleted(): Flow<List<DownloadEntity>> = downloadDao.observeCompleted()
    fun observeTotalBytes(): Flow<Long> = downloadDao.observeTotalDownloadedBytes()
    fun observeCompletedForVideo(vid: String): Flow<DownloadEntity?> = downloadDao.observeCompletedForVideo(vid)

    suspend fun enqueue(
        info: ExtractedStreamInfo,
        option: DownloadOption,
        subtitle: SubtitleTrack? = null
    ): String {
        val id = "${info.videoId}_${option.id}_${UUID.randomUUID().toString().take(6)}"
        val settings = settingsStore.current()
        val request = buildWorkRequest(id, settings.downloadWifiOnly)
        val entity = DownloadEntity(
            id = id,
            vid = info.videoId,
            title = info.title,
            channel = info.uploader,
            thumbnailUrl = info.thumbnailUrl,
            mode = if (option.isAudioOnly) "AUDIO" else "VIDEO",
            qualityLabel = option.label,
            container = option.container,
            videoUrl = option.videoTrack?.url,
            audioUrl = option.audioTrack?.url,
            subtitleUrl = subtitle?.url,
            subtitleLang = subtitle?.languageTag,
            totalBytes = option.estimatedBytes,
            status = "QUEUED",
            workId = request.id.toString(),
            durationS = info.durationSeconds
        )
        downloadDao.upsert(entity)
        workManager.enqueueUniqueWork("dl_$id", ExistingWorkPolicy.REPLACE, request)
        return id
    }

    suspend fun enqueueQuickByVideoId(vid: String, title: String, channel: String, thumbnailUrl: String, audioOnly: Boolean = false): Boolean {
        val res = extractor.fetchStream(vid)
        if (res !is ExtractionResult.Success) return false
        val info = res.data
        val opts = extractor.listDownloadOptions(info)
        val settings = settingsStore.current()
        val picked = if (audioOnly) {
            val desiredContainer = if (settings.downloadAudioFormat.equals("OPUS", true)) "webm" else "m4a"
            opts.firstOrNull { it.isAudioOnly && it.container.equals(desiredContainer, true) }
                ?: opts.firstOrNull { it.isAudioOnly }
        } else {
            opts.filter { !it.isAudioOnly }
                .firstOrNull { settings.defaultMaxHeight <= 0 || (it.videoTrack?.height ?: 0) <= settings.defaultMaxHeight }
                ?: opts.firstOrNull { !it.isAudioOnly }
        } ?: return false
        enqueue(info.copy(title = info.title.ifBlank { title }, uploader = info.uploader.ifBlank { channel }, thumbnailUrl = thumbnailUrl.ifBlank { info.thumbnailUrl }), picked)
        return true
    }

    suspend fun pause(id: String) {
        workManager.cancelUniqueWork("dl_$id")
        downloadDao.updateStatus(id, "PAUSED", null)
    }

    suspend fun resume(id: String) {
        val row = downloadDao.getById(id) ?: return
        val settings = settingsStore.current()
        val request = buildWorkRequest(id, settings.downloadWifiOnly)
        downloadDao.upsert(row.copy(status = "QUEUED", workId = request.id.toString(), errorMessage = null))
        workManager.enqueueUniqueWork("dl_$id", ExistingWorkPolicy.REPLACE, request)
    }

    suspend fun cancelAndDelete(id: String, deleteDiskFile: Boolean = true) {
        workManager.cancelUniqueWork("dl_$id")
        val row = downloadDao.getById(id)
        if (deleteDiskFile && row != null) {
            row.localUri?.let { uriStr ->
                runCatching {
                    val uri = Uri.parse(uriStr)
                    if (DocumentsContract.isDocumentUri(context, uri)) {
                        DocumentsContract.deleteDocument(context.contentResolver, uri)
                    } else {
                        context.contentResolver.delete(uri, null, null)
                    }
                }
            }
            row.subtitleLocalUri?.let { uriStr ->
                runCatching {
                    val uri = Uri.parse(uriStr)
                    if (uri.scheme == "file" || uri.scheme.isNullOrBlank()) {
                        File(uri.path.orEmpty()).delete()
                    }
                }
            }
        }
        File(context.filesDir, "dl_tmp/$id").deleteRecursively()
        downloadDao.delete(id)
    }

    private fun buildWorkRequest(downloadId: String, wifiOnly: Boolean) =
        OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_DOWNLOAD_ID to downloadId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .build()
            )
            .build()
}

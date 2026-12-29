package org.hackertube.android.download

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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
import java.util.concurrent.TimeUnit

data class BatchDownloadRequest(
    val vid: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String
)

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
        val id = prepareEntityAndRequest(info, option, subtitle)
        if (id.second != null) {
            workManager.enqueueUniqueWork("dl_${id.first}", ExistingWorkPolicy.REPLACE, id.second!!)
        }
        return id.first
    }

    private suspend fun prepareEntityAndRequest(
        info: ExtractedStreamInfo,
        option: DownloadOption,
        subtitle: SubtitleTrack? = null
    ): Pair<String, androidx.work.OneTimeWorkRequest?> {
        val mode = if (option.isAudioOnly) "AUDIO" else "VIDEO"
        // Duplicate guard: reuse active or completed entry matching (vid, qualityLabel, mode).
        val existing = downloadDao.observeAll().first().firstOrNull {
            it.vid == info.videoId &&
                it.qualityLabel == option.label &&
                it.mode == mode &&
                it.status in ACTIVE_OR_DONE_STATUSES
        }
        if (existing != null) return existing.id to null

        val id = "${info.videoId}_${option.id}_${UUID.randomUUID().toString().take(6)}"
        val settings = settingsStore.current()
        val request = buildWorkRequest(id, settings.downloadWifiOnly)
        val entity = DownloadEntity(
            id = id,
            vid = info.videoId,
            title = info.title,
            channel = info.uploader,
            thumbnailUrl = info.thumbnailUrl,
            mode = mode,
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
        return id to request
    }

    suspend fun enqueueQuickByVideoId(vid: String, title: String, channel: String, thumbnailUrl: String, audioOnly: Boolean = false): Boolean {
        val prepared = prepareQuickRequest(vid, title, channel, thumbnailUrl, audioOnly) ?: return false
        prepared.second?.let { req ->
            workManager.enqueueUniqueWork("dl_${prepared.first}", ExistingWorkPolicy.REPLACE, req)
        }
        return true
    }

    /**
     * Queues a batch sequentially so bulk Watch-later / Playlist downloads never flood
     * disk I/O or trigger CDN throttling.
     */
    suspend fun enqueueQuickBatch(items: List<BatchDownloadRequest>, audioOnly: Boolean = false): Int {
        val reqs = mutableListOf<androidx.work.OneTimeWorkRequest>()
        items.forEach { item ->
            val prepared = prepareQuickRequest(item.vid, item.title, item.channel, item.thumbnailUrl, audioOnly)
            if (prepared != null) {
                prepared.second?.let { reqs += it }
            }
        }
        if (reqs.isNotEmpty()) {
            var continuation = workManager.beginUniqueWork(
                BATCH_QUEUE_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                reqs.first()
            )
            for (i in 1 until reqs.size) {
                continuation = continuation.then(reqs[i])
            }
            continuation.enqueue()
        }
        return reqs.size
    }

    private suspend fun prepareQuickRequest(
        vid: String,
        title: String,
        channel: String,
        thumbnailUrl: String,
        audioOnly: Boolean
    ): Pair<String, androidx.work.OneTimeWorkRequest?>? {
        val res = extractor.fetchStream(vid)
        if (res !is ExtractionResult.Success) return null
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
        } ?: return null
        return prepareEntityAndRequest(
            info.copy(
                title = info.title.ifBlank { title },
                uploader = info.uploader.ifBlank { channel },
                thumbnailUrl = thumbnailUrl.ifBlank { info.thumbnailUrl }
            ),
            picked
        )
    }

    suspend fun pause(id: String) {
        val row = downloadDao.getById(id)
        cancelWork(id, row?.workId)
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
        val row = downloadDao.getById(id)
        cancelWork(id, row?.workId)
        if (deleteDiskFile && row != null) {
            row.localUri?.let { uriStr ->
                try {
                    val uri = Uri.parse(uriStr)
                    if (DocumentsContract.isDocumentUri(context, uri)) {
                        DocumentsContract.deleteDocument(context.contentResolver, uri)
                    } else {
                        context.contentResolver.delete(uri, null, null)
                    }
                } catch (_: Exception) {
                }
            }
            row.subtitleLocalUri?.let { uriStr ->
                try {
                    val uri = Uri.parse(uriStr)
                    if (uri.scheme == "file" || uri.scheme.isNullOrBlank()) {
                        File(uri.path.orEmpty()).delete()
                    }
                } catch (_: Exception) {
                }
            }
        }
        File(context.filesDir, "dl_tmp/$id").deleteRecursively()
        downloadDao.delete(id)
    }

    private fun cancelWork(downloadId: String, workId: String?) {
        workManager.cancelUniqueWork("dl_$downloadId")
        if (!workId.isNullOrBlank()) {
            try {
                workManager.cancelWorkById(UUID.fromString(workId))
            } catch (_: Exception) {
            }
        }
    }

    private fun buildWorkRequest(downloadId: String, wifiOnly: Boolean) =
        OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_DOWNLOAD_ID to downloadId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()

    companion object {
        private val ACTIVE_OR_DONE_STATUSES = setOf("QUEUED", "DOWNLOADING", "MUXING", "COMPLETED")
        private const val BATCH_QUEUE_NAME = "hackertube_dl_batch"
    }
}

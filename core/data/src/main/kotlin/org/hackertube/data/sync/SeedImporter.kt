package org.hackertube.data.sync

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.hackertube.data.db.AreaEntity
import org.hackertube.data.db.CategoryEntity
import org.hackertube.data.db.HackerTubeDatabase
import org.hackertube.data.db.MentionEntity
import org.hackertube.data.db.PlaylistEntity
import org.hackertube.data.db.PlaylistVideoEntity
import org.hackertube.data.db.RelatedEdgeEntity
import org.hackertube.data.db.SyncMetaEntity
import org.hackertube.data.db.VideoEntity
import org.hackertube.data.remote.ArchiveMentionDto
import org.hackertube.data.remote.ArchiveRelatedRowDto
import org.hackertube.data.remote.ArchiveVideoDto
import org.hackertube.data.remote.toEntity
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

data class SeedImportState(
    val running: Boolean = false,
    val progress: Float = 0f,
    val stage: String = "",
    val completed: Boolean = false,
    val error: String? = null
)

/**
 * Streams the bundled pre-compressed hackertube_seed.ndjson.xz asset into Room + FTS4
 * in O(1) memory chunks. Also supports importing updated hackertube-data.zip archives.
 */
class SeedImporter(
    private val context: Context,
    private val database: HackerTubeDatabase,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
) {
    private val _state = MutableStateFlow(SeedImportState())
    val state: StateFlow<SeedImportState> = _state.asStateFlow()
    private val importMutex = Mutex()

    suspend fun ensureSeeded(): Boolean = withContext(Dispatchers.IO) {
        importMutex.withLock {
            val alreadySeeded = try {
                database.syncMetaDao().get(KEY_SEED_VERSION) == CURRENT_SEED_VERSION &&
                    database.videoDao().count() >= 6000 &&
                    database.taxonomyDao().areaCount() > 0 &&
                    database.taxonomyDao().categoryCount() > 0 &&
                    database.mentionDao().count() > 0
            } catch (_: SQLiteDatabaseCorruptException) {
                _state.value = SeedImportState(error = "Catalog database corrupted; attempting recovery…")
                false
            }
            if (alreadySeeded) {
                _state.value = SeedImportState(completed = true, progress = 1f, stage = "Ready")
                return@withLock true
            }
            try {
                context.assets.open(ASSET_FILE_NAME).use { rawStream ->
                    importNdjsonXzLocked(rawStream)
                }
                true
            } catch (e: CancellationException) {
                _state.value = SeedImportState()
                throw e
            } catch (err: Exception) {
                _state.value = SeedImportState(error = err.message ?: "Failed to import offline catalog")
                false
            }
        }
    }

    suspend fun importNdjsonXz(inputStream: InputStream) = withContext(Dispatchers.IO) {
        importMutex.withLock {
            importNdjsonXzLocked(inputStream)
        }
    }

    private suspend fun importNdjsonXzLocked(inputStream: InputStream) {
        _state.value = SeedImportState(running = true, progress = 0.02f, stage = "Unpacking HackerTube catalog…")
        try {
            val now = System.currentTimeMillis()
        val vidIds = ArrayList<String>(7000)
        val stories = ArrayList<String>(32000)
        val authors = ArrayList<String>(18000)

        val areas = mutableListOf<AreaEntity>()
        val categories = mutableListOf<CategoryEntity>()
        val videos = ArrayList<VideoEntity>(500)
        val related = ArrayList<RelatedEdgeEntity>(1000)
        val playlists = mutableListOf<PlaylistEntity>()
        val playlistVideos = ArrayList<PlaylistVideoEntity>(1000)
        val mentions = ArrayList<MentionEntity>(500)
        var importedVideos = 0
        var importedMentions = 0
        var generated = "2026-10-31"

        // Flush buffers helper keeps SQLite transactions fast and heap pressure low.
        suspend fun flushVideos() {
            if (videos.isNotEmpty()) {
                val batch = videos.toList()
                videos.clear()
                database.withTransaction { database.videoDao().upsertAll(batch) }
                importedVideos += batch.size
                _state.value = SeedImportState(
                    running = true,
                    progress = 0.1f + (importedVideos / 6500f).coerceAtMost(1f) * 0.25f,
                    stage = "Indexing videos ($importedVideos)…"
                )
            }
        }

        suspend fun flushRelated() {
            if (related.isNotEmpty()) {
                val batch = related.toList()
                related.clear()
                database.withTransaction { database.taxonomyDao().upsertRelated(batch) }
            }
        }

        suspend fun flushMentions() {
            if (mentions.isNotEmpty()) {
                val batch = mentions.toList()
                mentions.clear()
                database.withTransaction { database.mentionDao().upsertAll(batch) }
                importedMentions += batch.size
                _state.value = SeedImportState(
                    running = true,
                    progress = 0.40f + (importedMentions / 40000f).coerceAtMost(1f) * 0.50f,
                    stage = "Indexing HN comments ($importedMentions)…"
                )
            }
        }

        // Drop FTS4 sync triggers during bulk video load to avoid double-indexing, then rebuild + restore.
        val sqliteDb = database.openHelper.writableDatabase
        dropFtsTriggers(sqliteDb)
        try {
            XZInputStream(BufferedInputStream(inputStream, 32 * 1024)).use { xz ->
                BufferedReader(InputStreamReader(xz, Charsets.UTF_8), 32 * 1024).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        if (line.isNotBlank()) {
                            val obj = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull()
                            if (obj != null) {
                                when (obj["t"]?.jsonPrimitive?.content) {
                                    "meta" -> generated = obj["generated"]?.jsonPrimitive?.content ?: generated
                                    "a" -> {
                                        val d = obj["d"] as? JsonArray
                                        if (d != null && d.size >= 3) {
                                            areas += AreaEntity(
                                                id = d[0].str(),
                                                name = d[1].str(),
                                                videoCount = d[2].int()
                                            )
                                        }
                                    }
                                    "c" -> {
                                        val d = obj["d"] as? JsonArray
                                        if (d != null && d.size >= 5) {
                                            categories += CategoryEntity(
                                                id = d[0].str(),
                                                areaId = d[1].str(),
                                                name = d[2].str(),
                                                description = d[3].str(),
                                                videoCount = d[4].int()
                                            )
                                        }
                                    }
                                    "v" -> {
                                        val d = obj["d"] as? JsonArray
                                        if (d != null && d.size >= 27) {
                                            val vid = d[0].str()
                                            vidIds += vid
                                            val pub = d[15].str()
                                            videos += VideoEntity(
                                                vid = vid,
                                                title = d[1].str(),
                                                channel = d[2].str(),
                                                summary = d[3].str(),
                                                whyHn = d[4].str(),
                                                contentType = d[5].str(),
                                                level = d[6].str(),
                                                shelfLife = d[7].str(),
                                                primaryTopic = d[8].str(),
                                                tagsCsv = d[9].str(),
                                                areaIdsCsv = d[10].str(),
                                                categoryIdsCsv = d[11].str(),
                                                durationS = d[12].long(),
                                                views = d[13].long(),
                                                likes = d[14].long(),
                                                published = pub,
                                                publishedYear = pub.take(4).toIntOrNull() ?: 0,
                                                thumbnailUrl = "https://i.ytimg.com/vi/$vid/hq2.jpg",
                                                hnMentions = d[16].int(),
                                                hnRecommenders = d[17].int(),
                                                hnRecMonths = d[18].int(),
                                                hnStrongRecs = d[19].int(),
                                                hnFirstYear = d[20].int(),
                                                hnLastYear = d[21].int(),
                                                hnLastRec = d[22].str(),
                                                hnScore = d[23].double(),
                                                topQuoteText = d[24].str(),
                                                topQuoteCommentId = d[25].long(),
                                                topQuoteYear = d[26].str(),
                                                detailFetched = false,
                                                updatedAt = now
                                            )
                                            if (videos.size >= 500) flushVideos()
                                        }
                                    }
                                    "r" -> {
                                        flushVideos()
                                        val d = obj["d"] as? JsonArray
                                        if (d != null && d.size >= 2) {
                                            val src = d[0].str()
                                            (d[1] as? JsonArray)?.forEach { pair ->
                                                val pa = pair as? JsonArray
                                                if (pa != null && pa.size >= 2) {
                                                    related += RelatedEdgeEntity(src, pa[0].str(), pa[1].double())
                                                }
                                            }
                                            if (related.size >= 1500) flushRelated()
                                        }
                                    }
                                    "p" -> {
                                        flushRelated()
                                        val d = obj["d"] as? JsonArray
                                        if (d != null && d.size >= 10) {
                                            val slug = d[0].str()
                                            val items = d[9] as? JsonArray
                                            playlists += PlaylistEntity(
                                                slug = slug,
                                                title = d[1].str(),
                                                tier = d[2].str(),
                                                kind = d[3].str(),
                                                pitch = d[4].str(),
                                                intro = d[5].str(),
                                                minutes = d[6].int(),
                                                count = d[7].int(),
                                                coverVidsCsv = d[8].str(),
                                                syncedAt = now
                                            )
                                            items?.forEachIndexed { idx, item ->
                                                val arr = item as? JsonArray
                                                if (arr != null && arr.size >= 2) {
                                                    playlistVideos += PlaylistVideoEntity(slug, arr[0].str(), idx, arr[1].str())
                                                }
                                            }
                                        }
                                    }
                                    "s" -> (obj["d"] as? JsonArray)?.forEach { stories += it.str() }
                                    "au" -> (obj["d"] as? JsonArray)?.forEach { authors += it.str() }
                                    "m" -> {
                                        val d = obj["d"] as? JsonArray
                                        if (d != null && d.size >= 9) {
                                            val vIdx = d[0].int()
                                            if (vIdx in vidIds.indices) {
                                                val text = d[8].str()
                                                val qElem = d[7]
                                                val quote = when (qElem) {
                                                    is JsonArray -> {
                                                        if (qElem.size >= 2) {
                                                            val start = qElem[0].int()
                                                            val len = qElem[1].int()
                                                            if (start >= 0 && len >= 0 && len <= text.length - start) {
                                                                text.substring(start, start + len)
                                                            } else ""
                                                        } else ""
                                                    }
                                                    else -> qElem.str()
                                                }
                                                val auIdx = d[2].int()
                                                val stIdx = d[4].int()
                                                mentions += MentionEntity(
                                                    id = d[1].long(),
                                                    vid = vidIds[vIdx],
                                                    author = authors.getOrElse(auIdx) { "" },
                                                    ym = d[3].str(),
                                                    storyTitle = stories.getOrElse(stIdx) { "" },
                                                    stance = d[5].str(),
                                                    why = d[6].str(),
                                                    quote = quote,
                                                    text = text
                                                )
                                                if (mentions.size >= 600) flushMentions()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        line = reader.readLine()
                    }
                }
            }

            flushVideos()
            flushRelated()
            flushMentions()

            _state.value = SeedImportState(running = true, progress = 0.93f, stage = "Finalizing search index…")
            database.withTransaction {
                if (areas.isNotEmpty()) database.taxonomyDao().upsertAreas(areas)
                if (categories.isNotEmpty()) database.taxonomyDao().upsertCategories(categories)
                if (playlists.isNotEmpty()) database.playlistDao().upsertPlaylists(playlists)
                if (playlistVideos.isNotEmpty()) database.playlistDao().upsertPlaylistVideos(playlistVideos)
                database.videoDao().rebuildFts()
                database.syncMetaDao().put(SyncMetaEntity(KEY_SEED_VERSION, CURRENT_SEED_VERSION))
                database.syncMetaDao().put(SyncMetaEntity(KEY_ARCHIVE_DATE, generated))
                database.syncMetaDao().put(SyncMetaEntity(KEY_VIDEO_COUNT, importedVideos.toString()))
                database.syncMetaDao().put(SyncMetaEntity(KEY_MENTION_COUNT, importedMentions.toString()))
                database.syncMetaDao().put(SyncMetaEntity(KEY_LAST_SYNC, now.toString()))
            }
            try {
                sqliteDb.execSQL("PRAGMA optimize")
            } catch (_: Exception) {
                // Best-effort SQLite query planner refresh.
            }
        } finally {
            recreateFtsTriggers(sqliteDb)
        }
            _state.value = SeedImportState(completed = true, progress = 1f, stage = "Ready")
        } catch (e: CancellationException) {
            _state.value = SeedImportState()
            throw e
        } catch (e: Exception) {
            _state.value = SeedImportState(error = e.message ?: "Failed to import offline catalog")
            throw e
        }
    }

    suspend fun importZipArchive(inputStream: InputStream) = withContext(Dispatchers.IO) {
        importMutex.withLock {
            _state.value = SeedImportState(running = true, progress = 0.05f, stage = "Reading hackertube-data.zip…")
            try {
                val now = System.currentTimeMillis()
                var videoCount = 0
                var mentionCount = 0
                var relatedCount = 0
                var skippedBadLines = 0

                suspend fun flushVideoBatch(batch: MutableList<VideoEntity>) {
                    if (batch.isEmpty()) return
                    val copy = batch.toList()
                    batch.clear()
                    database.withTransaction {
                        val existing = database.videoDao().getByIds(copy.map { it.vid }).associateBy { it.vid }
                        val merged = copy.map { incoming ->
                            val prev = existing[incoming.vid] ?: return@map incoming
                            incoming.copy(
                                durationS = if (incoming.durationS > 0L) incoming.durationS else prev.durationS,
                                views = if (incoming.views > 0L) incoming.views else prev.views,
                                likes = if (incoming.likes > 0L) incoming.likes else prev.likes,
                                published = incoming.published.ifBlank { prev.published },
                                publishedYear = if (incoming.publishedYear > 0) incoming.publishedYear else prev.publishedYear,
                                thumbnailUrl = prev.thumbnailUrl.ifBlank { incoming.thumbnailUrl },
                                hnLastRec = if (prev.hnLastRec.isNotBlank() && prev.hnLastRec > incoming.hnLastRec) prev.hnLastRec else incoming.hnLastRec,
                                detailFetched = prev.detailFetched
                            )
                        }
                        database.videoDao().upsertAll(merged)
                    }
                    videoCount += copy.size
                }

                ZipInputStream(BufferedInputStream(inputStream, 32 * 1024)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val name = entry.name.substringAfterLast('/')
                            when (name) {
                                "videos.jsonl" -> {
                                    val reader = BufferedReader(InputStreamReader(zis, Charsets.UTF_8))
                                    val batch = ArrayList<VideoEntity>(500)
                                    var line = reader.readLine()
                                    while (line != null) {
                                        if (line.isNotBlank()) {
                                            val dto = decodeArchiveVideo(json, line)
                                            if (dto == null) {
                                                skippedBadLines++
                                            } else {
                                                val entity = dto.toEntity(now)
                                                if (entity.vid.isNotBlank()) {
                                                    batch += entity
                                                    if (batch.size >= 500) flushVideoBatch(batch)
                                                }
                                            }
                                        }
                                        line = reader.readLine()
                                    }
                                    flushVideoBatch(batch)
                                }
                                "mentions.jsonl" -> {
                                    val reader = BufferedReader(InputStreamReader(zis, Charsets.UTF_8))
                                    val batch = ArrayList<MentionEntity>(600)
                                    var line = reader.readLine()
                                    while (line != null) {
                                        if (line.isNotBlank()) {
                                            val dto = runCatching { json.decodeFromString<ArchiveMentionDto>(line) }.getOrNull()
                                            if (dto == null) {
                                                skippedBadLines++
                                            } else {
                                                val entity = dto.toEntity()
                                                if (entity.hnCommentIdValid()) {
                                                    batch += entity
                                                    if (batch.size >= 600) {
                                                        val copy = batch.toList(); batch.clear()
                                                        database.withTransaction { database.mentionDao().upsertAll(copy) }
                                                        mentionCount += copy.size
                                                        _state.value = SeedImportState(
                                                            running = true,
                                                            progress = 0.4f + (mentionCount / 40000f).coerceAtMost(0.55f),
                                                            stage = "Updating HN comments ($mentionCount)…"
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        line = reader.readLine()
                                    }
                                    if (batch.isNotEmpty()) {
                                        database.withTransaction { database.mentionDao().upsertAll(batch) }
                                        mentionCount += batch.size
                                    }
                                }
                                "related.jsonl" -> {
                                    val reader = BufferedReader(InputStreamReader(zis, Charsets.UTF_8))
                                    val batch = ArrayList<RelatedEdgeEntity>(1000)
                                    var line = reader.readLine()
                                    while (line != null) {
                                        if (line.isNotBlank()) {
                                            val row = runCatching { json.decodeFromString<ArchiveRelatedRowDto>(line) }.getOrNull()
                                            if (row == null) {
                                                skippedBadLines++
                                            } else if (row.vid.isNotBlank()) {
                                                row.related.forEach { pair ->
                                                    if (pair.vid.isNotBlank()) {
                                                        batch += RelatedEdgeEntity(row.vid, pair.vid, pair.sharedRecommenders)
                                                    }
                                                }
                                                if (batch.size >= 1500) {
                                                    val copy = batch.toList(); batch.clear()
                                                    database.withTransaction { database.taxonomyDao().upsertRelated(copy) }
                                                    relatedCount += copy.size
                                                }
                                            }
                                        }
                                        line = reader.readLine()
                                    }
                                    if (batch.isNotEmpty()) {
                                        database.withTransaction { database.taxonomyDao().upsertRelated(batch) }
                                        relatedCount += batch.size
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                if (videoCount == 0 && mentionCount == 0 && relatedCount == 0) {
                    throw IOException("Archive contained no HackerTube catalog entries")
                }
                database.withTransaction {
                    database.videoDao().rebuildFts()
                    if (videoCount > 0) {
                        database.syncMetaDao().put(SyncMetaEntity(KEY_VIDEO_COUNT, database.videoDao().count().toString()))
                    }
                    if (mentionCount > 0) {
                        database.syncMetaDao().put(SyncMetaEntity(KEY_MENTION_COUNT, database.mentionDao().count().toString()))
                    }
                    database.syncMetaDao().put(SyncMetaEntity(KEY_LAST_SYNC, now.toString()))
                }
                val stageLabel = if (skippedBadLines > 0) "Updated ($skippedBadLines skipped)" else "Updated"
                _state.value = SeedImportState(completed = true, progress = 1f, stage = stageLabel)
            } catch (e: CancellationException) {
                _state.value = SeedImportState()
                throw e
            } catch (e: Exception) {
                _state.value = SeedImportState(error = e.message ?: "Archive import failed")
                throw e
            }
        }
    }

    private fun dropFtsTriggers(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        FTS_TRIGGER_NAMES.forEach { name ->
            try {
                db.execSQL("DROP TRIGGER IF EXISTS `$name`")
            } catch (_: Exception) {
                // Trigger may not exist on fresh/partial schema.
            }
        }
    }

    private fun recreateFtsTriggers(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        FTS_TRIGGER_DDL.forEach { sql ->
            try {
                db.execSQL(sql)
            } catch (_: Exception) {
                // Leave schema usable even if trigger recreation fails.
            }
        }
    }

    private fun MentionEntity.hnCommentIdValid(): Boolean = id != 0L && vid.isNotBlank()

    private fun JsonElement.str(): String = (this as? JsonPrimitive)?.content.orEmpty()
    private fun JsonElement.int(): Int = (this as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonElement.long(): Long = (this as? JsonPrimitive)?.longOrNull ?: 0L
    private fun JsonElement.double(): Double = (this as? JsonPrimitive)?.doubleOrNull ?: 0.0

    companion object {
        const val ASSET_FILE_NAME = "hackertube_seed.ndjson.xz"
        const val CURRENT_SEED_VERSION = "2026-10-31-v1"
        const val KEY_SEED_VERSION = "seed_version"
        const val KEY_ARCHIVE_DATE = "archive_date"
        const val KEY_VIDEO_COUNT = "video_count"
        const val KEY_MENTION_COUNT = "mention_count"
        const val KEY_LAST_SYNC = "last_sync"

        internal fun decodeArchiveVideo(json: Json, line: String): ArchiveVideoDto? =
            runCatching { json.decodeFromString<ArchiveVideoDto>(line) }.getOrNull()

        private val FTS_TRIGGER_NAMES = listOf(
            "room_fts_content_sync_videos_fts_BEFORE_UPDATE",
            "room_fts_content_sync_videos_fts_BEFORE_DELETE",
            "room_fts_content_sync_videos_fts_AFTER_UPDATE",
            "room_fts_content_sync_videos_fts_AFTER_INSERT"
        )
        private val FTS_TRIGGER_DDL = listOf(
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_videos_fts_BEFORE_UPDATE BEFORE UPDATE ON `videos` BEGIN DELETE FROM `videos_fts` WHERE `docid`=OLD.`rowid`; END",
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_videos_fts_BEFORE_DELETE BEFORE DELETE ON `videos` BEGIN DELETE FROM `videos_fts` WHERE `docid`=OLD.`rowid`; END",
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_videos_fts_AFTER_UPDATE AFTER UPDATE ON `videos` BEGIN INSERT INTO `videos_fts`(`docid`, `title`, `channel`, `summary`, `whyHn`, `primaryTopic`, `tagsCsv`, `topQuoteText`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`channel`, NEW.`summary`, NEW.`whyHn`, NEW.`primaryTopic`, NEW.`tagsCsv`, NEW.`topQuoteText`); END",
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_videos_fts_AFTER_INSERT AFTER INSERT ON `videos` BEGIN INSERT INTO `videos_fts`(`docid`, `title`, `channel`, `summary`, `whyHn`, `primaryTopic`, `tagsCsv`, `topQuoteText`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`channel`, NEW.`summary`, NEW.`whyHn`, NEW.`primaryTopic`, NEW.`tagsCsv`, NEW.`topQuoteText`); END"
        )
    }
}

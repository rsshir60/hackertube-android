package org.hackertube.data.repository

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.hackertube.data.db.AreaEntity
import org.hackertube.data.db.CategoryEntity
import org.hackertube.data.db.DeArrowCacheEntity
import org.hackertube.data.db.HackerTubeDatabase
import org.hackertube.data.db.LibraryStateEntity
import org.hackertube.data.db.MentionEntity
import org.hackertube.data.db.PlaylistEntity
import org.hackertube.data.db.PlaylistVideoEntity
import org.hackertube.data.db.RecentSearchEntity
import org.hackertube.data.db.RydCacheEntity
import org.hackertube.data.db.SponsorCacheEntity
import org.hackertube.data.db.SyncMetaEntity
import org.hackertube.data.db.UserPlaylistEntity
import org.hackertube.data.db.UserPlaylistItemEntity
import org.hackertube.data.db.VideoEntity
import org.hackertube.data.model.VideoFilter
import org.hackertube.data.model.buildHackerTubeQuery
import org.hackertube.data.model.toFtsQuery
import org.hackertube.data.remote.HackerTubeApiClient
import org.hackertube.data.remote.toEntity
import org.hackertube.data.sync.SeedImporter
import org.hackertube.sponsorblock.DeArrowBranding
import org.hackertube.sponsorblock.ReturnYouTubeDislikeInfo
import org.hackertube.sponsorblock.SponsorSegment
import java.io.IOException

data class AreaWithCategories(
    val area: AreaEntity,
    val categories: List<CategoryEntity>
)

data class PlaylistItemWithVideo(
    val video: VideoEntity,
    val note: String,
    val position: Int
)

data class VideoDetailBundle(
    val video: VideoEntity,
    val mentions: List<MentionEntity>,
    val related: List<VideoEntity>
)

class CatalogRepository(
    private val database: HackerTubeDatabase,
    private val api: HackerTubeApiClient,
    private val seedImporter: SeedImporter,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    val importState = seedImporter.state

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun clearLastError() {
        _lastError.value = null
    }

    private fun reportError(err: Throwable, context: String) {
        _lastError.value = when (err) {
            is IOException -> "Offline or unreachable ($context)"
            else -> err.message?.takeIf { it.isNotBlank() } ?: "Error loading $context"
        }
    }

    suspend fun ensureSeeded(): Boolean = seedImporter.ensureSeeded()

    fun observeAreas(): Flow<List<AreaEntity>> = database.taxonomyDao().observeAreas()

    fun observePlaylists(): Flow<List<PlaylistEntity>> = database.playlistDao().observePlaylists()

    fun observeVideoCount(): Flow<Int> = database.videoDao().observeCount()

    fun observeSyncMeta(): Flow<Map<String, String>> =
        database.syncMetaDao().observeAll().map { list -> list.associate { it.key to it.value } }

    suspend fun getAreasWithCategories(): List<AreaWithCategories> = withContext(Dispatchers.IO) {
        val areas = database.taxonomyDao().getAreas()
        if (areas.isNotEmpty()) {
            val allCats = database.taxonomyDao().getAllCategories().groupBy { it.areaId }
            return@withContext areas.map { AreaWithCategories(it, allCats[it.id].orEmpty()) }
        }
        // Fallback to live API if DB not yet seeded
        try {
            val remote = api.getBrowse()
            val areaEntities = remote.map { AreaEntity(it.id, it.name, it.count) }
            val catEntities = remote.flatMap { a ->
                a.categories.map { c -> CategoryEntity(c.id, a.id, c.name, c.description, c.count) }
            }
            database.withTransaction {
                database.taxonomyDao().upsertAreas(areaEntities)
                database.taxonomyDao().upsertCategories(catEntities)
            }
            _lastError.value = null
            remote.map { a -> AreaWithCategories(AreaEntity(a.id, a.name, a.count), catEntities.filter { it.areaId == a.id }) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportError(e, "topics")
            emptyList()
        }
    }

    suspend fun getArea(id: String): AreaWithCategories? = withContext(Dispatchers.IO) {
        val area = database.taxonomyDao().getArea(id) ?: return@withContext null
        val cats = database.taxonomyDao().getCategoriesForArea(id)
        AreaWithCategories(area, cats)
    }

    suspend fun getCategory(id: String): Pair<AreaEntity?, CategoryEntity>? = withContext(Dispatchers.IO) {
        val cat = database.taxonomyDao().getCategory(id) ?: return@withContext null
        val area = database.taxonomyDao().getArea(cat.areaId)
        area to cat
    }

    suspend fun loadHomeFeed(
        seed: Int,
        offset: Int,
        limit: Int = 36,
        hideNews: Boolean = true,
        filter: VideoFilter = VideoFilter()
    ): List<VideoEntity> = withContext(Dispatchers.IO) {
        val (sql, args) = buildHackerTubeQuery(
            filter = filter,
            hideNews = hideNews,
            seed = seed,
            limit = limit,
            offset = offset,
            excludeSeenFromDb = true
        )
        val local = database.videoDao().queryVideos(SimpleSQLiteQuery(sql, args))
        if (local.isNotEmpty() || database.videoDao().count() > 0) {
            _lastError.value = null
            return@withContext local
        }
        // Pre-seed live fallback
        try {
            val seen = database.libraryDao().getSeenIds()
            val likes = database.libraryDao().getLikedIds()
            val dislikes = database.libraryDao().getDislikedIds()
            val remote = api.getFeed(likes, dislikes, seen, seed.toString(), offset, limit)
            val entities = remote.map { it.toEntity() }
            if (entities.isNotEmpty()) database.videoDao().upsertAll(entities)
            _lastError.value = null
            entities
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportError(e, "feed")
            emptyList()
        }
    }

    suspend fun loadFilteredVideos(
        filter: VideoFilter,
        offset: Int,
        limit: Int = 36,
        hideNews: Boolean = true
    ): List<VideoEntity> = withContext(Dispatchers.IO) {
        val (sql, args) = buildHackerTubeQuery(filter, hideNews, emptyList(), seed = 0, limit = limit, offset = offset)
        val local = database.videoDao().queryVideos(SimpleSQLiteQuery(sql, args))
        if (local.isNotEmpty() || database.videoDao().count() > 0) {
            _lastError.value = null
            return@withContext local
        }
        try {
            val params = buildMap {
                put("offset", offset.toString())
                put("n", limit.toString())
                if (filter.areaId.isNotBlank()) put("area", filter.areaId)
                if (filter.categoryId.isNotBlank()) put("cat", filter.categoryId)
                if (filter.date.isNotBlank()) put("date", filter.date)
                if (filter.contentType.isNotBlank()) put("type", filter.contentType)
                if (filter.duration.isNotBlank()) put("dur", filter.duration)
                if (filter.gemsOnly) put("gems", "1")
                if (filter.evergreenOnly) put("evergreen", "1")
                if (filter.sort.wireKey.isNotBlank()) put("sort", filter.sort.wireKey)
            }
            api.getList(params).map { it.toEntity() }.also {
                if (it.isNotEmpty()) database.videoDao().upsertAll(it)
                _lastError.value = null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportError(e, "videos")
            emptyList()
        }
    }

    suspend fun searchLocal(query: String, limit: Int = 60, offset: Int = 0): List<VideoEntity> =
        withContext(Dispatchers.IO) {
            val fts = toFtsQuery(query)
            if (fts.isBlank()) return@withContext emptyList()
            try {
                database.videoDao().searchFts(fts, limit.coerceAtLeast(1), offset.coerceAtLeast(0))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportError(e, "local search")
                emptyList()
            }
        }

    suspend fun searchLiveSemantic(query: String, filter: VideoFilter): List<VideoEntity> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            try {
                val params = buildMap {
                    if (filter.date.isNotBlank()) put("date", filter.date)
                    if (filter.contentType.isNotBlank()) put("type", filter.contentType)
                    if (filter.duration.isNotBlank()) put("dur", filter.duration)
                    if (filter.gemsOnly) put("gems", "1")
                    if (filter.evergreenOnly) put("evergreen", "1")
                    if (filter.sort.wireKey.isNotBlank()) put("sort", filter.sort.wireKey)
                }
                api.search(query, params).results.map { it.toEntity() }.also {
                    _lastError.value = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportError(e, "live search")
                emptyList()
            }
        }

    suspend fun getPlaylistDetail(slug: String): Pair<PlaylistEntity, List<PlaylistItemWithVideo>>? =
        withContext(Dispatchers.IO) {
            var pl = database.playlistDao().getPlaylist(slug)
            var refs = database.playlistDao().getPlaylistVideoRefs(slug)
            if (pl == null || refs.isEmpty()) {
                val remote = try {
                    api.getPlaylist(slug)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportError(e, "playlist")
                    null
                } ?: return@withContext null
                val now = System.currentTimeMillis()
                pl = PlaylistEntity(
                    slug = remote.slug,
                    title = remote.title,
                    tier = remote.tier,
                    kind = remote.kind,
                    pitch = remote.pitch,
                    intro = remote.intro,
                    minutes = remote.minutes,
                    count = remote.videos.size,
                    coverVidsCsv = remote.videos.take(4).joinToString(",") { it.vid },
                    syncedAt = now
                )
                val vEntities = remote.videos.map { it.toEntity(now = now) }
                refs = remote.videos.mapIndexed { idx, v -> PlaylistVideoEntity(remote.slug, v.vid, idx, v.note) }
                database.withTransaction {
                    database.playlistDao().upsertPlaylists(listOf(pl))
                    database.videoDao().upsertAll(vEntities)
                    database.playlistDao().clearPlaylistVideos(remote.slug)
                    database.playlistDao().upsertPlaylistVideos(refs)
                }
            }
            val map = database.videoDao().getByIds(refs.map { it.vid }).associateBy { it.vid }
            val items = refs.mapNotNull { ref ->
                map[ref.vid]?.let { PlaylistItemWithVideo(it, ref.note, ref.position) }
            }
            pl to items
        }

    suspend fun loadVideoDetail(vid: String, forceRefresh: Boolean = false): VideoDetailBundle? =
        withContext(Dispatchers.IO) {
            var localVideo = database.videoDao().getById(vid)
            var localMentions = database.mentionDao().getForVideo(vid)
            var localRelated = database.taxonomyDao().getRelatedVideos(vid, 20)

            val needFullComments = localMentions.isNotEmpty() && localMentions.all { it.text.isBlank() }
            if (forceRefresh || localVideo == null || !localVideo.detailFetched || needFullComments) {
                val remote = try {
                    api.getVideoDetail(vid)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (localVideo == null) reportError(e, "video details")
                    null
                }
                if (remote != null) {
                    val mapped = remote.video.toEntity(detailFetched = true)
                    val prev = localVideo
                    val entity = if (prev != null) {
                        mapped.copy(
                            summary = mapped.summary.ifBlank { prev.summary },
                            whyHn = mapped.whyHn.ifBlank { prev.whyHn },
                            durationS = if (mapped.durationS > 0L) mapped.durationS else prev.durationS,
                            views = if (mapped.views > 0L) mapped.views else prev.views,
                            likes = if (mapped.likes > 0L) mapped.likes else prev.likes,
                            published = mapped.published.ifBlank { prev.published },
                            publishedYear = if (mapped.publishedYear > 0) mapped.publishedYear else prev.publishedYear,
                            thumbnailUrl = mapped.thumbnailUrl.ifBlank { prev.thumbnailUrl },
                            hnLastRec = mapped.hnLastRec.ifBlank { prev.hnLastRec },
                            topQuoteText = mapped.topQuoteText.ifBlank { prev.topQuoteText },
                            topQuoteCommentId = if (mapped.topQuoteCommentId != 0L) mapped.topQuoteCommentId else prev.topQuoteCommentId,
                            topQuoteYear = mapped.topQuoteYear.ifBlank { prev.topQuoteYear }
                        )
                    } else mapped
                    val mEntities = remote.comments.map { it.toEntity(vid) }
                    database.withTransaction {
                        database.videoDao().upsert(entity)
                        if (mEntities.isNotEmpty()) database.mentionDao().upsertAll(mEntities)
                    }
                    localVideo = entity
                    if (mEntities.isNotEmpty()) localMentions = mEntities
                }
            }

            if (localRelated.isEmpty()) {
                val remoteRel = try {
                    api.getRelated(vid, 20)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                if (remoteRel.isNotEmpty()) {
                    localRelated = remoteRel.map { it.toEntity() }
                }
            }

            localVideo?.let { VideoDetailBundle(it, localMentions, localRelated) }
        }

    suspend fun upsertExternalVideo(entity: VideoEntity) = withContext(Dispatchers.IO) {
        if (database.videoDao().getById(entity.vid) == null) {
            database.videoDao().upsert(entity)
        }
    }

    suspend fun enrichStatsFromExtractor(vid: String, durationS: Long, views: Long, likes: Long, published: String) {
        withContext(Dispatchers.IO) {
            database.videoDao().enrichLiveStats(
                vid = vid,
                durationS = durationS,
                views = views,
                likes = likes,
                published = published.take(10),
                publishedYear = published.take(4).toIntOrNull() ?: 0,
                thumbnailUrl = "",
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    suspend fun syncLatestFromRemote() = withContext(Dispatchers.IO) {
        api.downloadArchive { stream, _ ->
            seedImporter.importZipArchive(stream)
        }
        try {
            val remotePls = api.getPlaylists()
            val now = System.currentTimeMillis()
            val entities = remotePls.map {
                val existingIntro = database.playlistDao().getPlaylist(it.slug)?.intro.orEmpty()
                PlaylistEntity(it.slug, it.title, it.tier, it.kind, it.pitch, existingIntro, it.minutes, it.count, it.cover.joinToString(","), now)
            }
            if (entities.isNotEmpty()) database.playlistDao().upsertPlaylists(entities)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportError(e, "playlists sync")
        }
    }

    suspend fun getCachedSponsorSegments(vid: String): List<SponsorSegment>? = withContext(Dispatchers.IO) {
        val row = database.sponsorCacheDao().get(vid) ?: return@withContext null
        val parsed = runCatching { json.decodeFromString<List<SponsorSegment>>(row.segmentsJson) }.getOrNull()
            ?: return@withContext null
        val ttl = if (parsed.isEmpty()) EMPTY_SPONSOR_CACHE_TTL_MS else SPONSOR_CACHE_TTL_MS
        if (System.currentTimeMillis() - row.fetchedAt > ttl) return@withContext null
        parsed
    }

    suspend fun cacheSponsorSegments(vid: String, segments: List<SponsorSegment>) = withContext(Dispatchers.IO) {
        database.sponsorCacheDao().upsert(
            SponsorCacheEntity(vid, json.encodeToString(segments), System.currentTimeMillis())
        )
    }

    suspend fun getCachedRydInfo(vid: String): ReturnYouTubeDislikeInfo? = withContext(Dispatchers.IO) {
        val row = database.rydCacheDao().get(vid) ?: return@withContext null
        if (System.currentTimeMillis() - row.fetchedAt > RYD_CACHE_TTL_MS) return@withContext null
        runCatching { json.decodeFromString<ReturnYouTubeDislikeInfo>(row.infoJson) }.getOrNull()
    }

    suspend fun cacheRydInfo(vid: String, info: ReturnYouTubeDislikeInfo) = withContext(Dispatchers.IO) {
        database.rydCacheDao().upsert(
            RydCacheEntity(vid, json.encodeToString(info), System.currentTimeMillis())
        )
    }

    suspend fun getCachedDeArrowBranding(vid: String): DeArrowBranding? = withContext(Dispatchers.IO) {
        val row = database.deArrowCacheDao().get(vid) ?: return@withContext null
        if (System.currentTimeMillis() - row.fetchedAt > DEARROW_CACHE_TTL_MS) return@withContext null
        runCatching { json.decodeFromString<DeArrowBranding>(row.brandingJson) }.getOrNull()
    }

    suspend fun cacheDeArrowBranding(vid: String, branding: DeArrowBranding) = withContext(Dispatchers.IO) {
        database.deArrowCacheDao().upsert(
            DeArrowCacheEntity(vid, json.encodeToString(branding), System.currentTimeMillis())
        )
    }

    companion object {
        private const val SPONSOR_CACHE_TTL_MS = 12 * 60 * 60 * 1000L
        private const val EMPTY_SPONSOR_CACHE_TTL_MS = 30 * 60 * 1000L
        private const val RYD_CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        private const val DEARROW_CACHE_TTL_MS = 12 * 60 * 60 * 1000L
    }

    fun observeRecentSearches(): Flow<List<String>> = database.recentSearchDao().observeRecent()

    suspend fun recordSearch(query: String) = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            database.recentSearchDao().put(RecentSearchEntity(trimmed, System.currentTimeMillis()))
        }
    }

    suspend fun clearRecentSearches() = withContext(Dispatchers.IO) {
        database.recentSearchDao().clear()
    }
}

class LibraryRepository(private val database: HackerTubeDatabase) {
    fun observeState(vid: String): Flow<LibraryStateEntity?> = database.libraryDao().observeState(vid)
    fun observeAllStates(): Flow<Map<String, LibraryStateEntity>> =
        database.libraryDao().observeAllStates().map { list -> list.associateBy { it.vid } }
    fun observeLiked(): Flow<List<VideoEntity>> = database.libraryDao().observeLikedVideos()
    fun observeWatchLater(): Flow<List<VideoEntity>> = database.libraryDao().observeWatchLaterVideos()
    fun observeHistory(): Flow<List<VideoEntity>> = database.libraryDao().observeHistoryVideos()
    fun observeUserPlaylists(): Flow<List<UserPlaylistEntity>> = database.userPlaylistDao().observeAll()
    fun observeUserPlaylistVideos(id: Long): Flow<List<VideoEntity>> = database.userPlaylistDao().observeVideos(id)

    suspend fun getState(vid: String): LibraryStateEntity? = database.libraryDao().getState(vid)

    suspend fun toggleLike(vid: String): Boolean = database.withTransaction {
        val cur = database.libraryDao().getState(vid) ?: LibraryStateEntity(vid = vid)
        val next = !cur.liked
        database.libraryDao().upsert(cur.copy(liked = next, disliked = if (next) false else cur.disliked))
        next
    }

    suspend fun toggleDislike(vid: String): Boolean = database.withTransaction {
        val cur = database.libraryDao().getState(vid) ?: LibraryStateEntity(vid = vid)
        val next = !cur.disliked
        database.libraryDao().upsert(cur.copy(disliked = next, liked = if (next) false else cur.liked))
        next
    }

    suspend fun toggleWatchLater(vid: String): Boolean = database.withTransaction {
        val cur = database.libraryDao().getState(vid) ?: LibraryStateEntity(vid = vid)
        val next = !cur.watchLater
        database.libraryDao().upsert(
            cur.copy(watchLater = next, watchLaterAt = if (next) System.currentTimeMillis() else 0L)
        )
        next
    }

    suspend fun markWatched(vid: String, durationMs: Long = 0L) = database.withTransaction {
        val cur = database.libraryDao().getState(vid) ?: LibraryStateEntity(vid = vid)
        database.libraryDao().upsert(
            cur.copy(
                seen = true,
                lastWatchedAt = System.currentTimeMillis(),
                durationMs = if (durationMs > 0L) durationMs else cur.durationMs
            )
        )
    }

    suspend fun saveResumePosition(vid: String, positionMs: Long, durationMs: Long) = database.withTransaction {
        val cur = database.libraryDao().getState(vid) ?: LibraryStateEntity(vid = vid)
        val finished = durationMs > 20_000L && positionMs > durationMs - 10_000L
        database.libraryDao().upsert(
            cur.copy(
                seen = true,
                lastWatchedAt = System.currentTimeMillis(),
                resumePositionMs = if (finished) 0L else positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(cur.durationMs)
            )
        )
    }

    suspend fun clearHistory() = database.libraryDao().clearHistory()

    suspend fun createPlaylist(name: String, description: String = ""): Long =
        database.userPlaylistDao().createPlaylist(UserPlaylistEntity(name = name.trim(), description = description.trim()))

    suspend fun deletePlaylist(id: Long) = database.withTransaction {
        database.userPlaylistDao().clearItems(id)
        database.userPlaylistDao().deletePlaylist(id)
    }

    suspend fun toggleVideoInPlaylist(playlistId: Long, vid: String): Boolean = database.withTransaction {
        val existing = database.userPlaylistDao().playlistIdsContaining(vid)
        if (playlistId in existing) {
            database.userPlaylistDao().removeItem(playlistId, vid)
            false
        } else {
            val pos = database.userPlaylistDao().nextPosition(playlistId)
            database.userPlaylistDao().addItem(UserPlaylistItemEntity(playlistId, vid, pos))
            true
        }
    }

    suspend fun playlistIdsContaining(vid: String): Set<Long> =
        database.userPlaylistDao().playlistIdsContaining(vid).toSet()
}

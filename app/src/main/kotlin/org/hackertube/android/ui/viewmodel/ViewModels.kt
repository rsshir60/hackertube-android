package org.hackertube.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.hackertube.android.download.AppDownloadManager
import org.hackertube.android.download.BatchDownloadRequest
import org.hackertube.android.player.ActiveQueueItem
import org.hackertube.android.player.PlayerController
import org.hackertube.data.backup.BackupManager
import org.hackertube.data.db.AreaEntity
import org.hackertube.data.db.CategoryEntity
import org.hackertube.data.db.DownloadEntity
import org.hackertube.data.db.LibraryStateEntity
import org.hackertube.data.db.MentionEntity
import org.hackertube.data.db.PlaylistEntity
import org.hackertube.data.db.UserPlaylistEntity
import org.hackertube.data.db.VideoEntity
import org.hackertube.data.model.VideoFilter
import org.hackertube.data.model.thumbnailUrlFor
import org.hackertube.data.repository.AreaWithCategories
import org.hackertube.data.repository.CatalogRepository
import org.hackertube.data.repository.LibraryRepository
import org.hackertube.data.repository.PlaylistItemWithVideo
import org.hackertube.data.settings.AppSettings
import org.hackertube.data.settings.SettingsStore
import org.hackertube.data.sync.SeedImportState
import org.hackertube.extractor.DownloadOption
import org.hackertube.extractor.ExtractedComment
import org.hackertube.extractor.ExtractedStreamInfo
import org.hackertube.extractor.ExtractionResult
import org.hackertube.extractor.RelatedStreamItem
import org.hackertube.extractor.SubtitleTrack
import org.hackertube.extractor.VideoExtractor
import org.hackertube.extractor.YouTubeCookieJar
import org.hackertube.sponsorblock.DeArrowBranding
import org.hackertube.sponsorblock.DeArrowClient
import org.hackertube.sponsorblock.ReturnYouTubeDislikeClient
import org.hackertube.sponsorblock.ReturnYouTubeDislikeInfo
import org.schabi.newpipe.extractor.Page
import java.io.InputStream
import kotlin.random.Random

data class FeedUiState(
    val items: List<VideoEntity> = emptyList(),
    val filter: VideoFilter = VideoFilter(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    val seed: Int = Random.nextInt(1, 999_999),
    val error: String? = null
)

class HomeViewModel(
    private val catalogRepo: CatalogRepository,
    private val libraryRepo: LibraryRepository,
    private val settingsStore: SettingsStore
) : ViewModel() {
    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val importState: StateFlow<SeedImportState> = catalogRepo.importState

    val catalogError: StateFlow<String?> = catalogRepo.lastError

    val libraryStates: StateFlow<Map<String, LibraryStateEntity>> = libraryRepo.observeAllStates()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val areas: StateFlow<List<AreaEntity>> = catalogRepo.observeAreas()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _feed = MutableStateFlow(FeedUiState())
    val feed: StateFlow<FeedUiState> = _feed.asStateFlow()

    private val _quickToast = MutableStateFlow<String?>(null)
    val quickToast: StateFlow<String?> = _quickToast.asStateFlow()

    private var feedJob: Job? = null

    init {
        viewModelScope.launch {
            // Re-load automatically once initial seed import completes so all 6,454 videos populate.
            catalogRepo.importState.collect { st ->
                if (st.completed && _feed.value.items.isEmpty()) {
                    refresh(newSeed = false)
                }
            }
        }
        refresh(newSeed = false)
    }

    fun refresh(newSeed: Boolean = true) {
        val nextSeed = if (newSeed) Random.nextInt(1, 999_999) else _feed.value.seed
        val filter = _feed.value.filter
        feedJob?.cancel()
        feedJob = viewModelScope.launch {
            _feed.value = _feed.value.copy(loading = true, loadingMore = false, endReached = false, seed = nextSeed, error = null)
            val hideNews = settingsStore.current().hideNewsShelfLife
            val list = if (filter.activeCount == 0 && filter.areaId.isBlank()) {
                catalogRepo.loadHomeFeed(seed = nextSeed, offset = 0, limit = 36, hideNews = hideNews, filter = filter)
            } else {
                catalogRepo.loadFilteredVideos(filter = filter, offset = 0, limit = 36, hideNews = hideNews)
            }
            _feed.value = _feed.value.copy(items = list, loading = false, endReached = list.size < 36)
        }
    }

    fun loadMore() {
        val cur = _feed.value
        if (cur.loading || cur.loadingMore || cur.endReached) return
        feedJob = viewModelScope.launch {
            _feed.value = cur.copy(loadingMore = true)
            val hideNews = settingsStore.current().hideNewsShelfLife
            val more = if (cur.filter.activeCount == 0 && cur.filter.areaId.isBlank()) {
                catalogRepo.loadHomeFeed(seed = cur.seed, offset = cur.items.size, limit = 36, hideNews = hideNews, filter = cur.filter)
            } else {
                catalogRepo.loadFilteredVideos(filter = cur.filter, offset = cur.items.size, limit = 36, hideNews = hideNews)
            }
            if (_feed.value.seed == cur.seed && _feed.value.filter == cur.filter) {
                val merged = (cur.items + more).distinctBy { it.vid }
                _feed.value = _feed.value.copy(items = merged, loadingMore = false, endReached = more.isEmpty())
            }
        }
    }

    fun applyFilter(filter: VideoFilter) {
        _feed.value = _feed.value.copy(filter = filter)
        refresh(newSeed = false)
    }

    fun toggleWatchLater(vid: String) {
        viewModelScope.launch {
            val saved = libraryRepo.toggleWatchLater(vid)
            _quickToast.value = if (saved) "Saved to Watch later" else "Removed from Watch later"
        }
    }

    fun clearCatalogError() {
        catalogRepo.clearLastError()
    }

    fun consumeToast() {
        _quickToast.value = null
    }
}

class ExploreViewModel(
    private val catalogRepo: CatalogRepository
) : ViewModel() {
    val playlists: StateFlow<List<PlaylistEntity>> = catalogRepo.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _areas = MutableStateFlow<List<AreaWithCategories>>(emptyList())
    val areas: StateFlow<List<AreaWithCategories>> = _areas.asStateFlow()

    private val _areaFeed = MutableStateFlow(FeedUiState())
    val areaFeed: StateFlow<FeedUiState> = _areaFeed.asStateFlow()

    private val _currentArea = MutableStateFlow<AreaWithCategories?>(null)
    val currentArea: StateFlow<AreaWithCategories?> = _currentArea.asStateFlow()

    private val _currentCategory = MutableStateFlow<Pair<AreaEntity?, CategoryEntity>?>(null)
    val currentCategory: StateFlow<Pair<AreaEntity?, CategoryEntity>?> = _currentCategory.asStateFlow()

    private val _playlistDetail = MutableStateFlow<Pair<PlaylistEntity, List<PlaylistItemWithVideo>>?>(null)
    val playlistDetail: StateFlow<Pair<PlaylistEntity, List<PlaylistItemWithVideo>>?> = _playlistDetail.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private var listJob: Job? = null
    private var playlistJob: Job? = null

    fun loadAllAreas() {
        viewModelScope.launch {
            _loading.value = true
            _areas.value = catalogRepo.getAreasWithCategories()
            _loading.value = false
        }
    }

    fun loadArea(areaId: String, filter: VideoFilter = VideoFilter(areaId = areaId)) {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            _loading.value = true
            _areaFeed.value = FeedUiState(filter = filter.copy(areaId = areaId, categoryId = ""), loading = true)
            _currentArea.value = catalogRepo.getArea(areaId)
            val scoped = filter.copy(areaId = areaId, categoryId = "")
            val items = catalogRepo.loadFilteredVideos(scoped, offset = 0, limit = 36)
            _areaFeed.value = FeedUiState(items = items, filter = scoped, endReached = items.size < 36)
            _loading.value = false
        }
    }

    fun loadCategory(categoryId: String, filter: VideoFilter = VideoFilter(categoryId = categoryId)) {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            _loading.value = true
            _areaFeed.value = FeedUiState(filter = filter.copy(categoryId = categoryId, areaId = ""), loading = true)
            _currentCategory.value = catalogRepo.getCategory(categoryId)
            val scoped = filter.copy(categoryId = categoryId, areaId = "")
            val items = catalogRepo.loadFilteredVideos(scoped, offset = 0, limit = 36)
            _areaFeed.value = FeedUiState(items = items, filter = scoped, endReached = items.size < 36)
            _loading.value = false
        }
    }

    fun loadLongs(filter: VideoFilter = VideoFilter(duration = "xlong")) {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            _loading.value = true
            _areaFeed.value = FeedUiState(filter = filter.copy(duration = "xlong", areaId = "", categoryId = ""), loading = true)
            val scoped = filter.copy(duration = "xlong", areaId = "", categoryId = "")
            val items = catalogRepo.loadFilteredVideos(scoped, offset = 0, limit = 36)
            _areaFeed.value = FeedUiState(items = items, filter = scoped, endReached = items.size < 36)
            _loading.value = false
        }
    }

    fun loadMoreScoped() {
        val cur = _areaFeed.value
        if (cur.loading || cur.loadingMore || cur.endReached) return
        listJob = viewModelScope.launch {
            _areaFeed.value = cur.copy(loadingMore = true)
            val more = catalogRepo.loadFilteredVideos(cur.filter, offset = cur.items.size, limit = 36)
            if (_areaFeed.value.filter == cur.filter) {
                _areaFeed.value = _areaFeed.value.copy(
                    items = (cur.items + more).distinctBy { it.vid },
                    loadingMore = false,
                    endReached = more.isEmpty()
                )
            }
        }
    }

    fun loadPlaylist(slug: String) {
        playlistJob?.cancel()
        playlistJob = viewModelScope.launch {
            _loading.value = true
            _playlistDetail.value = catalogRepo.getPlaylistDetail(slug)
            _loading.value = false
        }
    }
}

data class SearchUiState(
    val query: String = "",
    val tab: Int = 0, // 0 = HackerTube Offline, 1 = HackerTube Semantic (Live), 2 = YouTube (NewPipe)
    val filter: VideoFilter = VideoFilter(),
    val localResults: List<VideoEntity> = emptyList(),
    val semanticResults: List<VideoEntity> = emptyList(),
    val ytResults: List<RelatedStreamItem> = emptyList(),
    val ytNextPage: Page? = null,
    val loading: Boolean = false,
    val error: String? = null
)

class SearchViewModel(
    private val catalogRepo: CatalogRepository,
    private val extractor: VideoExtractor,
    private val libraryRepo: LibraryRepository
) : ViewModel() {
    val recentSearches: StateFlow<List<String>> = catalogRepo.observeRecentSearches()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    fun setQuery(q: String) {
        _state.value = _state.value.copy(query = q)
        if (_state.value.tab == 0) {
            searchJob?.cancel()
            if (q.isBlank()) {
                _state.value = _state.value.copy(localResults = emptyList(), loading = false, error = null)
                return
            }
            searchJob = viewModelScope.launch {
                delay(180L)
                val hits = catalogRepo.searchLocal(q)
                _state.value = _state.value.copy(localResults = hits, loading = false, error = null)
            }
        }
    }

    fun setTab(tab: Int) {
        _state.value = _state.value.copy(tab = tab)
        if (_state.value.query.isNotBlank()) submitSearch()
    }

    fun setFilter(filter: VideoFilter) {
        _state.value = _state.value.copy(filter = filter)
        if (_state.value.query.isNotBlank()) submitSearch()
    }

    fun submitSearch() {
        val cur = _state.value
        val q = cur.query.trim()
        if (q.isEmpty()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            catalogRepo.recordSearch(q)
            _state.value = _state.value.copy(loading = true, error = null)
            when (cur.tab) {
                0 -> {
                    val hits = catalogRepo.searchLocal(q)
                    _state.value = _state.value.copy(localResults = hits, loading = false)
                }
                1 -> {
                    val hits = catalogRepo.searchLiveSemantic(q, cur.filter)
                    _state.value = _state.value.copy(semanticResults = hits, loading = false)
                }
                2 -> {
                    when (val res = extractor.searchYouTube(q, null)) {
                        is ExtractionResult.Success -> _state.value = _state.value.copy(
                            ytResults = res.data.items,
                            ytNextPage = res.data.nextPage,
                            loading = false
                        )
                        is ExtractionResult.CaptchaRequired -> _state.value = _state.value.copy(
                            loading = false, error = "YouTube verification required"
                        )
                        is ExtractionResult.NetworkError -> _state.value = _state.value.copy(loading = false, error = res.message)
                        is ExtractionResult.RateLimited -> _state.value = _state.value.copy(loading = false, error = res.message)
                        is ExtractionResult.Unavailable -> _state.value = _state.value.copy(loading = false, error = res.reason)
                    }
                }
            }
        }
    }

    fun loadMoreYouTube() {
        val cur = _state.value
        val next = cur.ytNextPage ?: return
        if (cur.loading) return
        searchJob = viewModelScope.launch {
            _state.value = cur.copy(loading = true)
            when (val res = extractor.searchYouTube(cur.query, next)) {
                is ExtractionResult.Success -> {
                    if (_state.value.query == cur.query && _state.value.tab == 2) {
                        _state.value = _state.value.copy(
                            ytResults = (cur.ytResults + res.data.items).distinctBy { it.videoId },
                            ytNextPage = res.data.nextPage,
                            loading = false
                        )
                    }
                }
                else -> if (_state.value.query == cur.query && _state.value.tab == 2) {
                    _state.value = _state.value.copy(loading = false)
                }
            }
        }
    }

    fun clearRecent() = viewModelScope.launch { catalogRepo.clearRecentSearches() }

    fun toggleWatchLater(vid: String) = viewModelScope.launch { libraryRepo.toggleWatchLater(vid) }
}

data class WatchUiState(
    val vid: String = "",
    val video: VideoEntity? = null,
    val streamInfo: ExtractedStreamInfo? = null,
    val mentions: List<MentionEntity> = emptyList(),
    val htRelated: List<VideoEntity> = emptyList(),
    val ytComments: List<ExtractedComment> = emptyList(),
    val ytCommentsWarning: String? = null,
    val ytCommentsDisabled: Boolean = false,
    val ytCommentsNextPage: Page? = null,
    val ytCommentsLoading: Boolean = false,
    val commentReplies: Map<String, List<ExtractedComment>> = emptyMap(),
    val loadingReplyIds: Set<String> = emptySet(),
    val expandedReplyIds: Set<String> = emptySet(),
    val rydInfo: ReturnYouTubeDislikeInfo? = null,
    val deArrow: DeArrowBranding? = null,
    val downloadOptions: List<DownloadOption> = emptyList(),
    val libraryState: LibraryStateEntity? = null,
    val userPlaylists: List<UserPlaylistEntity> = emptyList(),
    val containingPlaylistIds: Set<Long> = emptySet(),
    val activeTab: Int = 0, // 0=HN Comments, 1=Related HT, 2=Related YT, 3=YT Comments, 4=Chapters
    val stanceFilter: String = "", // ""=All, strong_rec, rec, reference, joke, critical
    val message: String? = null,
    val loadingDetail: Boolean = true
)

class WatchViewModel(
    private val catalogRepo: CatalogRepository,
    private val libraryRepo: LibraryRepository,
    private val extractor: VideoExtractor,
    private val playerController: PlayerController,
    private val downloadManager: AppDownloadManager,
    private val rydClient: ReturnYouTubeDislikeClient,
    private val deArrowClient: DeArrowClient,
    private val settingsStore: SettingsStore,
    private val cookieJar: YouTubeCookieJar
) : ViewModel() {
    val playerState = playerController.state
    val playerProgress = playerController.progress
    val settings = settingsStore.settingsFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    private val _ui = MutableStateFlow(WatchUiState())
    val ui: StateFlow<WatchUiState> = _ui.asStateFlow()

    val completedDownload = MutableStateFlow<DownloadEntity?>(null)
    private var stateJob: Job? = null
    private var dlJob: Job? = null
    private var playlistsJob: Job? = null

    fun openVideo(vid: String, playlistSlug: String? = null, autoPlay: Boolean = true) {
        if (_ui.value.vid == vid && _ui.value.video != null) return
        stateJob?.cancel()
        dlJob?.cancel()
        _ui.value = WatchUiState(vid = vid, loadingDetail = true)

        stateJob = viewModelScope.launch {
            libraryRepo.observeState(vid).collect { st ->
                _ui.value = _ui.value.copy(libraryState = st)
            }
        }
        dlJob = viewModelScope.launch {
            downloadManager.observeCompletedForVideo(vid).collect { dl ->
                completedDownload.value = dl
            }
        }

        viewModelScope.launch {
            val s = settingsStore.current()
            val bundle = catalogRepo.loadVideoDetail(vid)
            val displayThumb = thumbnailUrlFor(vid, s.thumbnailSource, bundle?.video?.thumbnailUrl.orEmpty())
            val title = bundle?.video?.title ?: vid
            val channel = bundle?.video?.channel.orEmpty()

            _ui.value = _ui.value.copy(
                video = bundle?.video,
                mentions = bundle?.mentions.orEmpty(),
                htRelated = bundle?.related.orEmpty(),
                loadingDetail = false
            )

            // Queue playlist context if opened from a HackerTube playlist.
            if (autoPlay && playerController.state.value.currentVid != vid) {
                try {
                    if (!playlistSlug.isNullOrBlank()) {
                        val plDetail = catalogRepo.getPlaylistDetail(playlistSlug)
                        val items = plDetail?.second?.map {
                            ActiveQueueItem(
                                it.video.vid,
                                it.video.title,
                                it.video.channel,
                                thumbnailUrlFor(it.video.vid, s.thumbnailSource)
                            )
                        }.orEmpty()
                        val idx = items.indexOfFirst { it.vid == vid }.coerceAtLeast(0)
                        if (items.isNotEmpty()) {
                            playerController.playQueue(items, idx)
                        } else {
                            playerController.loadAndPlay(vid, title, channel, displayThumb)
                        }
                    } else {
                        playerController.loadAndPlay(vid, title, channel, displayThumb)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    playerController.reportPlaybackError(e.message ?: "Failed to start playback")
                }
            }

            // Fetch live stream metadata for download options, subtitles, chapters, YT related.
            launch {
                val ext = extractor.fetchStream(vid)
                if (ext is ExtractionResult.Success) {
                    val info = ext.data
                    val opts = extractor.listDownloadOptions(info)
                    _ui.value = _ui.value.copy(streamInfo = info, downloadOptions = opts)
                    // Persist non-HN videos discovered via YouTube search into local table for history/likes.
                    if (_ui.value.video == null) {
                        val synthetic = VideoEntity(
                            vid = vid,
                            title = info.title,
                            channel = info.uploader,
                            summary = info.description.take(400),
                            whyHn = "Opened from YouTube search",
                            contentType = "other",
                            level = "general",
                            shelfLife = "evergreen",
                            primaryTopic = info.category,
                            tagsCsv = "",
                            areaIdsCsv = "",
                            categoryIdsCsv = "",
                            durationS = info.durationSeconds,
                            views = info.viewCount,
                            likes = info.likeCount ?: 0L,
                            published = info.uploadDate.orEmpty(),
                            publishedYear = info.uploadDate?.take(4)?.toIntOrNull() ?: 0,
                            thumbnailUrl = info.thumbnailUrl
                        )
                        catalogRepo.upsertExternalVideo(synthetic)
                        _ui.value = _ui.value.copy(video = synthetic)
                    }
                }
            }

            if (s.returnYouTubeDislikeEnabled) {
                launch {
                    catalogRepo.getCachedRydInfo(vid)?.let { cached ->
                        if (_ui.value.vid == vid && _ui.value.rydInfo == null) {
                            _ui.value = _ui.value.copy(rydInfo = cached)
                        }
                    }
                    val ryd = rydClient.fetchVotes(vid)
                    if (ryd != null) {
                        catalogRepo.cacheRydInfo(vid, ryd)
                        if (_ui.value.vid == vid) _ui.value = _ui.value.copy(rydInfo = ryd)
                    }
                }
            }
            if (s.deArrowEnabled) {
                launch {
                    catalogRepo.getCachedDeArrowBranding(vid)?.let { cached ->
                        if (_ui.value.vid == vid && _ui.value.deArrow == null) {
                            _ui.value = _ui.value.copy(deArrow = cached)
                        }
                    }
                    val brand = deArrowClient.fetchBranding(vid)
                    if (brand != null) {
                        catalogRepo.cacheDeArrowBranding(vid, brand)
                        if (_ui.value.vid == vid) _ui.value = _ui.value.copy(deArrow = brand)
                    }
                }
            }
        }
    }

    fun selectTab(tab: Int) {
        _ui.value = _ui.value.copy(activeTab = tab)
        if (tab == 3 && _ui.value.ytComments.isEmpty() && !_ui.value.ytCommentsLoading && !_ui.value.ytCommentsDisabled) {
            loadYtComments(reset = true)
        }
    }

    fun setStanceFilter(stance: String) {
        _ui.value = _ui.value.copy(stanceFilter = stance)
    }

    fun loadYtComments(reset: Boolean = false) {
        val vid = _ui.value.vid
        if (vid.isBlank() || _ui.value.ytCommentsLoading) return
        val next = if (reset) null else _ui.value.ytCommentsNextPage
        if (!reset && next == null) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(ytCommentsLoading = true)
            when (val res = extractor.fetchComments(vid, next)) {
                is ExtractionResult.Success -> _ui.value = _ui.value.copy(
                    ytComments = if (reset) res.data.comments else (_ui.value.ytComments + res.data.comments).distinctBy { it.id },
                    ytCommentsNextPage = res.data.nextPage,
                    ytCommentsDisabled = res.data.commentsDisabled,
                    ytCommentsWarning = res.data.warningMessage,
                    ytCommentsLoading = false
                )
                is ExtractionResult.CaptchaRequired -> _ui.value = _ui.value.copy(ytCommentsLoading = false, ytCommentsWarning = "Verification required")
                is ExtractionResult.NetworkError -> _ui.value = _ui.value.copy(ytCommentsLoading = false, ytCommentsWarning = res.message)
                is ExtractionResult.RateLimited -> _ui.value = _ui.value.copy(ytCommentsLoading = false, ytCommentsWarning = res.message)
                is ExtractionResult.Unavailable -> _ui.value = _ui.value.copy(ytCommentsLoading = false, ytCommentsWarning = res.reason)
            }
        }
    }

    fun toggleCommentReplies(comment: ExtractedComment) {
        val cid = comment.id
        val cur = _ui.value
        if (cid in cur.expandedReplyIds) {
            _ui.value = cur.copy(expandedReplyIds = cur.expandedReplyIds - cid)
            return
        }
        if (cid in cur.commentReplies) {
            _ui.value = cur.copy(expandedReplyIds = cur.expandedReplyIds + cid)
            return
        }
        val page = comment.repliesPage ?: return
        val vid = cur.vid
        if (vid.isBlank() || cid in cur.loadingReplyIds) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(
                loadingReplyIds = _ui.value.loadingReplyIds + cid,
                expandedReplyIds = _ui.value.expandedReplyIds + cid
            )
            val res = extractor.fetchCommentReplies(vid, page)
            val replies = if (res is ExtractionResult.Success) res.data.comments else emptyList()
            val warning = when (res) {
                is ExtractionResult.Success -> res.data.warningMessage
                is ExtractionResult.CaptchaRequired -> "Verification required for replies"
                is ExtractionResult.NetworkError -> res.message
                is ExtractionResult.RateLimited -> res.message
                is ExtractionResult.Unavailable -> res.reason
            }
            if (_ui.value.vid == vid) {
                _ui.value = _ui.value.copy(
                    commentReplies = if (replies.isNotEmpty()) _ui.value.commentReplies + (cid to replies) else _ui.value.commentReplies,
                    loadingReplyIds = _ui.value.loadingReplyIds - cid,
                    message = if (replies.isEmpty() && warning != null) warning else _ui.value.message
                )
            }
        }
    }

    fun toggleLike() = viewModelScope.launch {
        val vid = _ui.value.vid
        if (vid.isNotBlank()) libraryRepo.toggleLike(vid)
    }

    fun toggleDislike() = viewModelScope.launch {
        val vid = _ui.value.vid
        if (vid.isNotBlank()) libraryRepo.toggleDislike(vid)
    }

    fun toggleWatchLater() = viewModelScope.launch {
        val vid = _ui.value.vid
        if (vid.isNotBlank()) {
            val on = libraryRepo.toggleWatchLater(vid)
            _ui.value = _ui.value.copy(message = if (on) "Saved to Watch later" else "Removed from Watch later")
        }
    }

    fun startDownload(option: DownloadOption, subtitle: SubtitleTrack? = null) = viewModelScope.launch {
        val info = _ui.value.streamInfo ?: return@launch
        downloadManager.enqueue(info, option, subtitle)
        _ui.value = _ui.value.copy(message = "Download queued: ${option.label}")
    }

    fun refreshUserPlaylists() {
        playlistsJob?.cancel()
        playlistsJob = viewModelScope.launch {
            val vid = _ui.value.vid
            libraryRepo.observeUserPlaylists().collect { pls ->
                val containing = if (vid.isNotBlank()) libraryRepo.playlistIdsContaining(vid) else emptySet()
                _ui.value = _ui.value.copy(userPlaylists = pls, containingPlaylistIds = containing)
            }
        }
    }

    fun retryPlayback() {
        val vid = _ui.value.vid
        val v = _ui.value.video
        if (vid.isBlank()) return
        viewModelScope.launch {
            extractor.invalidate(vid)
            playerController.loadAndPlay(vid, v?.title ?: vid, v?.channel.orEmpty(), v?.thumbnailUrl.orEmpty(), bypassCache = true)
        }
    }

    fun toggleInUserPlaylist(playlistId: Long) = viewModelScope.launch {
        val vid = _ui.value.vid
        if (vid.isBlank()) return@launch
        val added = libraryRepo.toggleVideoInPlaylist(playlistId, vid)
        val set = libraryRepo.playlistIdsContaining(vid)
        _ui.value = _ui.value.copy(
            containingPlaylistIds = set,
            message = if (added) "Added to playlist" else "Removed from playlist"
        )
    }

    fun createAndAddPlaylist(name: String) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        val id = libraryRepo.createPlaylist(name)
        toggleInUserPlaylist(id)
    }

    fun onCaptchaCookiesSolved(cookieHeader: String) {
        val vid = _ui.value.vid
        if (vid.isBlank()) return
        if (cookieHeader.isNotBlank()) cookieJar.mergeFromHeader(cookieHeader)
        val v = _ui.value.video
        playerController.dismissCaptcha()
        viewModelScope.launch {
            settingsStore.update { it.copy(customYouTubeCookies = cookieJar.buildHeader()) }
            extractor.invalidate(vid)
            playerController.loadAndPlay(vid, v?.title ?: vid, v?.channel.orEmpty(), v?.thumbnailUrl.orEmpty(), bypassCache = true)
        }
    }

    fun consumeMessage() {
        _ui.value = _ui.value.copy(message = null)
    }
}

class LibraryViewModel(
    private val libraryRepo: LibraryRepository,
    private val downloadManager: AppDownloadManager
) : ViewModel() {
    val liked: StateFlow<List<VideoEntity>> = libraryRepo.observeLiked()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val watchLater: StateFlow<List<VideoEntity>> = libraryRepo.observeWatchLater()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val history: StateFlow<List<VideoEntity>> = libraryRepo.observeHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val userPlaylists: StateFlow<List<UserPlaylistEntity>> = libraryRepo.observeUserPlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun observeUserPlaylistVideos(id: Long) = libraryRepo.observeUserPlaylistVideos(id)
    fun createPlaylist(name: String, desc: String = "") = viewModelScope.launch {
        if (name.isNotBlank()) libraryRepo.createPlaylist(name, desc)
    }
    fun deletePlaylist(id: Long) = viewModelScope.launch { libraryRepo.deletePlaylist(id) }
    fun toggleVideoInPlaylist(playlistId: Long, vid: String) = viewModelScope.launch {
        val added = libraryRepo.toggleVideoInPlaylist(playlistId, vid)
        _message.value = if (added) "Added to playlist" else "Removed from playlist"
    }
    fun clearHistory() = viewModelScope.launch { libraryRepo.clearHistory() }
    fun toggleWatchLater(vid: String) = viewModelScope.launch { libraryRepo.toggleWatchLater(vid) }
    fun queueWatchLaterDownloads() = viewModelScope.launch {
        val list = watchLater.value
        if (list.isEmpty()) return@launch
        _message.value = "Queueing ${list.size} downloads…"
        val reqs = list.map { v -> BatchDownloadRequest(v.vid, v.title, v.channel, v.thumbnailUrl) }
        val ok = downloadManager.enqueueQuickBatch(reqs)
        _message.value = "Queued $ok/${list.size} downloads (sequential)"
    }
    fun consumeMessage() {
        _message.value = null
    }
}

class DownloadsViewModel(
    private val downloadManager: AppDownloadManager,
    private val playerController: PlayerController
) : ViewModel() {
    val downloads: StateFlow<List<DownloadEntity>> = downloadManager.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val totalBytes: StateFlow<Long> = downloadManager.observeTotalBytes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    fun pause(id: String) = viewModelScope.launch { downloadManager.pause(id) }
    fun resume(id: String) = viewModelScope.launch { downloadManager.resume(id) }
    fun delete(id: String, deleteFile: Boolean = true) = viewModelScope.launch { downloadManager.cancelAndDelete(id, deleteFile) }
    fun playOffline(item: DownloadEntity) = viewModelScope.launch {
        playerController.loadAndPlay(
            vid = item.vid,
            title = item.title,
            channel = item.channel,
            thumbnailUrl = item.thumbnailUrl,
            audioOnly = item.mode == "AUDIO"
        )
    }
}

class SettingsViewModel(
    private val settingsStore: SettingsStore,
    private val catalogRepo: CatalogRepository,
    private val backupManager: BackupManager,
    private val cookieJar: YouTubeCookieJar,
    private val extractor: VideoExtractor
) : ViewModel() {
    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val videoCount: StateFlow<Int> = catalogRepo.observeVideoCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val syncMeta: StateFlow<Map<String, String>> = catalogRepo.observeSyncMeta()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val importState: StateFlow<SeedImportState> = catalogRepo.importState

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) = viewModelScope.launch {
        settingsStore.update(transform)
        cookieJar.customCookieHeader = settingsStore.current().customYouTubeCookies
    }

    fun syncCatalogRemote() = viewModelScope.launch {
        _statusMessage.value = "Downloading latest catalog from hackertube.org…"
        runCatching { catalogRepo.syncLatestFromRemote() }
            .onSuccess { _statusMessage.value = "Catalog updated" }
            .onFailure { _statusMessage.value = "Sync failed: ${it.message}" }
    }

    fun importBackupJson(raw: String) = viewModelScope.launch {
        runCatching { backupManager.importJson(raw) }
            .onSuccess { count -> _statusMessage.value = "Imported $count library items" }
            .onFailure { _statusMessage.value = "Import failed: ${it.message}" }
    }

    suspend fun exportBackupJson(): String = backupManager.exportJson()

    fun clearStreamCache() {
        extractor.clearCache()
        _statusMessage.value = "Extractor cache cleared"
    }

    fun clearCookies() = viewModelScope.launch {
        cookieJar.clearUserCookies()
        settingsStore.update { it.copy(customYouTubeCookies = "") }
        _statusMessage.value = "Cookies cleared"
    }

    fun postStatus(msg: String) {
        _statusMessage.value = msg
    }

    fun consumeMessage() {
        _statusMessage.value = null
    }
}

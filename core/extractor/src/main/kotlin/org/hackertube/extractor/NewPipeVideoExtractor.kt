package org.hackertube.extractor

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamExtractor
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

@Serializable
private data class RemotePoTokenDto(
    val visitorData: String = "",
    val playerRequestPoToken: String = "",
    val streamingDataPoToken: String = "",
    val poToken: String = ""
)

/**
 * Optional HTTP PoTokenProvider bridge (mitigates NewPipeExtractor #1528 and #13824
 * when the user configures a BotGuard helper endpoint in Settings).
 */
class HttpPoTokenProvider(
    private val httpClient: OkHttpClient,
    private val endpointProvider: () -> String,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : PoTokenProvider {
    private data class CacheEntry(val result: PoTokenResult, val expiresAtMs: Long)
    private val tokenCache = ConcurrentHashMap<String, CacheEntry>()
    private val endpointCooldownUntil = ConcurrentHashMap<String, Long>()

    override fun getWebClientPoToken(videoId: String): PoTokenResult? {
        val endpoint = endpointProvider().trim().trimEnd('/')
        if (endpoint.isEmpty() || videoId.isBlank()) return null
        val cacheKey = "$endpoint|$videoId"
        val now = System.currentTimeMillis()
        tokenCache[cacheKey]?.let { entry ->
            if (now < entry.expiresAtMs) return entry.result
            tokenCache.remove(cacheKey, entry)
        }
        val cooldown = endpointCooldownUntil[endpoint] ?: 0L
        if (now < cooldown) return null

        return try {
            val url = endpoint.toHttpUrlOrNull()?.newBuilder()
                ?.addPathSegment("get_pot")
                ?.addQueryParameter("videoId", videoId)
                ?.build() ?: run {
                endpointCooldownUntil[endpoint] = now + NEGATIVE_BACKOFF_MS
                return null
            }
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    endpointCooldownUntil[endpoint] = System.currentTimeMillis() + NEGATIVE_BACKOFF_MS
                    return null
                }
                val body = resp.body.string()
                if (body.isBlank()) {
                    endpointCooldownUntil[endpoint] = System.currentTimeMillis() + NEGATIVE_BACKOFF_MS
                    return null
                }
                val dto = json.decodeFromString<RemotePoTokenDto>(body)
                val pot = dto.playerRequestPoToken.ifBlank { dto.poToken }
                val streamPot = dto.streamingDataPoToken.ifBlank { pot }
                if (dto.visitorData.isBlank() || pot.isBlank()) {
                    endpointCooldownUntil[endpoint] = System.currentTimeMillis() + NEGATIVE_BACKOFF_MS
                    return null
                }
                endpointCooldownUntil.remove(endpoint)
                val result = PoTokenResult(dto.visitorData, pot, streamPot)
                if (tokenCache.size >= MAX_CACHE_ENTRIES) {
                    val checkNow = System.currentTimeMillis()
                    tokenCache.entries.removeIf { it.value.expiresAtMs <= checkNow }
                    if (tokenCache.size >= MAX_CACHE_ENTRIES) tokenCache.clear()
                }
                tokenCache[cacheKey] = CacheEntry(result, System.currentTimeMillis() + ExtractedStreamInfo.STREAM_TTL_MS)
                result
            }
        } catch (_: Exception) {
            endpointCooldownUntil[endpoint] = System.currentTimeMillis() + NEGATIVE_BACKOFF_MS
            null
        }
    }

    fun getCachedPoToken(videoId: String): PoTokenResult? {
        val endpoint = endpointProvider().trim().trimEnd('/')
        if (endpoint.isEmpty() || videoId.isBlank()) return null
        val cacheKey = "$endpoint|$videoId"
        val entry = tokenCache[cacheKey] ?: return null
        return if (System.currentTimeMillis() < entry.expiresAtMs) {
            entry.result
        } else {
            tokenCache.remove(cacheKey, entry)
            null
        }
    }

    fun invalidate(videoId: String) {
        if (videoId.isBlank()) return
        val suffix = "|$videoId"
        tokenCache.keys.removeIf { it.endsWith(suffix) }
    }

    fun clear() {
        tokenCache.clear()
        endpointCooldownUntil.clear()
    }

    private companion object {
        const val MAX_CACHE_ENTRIES = 64
        const val NEGATIVE_BACKOFF_MS = 60_000L
    }
}

class NewPipeVideoExtractor(
    private val downloader: OkHttpDownloader,
    private val poTokenProvider: HttpPoTokenProvider? = null
) : VideoExtractor {

    @Volatile
    private var initialized = false
    private val initLock = Any()
    private val streamCache = ConcurrentHashMap<String, ExtractedStreamInfo>()
    private val streamLocks = ConcurrentHashMap<String, Mutex>()
    private val commentsExtractors = object : LinkedHashMap<String, CommentsInfo>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CommentsInfo>?): Boolean = size > 12
    }

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(initLock) {
            if (!initialized) {
                NewPipe.init(downloader, Localization.DEFAULT, ContentCountry.DEFAULT)
                if (poTokenProvider != null) {
                    YoutubeStreamExtractor.setPoTokenProvider(poTokenProvider)
                }
                initialized = true
            }
        }
    }

    override suspend fun fetchStream(
        videoId: String,
        bypassCache: Boolean
    ): ExtractionResult<ExtractedStreamInfo> = withContext(Dispatchers.IO) {
        val normalizedId = extractVideoId(videoId) ?: videoId.trim()
        if (normalizedId.isBlank()) return@withContext ExtractionResult.Unavailable("Invalid video ID")

        val mutex = streamLocks.computeIfAbsent(normalizedId) { Mutex() }
        mutex.withLock {
            if (!bypassCache) {
                streamCache[normalizedId]?.let { cached ->
                    if (!cached.isExpired) return@withContext ExtractionResult.Success(cached)
                }
            } else {
                streamCache.remove(normalizedId)
                poTokenProvider?.invalidate(normalizedId)
            }

            ensureInitialized()
            val url = canonicalWatchUrl(normalizedId)
            var lastError: Throwable? = null

            // Retry transient network/parsing glitches with short backoff (addresses #13824 flakes).
            for (attempt in 0..1) {
                try {
                    val info = StreamInfo.getInfo(ServiceList.YouTube, url)
                    val activePoToken = poTokenProvider?.getCachedPoToken(normalizedId)?.streamingDataPoToken
                    val mapped = mapStreamInfo(normalizedId, info, activePoToken)
                    if (streamCache.size >= MAX_STREAM_CACHE_ENTRIES) {
                        streamCache.entries.removeIf { it.value.isExpired }
                        if (streamCache.size >= MAX_STREAM_CACHE_ENTRIES) streamCache.clear()
                    }
                    streamCache[normalizedId] = mapped
                    return@withContext ExtractionResult.Success(mapped)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ReCaptchaException) {
                    poTokenProvider?.invalidate(normalizedId)
                    return@withContext ExtractionResult.CaptchaRequired(e.url?.takeIf { it.isNotBlank() } ?: url)
                } catch (e: AgeRestrictedContentException) {
                    return@withContext ExtractionResult.Unavailable(
                        "This video is age-restricted on YouTube. Sign in via verification cookies in Settings to try watching."
                    )
                } catch (e: GeographicRestrictionException) {
                    return@withContext ExtractionResult.Unavailable(
                        "This video is region-restricted in your country on YouTube."
                    )
                } catch (e: PrivateContentException) {
                    return@withContext ExtractionResult.Unavailable(
                        "This video is private and cannot be played."
                    )
                } catch (e: ContentNotAvailableException) {
                    return@withContext ExtractionResult.Unavailable(
                        e.message?.takeIf { it.isNotBlank() } ?: "This video is unavailable on YouTube."
                    )
                } catch (e: IOException) {
                    lastError = e
                    if (attempt == 0) delay(500L)
                } catch (e: ExtractionException) {
                    lastError = e
                    val lower = e.message.orEmpty().lowercase(Locale.ROOT)
                    if ("403" in lower) poTokenProvider?.invalidate(normalizedId)
                    if ("429" in lower || "bot" in lower || "sign in" in lower || "private" in lower || "confirm your age" in lower) {
                        break
                    }
                    if (attempt == 0) delay(400L)
                } catch (e: Exception) {
                    return@withContext ExtractionResult.NetworkError(e.message ?: "Extraction failed", e)
                }
            }

            val err = lastError
            val msg = err?.message.orEmpty()
            return@withContext when {
                "429" in msg || "bot" in msg.lowercase() || "sign in" in msg.lowercase() ->
                    ExtractionResult.RateLimited(msg.ifBlank { "YouTube rate-limited this request" })
                err is IOException ->
                    ExtractionResult.NetworkError(msg.ifBlank { "Network error" }, err)
                else ->
                    ExtractionResult.Unavailable(msg.ifBlank { "Could not extract video streams" })
            }
        }
    }

    override suspend fun fetchComments(
        videoId: String,
        nextPage: Page?
    ): ExtractionResult<CommentsPage> = withContext(Dispatchers.IO) {
        ensureInitialized()
        val normalizedId = extractVideoId(videoId) ?: videoId.trim()
        val url = canonicalWatchUrl(normalizedId)
        try {
            if (nextPage == null) {
                val info = CommentsInfo.getInfo(ServiceList.YouTube, url)
                synchronized(commentsExtractors) { commentsExtractors[normalizedId] = info }
                val items = info.relatedItems.mapNotNull { runCatching { mapComment(it) }.getOrNull() }
                ExtractionResult.Success(
                    CommentsPage(
                        comments = items,
                        nextPage = info.nextPage,
                        commentsDisabled = info.isCommentsDisabled
                    )
                )
            } else {
                val prev = synchronized(commentsExtractors) { commentsExtractors[normalizedId] }
                val page = try {
                    if (prev != null) {
                        CommentsInfo.getMoreItems(ServiceList.YouTube, prev, nextPage)
                    } else {
                        CommentsInfo.getMoreItems(ServiceList.YouTube, url, nextPage)
                    }
                } catch (_: ParsingException) {
                    // Mitigates NewPipeExtractor #1558: continuation parse failure must not crash loaded comments.
                    return@withContext ExtractionResult.Success(
                        CommentsPage(
                            comments = emptyList(),
                            nextPage = null,
                            warningMessage = "More comments unavailable right now"
                        )
                    )
                }
                val items = page.items.mapNotNull { runCatching { mapComment(it) }.getOrNull() }
                ExtractionResult.Success(CommentsPage(comments = items, nextPage = page.nextPage))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ReCaptchaException) {
            ExtractionResult.CaptchaRequired(e.url?.takeIf { it.isNotBlank() } ?: url)
        } catch (e: ParsingException) {
            ExtractionResult.Success(
                CommentsPage(
                    comments = emptyList(),
                    nextPage = null,
                    warningMessage = e.message ?: "Could not parse YouTube comments"
                )
            )
        } catch (e: IOException) {
            ExtractionResult.NetworkError(e.message ?: "Network error loading comments", e)
        } catch (e: Exception) {
            ExtractionResult.Unavailable(e.message ?: "Comments unavailable")
        }
    }

    override suspend fun fetchCommentReplies(
        videoId: String,
        repliesPage: Page
    ): ExtractionResult<CommentsPage> = withContext(Dispatchers.IO) {
        ensureInitialized()
        val normalizedId = extractVideoId(videoId) ?: videoId.trim()
        val url = canonicalWatchUrl(normalizedId)
        try {
            val prev = synchronized(commentsExtractors) { commentsExtractors[normalizedId] }
            val page = try {
                if (prev != null) {
                    CommentsInfo.getMoreItems(ServiceList.YouTube, prev, repliesPage)
                } else {
                    CommentsInfo.getMoreItems(ServiceList.YouTube, url, repliesPage)
                }
            } catch (_: ParsingException) {
                // Mitigates NewPipeExtractor #1558: reply continuation parse failure must not crash thread.
                return@withContext ExtractionResult.Success(
                    CommentsPage(
                        comments = emptyList(),
                        nextPage = null,
                        warningMessage = "Replies unavailable right now"
                    )
                )
            }
            val items = page.items.mapNotNull { runCatching { mapComment(it) }.getOrNull() }
            ExtractionResult.Success(CommentsPage(comments = items, nextPage = page.nextPage))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ReCaptchaException) {
            ExtractionResult.CaptchaRequired(e.url?.takeIf { it.isNotBlank() } ?: url)
        } catch (e: ParsingException) {
            ExtractionResult.Success(
                CommentsPage(
                    comments = emptyList(),
                    nextPage = null,
                    warningMessage = "Replies unavailable right now"
                )
            )
        } catch (e: IOException) {
            ExtractionResult.NetworkError(e.message ?: "Network error loading replies", e)
        } catch (e: Exception) {
            ExtractionResult.Unavailable(e.message ?: "Replies unavailable")
        }
    }

    override suspend fun searchYouTube(
        query: String,
        nextPage: Page?
    ): ExtractionResult<SearchPage> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext ExtractionResult.Success(SearchPage(emptyList(), null))
        ensureInitialized()
        try {
            val handler = ServiceList.YouTube.searchQHFactory.fromQuery(query.trim())
            val itemsPage = if (nextPage == null) {
                val info = SearchInfo.getInfo(ServiceList.YouTube, handler)
                info.relatedItems to info.nextPage
            } else {
                val more = SearchInfo.getMoreItems(ServiceList.YouTube, handler, nextPage)
                more.items to more.nextPage
            }
            val videos = itemsPage.first
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { item ->
                    val id = extractVideoId(item.url) ?: return@mapNotNull null
                    RelatedStreamItem(
                        videoId = id,
                        title = item.name.orEmpty(),
                        channel = item.uploaderName.orEmpty(),
                        durationSeconds = item.duration.coerceAtLeast(0L),
                        viewCount = item.viewCount.coerceAtLeast(0L),
                        thumbnailUrl = item.thumbnails.maxByOrNull { it.width }?.url
                            ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
                    )
                }
            ExtractionResult.Success(SearchPage(items = videos, nextPage = itemsPage.second))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ReCaptchaException) {
            val fallbackUrl = "https://www.youtube.com/results?search_query=${URLEncoder.encode(query.trim(), "UTF-8")}"
            ExtractionResult.CaptchaRequired(e.url?.takeIf { it.isNotBlank() } ?: fallbackUrl)
        } catch (e: IOException) {
            ExtractionResult.NetworkError(e.message ?: "Network error during YouTube search", e)
        } catch (e: Exception) {
            ExtractionResult.Unavailable(e.message ?: "YouTube search failed")
        }
    }

    override fun invalidate(videoId: String) {
        val id = extractVideoId(videoId) ?: videoId
        streamCache.remove(id)
        poTokenProvider?.invalidate(id)
        synchronized(commentsExtractors) { commentsExtractors.remove(id) }
    }

    override fun clearCache() {
        streamCache.clear()
        synchronized(commentsExtractors) { commentsExtractors.clear() }
        poTokenProvider?.clear()
    }

    override fun listDownloadOptions(info: ExtractedStreamInfo): List<DownloadOption> {
        val options = mutableListOf<DownloadOption>()
        val bestM4a = selectBestAudio(info, preferM4a = true)
        val bestOpus = info.audioStreams
            .filter {
                it.url.isNotBlank() &&
                    it.delivery == StreamDelivery.PROGRESSIVE &&
                    !it.isAutoDubbed &&
                    (it.codec.startsWith("opus", true) || it.formatName.equals("WEBMA_OPUS", true))
            }
            .maxByOrNull { it.bitrate }
        val durationS = info.durationSeconds.coerceAtLeast(1L)

        // Progressive muxed options (single file, no remux needed)
        info.muxedVideoStreams
            .filter { it.url.isNotBlank() && it.delivery == StreamDelivery.PROGRESSIVE }
            .sortedWith(
                compareByDescending<StreamTrack> { it.height }
                    .thenByDescending { it.fps }
                    .thenByDescending { it.isMp4MuxCompatible }
                    .thenByDescending { it.bitrate }
            )
            .distinctBy { "${it.height}-${it.fps}-${it.codecLabel}" }
            .forEach { v ->
                val est = if (v.contentLength > 0) v.contentLength else (v.bitrate.coerceAtLeast(300_000) / 8L) * durationS
                val container = if (v.isMp4MuxCompatible) "mp4" else "webm"
                options += DownloadOption(
                    id = "mux_${v.itag}_${v.height}",
                    label = "${v.height}p${if (v.fps > 30) v.fps else ""} ${v.codecLabel} (Direct)",
                    subLabel = "${container.uppercase(Locale.ROOT)} • no muxing needed",
                    isAudioOnly = false,
                    container = container,
                    videoTrack = v,
                    audioTrack = null,
                    requiresMux = false,
                    estimatedBytes = est
                )
            }

        // Adaptive video + best M4A audio (remuxed on-device via media3-muxer / MediaMuxer)
        if (bestM4a != null && bestM4a.delivery == StreamDelivery.PROGRESSIVE) {
            val muxable = info.videoOnlyStreams
                .filter {
                    it.url.isNotBlank() &&
                        it.delivery == StreamDelivery.PROGRESSIVE &&
                        it.isMp4MuxCompatible &&
                        it.height >= 360
                }
                .sortedWith(
                    compareByDescending<StreamTrack> { it.height }
                        .thenByDescending { it.fps }
                        .thenByDescending { codecRank(it.codec, preferred = "H264") }
                        .thenByDescending { it.bitrate }
                )
                .distinctBy { "${it.height}-${it.fps}-${it.codecLabel}" }

            muxable.forEach { v ->
                val vBytes = if (v.contentLength > 0) v.contentLength else (v.bitrate.coerceAtLeast(400_000) / 8L) * durationS
                val aBytes = if (bestM4a.contentLength > 0) bestM4a.contentLength else (bestM4a.bitrate.coerceAtLeast(96_000) / 8L) * durationS
                options += DownloadOption(
                    id = "adap_${v.itag}_${bestM4a.itag}",
                    label = "${v.height}p${if (v.fps > 30) v.fps else ""} ${v.codecLabel}",
                    subLabel = "MP4 • Video + AAC ${bestM4a.bitrate / 1000}kbps (remuxed)",
                    isAudioOnly = false,
                    container = "mp4",
                    videoTrack = v,
                    audioTrack = bestM4a,
                    requiresMux = true,
                    estimatedBytes = vBytes + aBytes
                )
            }
        }

        // Audio-only options
        val progressiveAudio = info.audioStreams.filter {
            it.url.isNotBlank() && it.delivery == StreamDelivery.PROGRESSIVE
        }
        listOfNotNull(bestM4a?.takeIf { it.delivery == StreamDelivery.PROGRESSIVE }, bestOpus)
            .plus(progressiveAudio.sortedByDescending { it.bitrate }.take(4))
            .distinctBy { it.itag }
            .sortedByDescending { it.bitrate }
            .forEach { a ->
                val ext = if (a.formatName.equals("M4A", true) || a.codec.startsWith("mp4a", true)) "m4a" else "webm"
                val kbps = (a.bitrate / 1000).coerceAtLeast(32)
                val est = if (a.contentLength > 0) a.contentLength else (a.bitrate.coerceAtLeast(64_000) / 8L) * durationS
                options += DownloadOption(
                    id = "aud_${a.itag}_$ext",
                    label = "Audio ${kbps} kbps ${a.codecLabel}",
                    subLabel = "${ext.uppercase(Locale.ROOT)} • audio only",
                    isAudioOnly = true,
                    container = ext,
                    videoTrack = null,
                    audioTrack = a,
                    requiresMux = false,
                    estimatedBytes = est
                )
            }

        return options
    }

    override fun listAudioLanguageOptions(info: ExtractedStreamInfo): List<StreamTrack> {
        val candidates = info.audioStreams.filter { it.url.isNotBlank() }
        if (candidates.isEmpty()) return emptyList()
        return candidates
            .groupBy { track ->
                val langKey = (track.audioLanguageTag ?: track.audioTrackName ?: track.audioTrackId ?: "default")
                    .trim()
                    .lowercase(Locale.ROOT)
                "$langKey|${track.isAutoDubbed}"
            }
            .values
            .mapNotNull { group ->
                group.sortedWith(
                    compareByDescending<StreamTrack> { it.delivery == StreamDelivery.PROGRESSIVE }
                        .thenByDescending { it.isMp4MuxCompatible }
                        .thenByDescending { it.bitrate }
                ).firstOrNull()
            }
            .sortedWith(
                compareBy<StreamTrack> { it.isAutoDubbed }
                    .thenBy { (it.audioTrackName ?: it.audioLanguageTag ?: it.audioTrackId ?: "").lowercase(Locale.ROOT) }
                    .thenByDescending { it.bitrate }
            )
    }

    override fun selectBestAudio(info: ExtractedStreamInfo, preferM4a: Boolean): StreamTrack? {
        val candidates = info.audioStreams.filter { it.url.isNotBlank() && !it.isAutoDubbed }
            .ifEmpty { info.audioStreams.filter { it.url.isNotBlank() } }
        if (candidates.isEmpty()) return null
        return if (preferM4a) {
            candidates.sortedWith(
                compareByDescending<StreamTrack> { it.isMp4MuxCompatible }
                    .thenByDescending { it.bitrate }
            ).firstOrNull()
        } else {
            candidates.maxByOrNull { it.bitrate }
        }
    }

    override fun selectBestMuxedOrAdaptiveVideo(
        info: ExtractedStreamInfo,
        maxHeight: Int,
        preferredCodec: String
    ): Pair<StreamTrack?, StreamTrack?> {
        val cap = if (maxHeight <= 0) Int.MAX_VALUE else maxHeight
        val adaptive = info.videoOnlyStreams
            .filter { it.url.isNotBlank() && it.height in 1..cap }
            .sortedWith(
                compareByDescending<StreamTrack> { it.height }
                    .thenByDescending { codecRank(it.codec, preferredCodec) }
                    .thenByDescending { it.fps }
            )
            .firstOrNull()
        val audio = selectBestAudio(info, preferM4a = true)
        if (adaptive != null && audio != null) return adaptive to audio

        val muxed = info.muxedVideoStreams
            .filter { it.url.isNotBlank() && it.height in 1..cap }
            .maxByOrNull { it.height }
            ?: info.muxedVideoStreams.filter { it.url.isNotBlank() }.maxByOrNull { it.height }
        return muxed to null
    }

    override fun canonicalWatchUrl(input: String): String {
        val id = extractVideoId(input) ?: input.trim()
        return "https://www.youtube.com/watch?v=$id"
    }

    override fun extractVideoId(input: String): String? {
        val s = input.trim()
        if (VIDEO_ID_REGEX.matches(s)) return s
        val patterns = listOf(
            Regex("""[?&]v=([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])"""),
            Regex("""youtu\.be/([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])"""),
            Regex("""hackertube\.org/watch/([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])"""),
            Regex("""(?:youtube\.com|youtube-nocookie\.com)/(?:shorts|embed|live|v)/([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])""")
        )
        for (p in patterns) {
            val m = p.find(s)
            if (m != null) return m.groupValues[1]
        }
        return null
    }

    private fun mapStreamInfo(videoId: String, info: StreamInfo, poToken: String?): ExtractedStreamInfo {
        val muxed = info.videoStreams.orEmpty().mapNotNull { mapVideoStream(it) }
        val videoOnly = info.videoOnlyStreams.orEmpty().mapNotNull { mapVideoStream(it) }
        val audio = info.audioStreams.orEmpty().mapNotNull { mapAudioStream(it) }
        val encodedPot = poToken?.takeIf { it.isNotBlank() }?.let { URLEncoder.encode(it, "UTF-8") }
        // Mitigates #1366: forward URL-encoded poToken to YouTube subtitle URLs if available.
        val subs = info.subtitles.orEmpty()
            .filter { it.isUrl && it.content.isNotBlank() }
            .sortedBy { subtitleFormatRank(it.extension) }
            .map { sub ->
                val rawUrl = sub.content
                val subHost = runCatching { URI(rawUrl).host.orEmpty() }.getOrDefault("").lowercase(Locale.ROOT)
                val isYtHost = subHost == "youtube.com" || subHost.endsWith(".youtube.com") ||
                    subHost == "googlevideo.com" || subHost.endsWith(".googlevideo.com")
                val finalUrl = if (encodedPot != null && isYtHost && "pot=" !in rawUrl) {
                    val sep = if ('?' in rawUrl) "&" else "?"
                    "$rawUrl${sep}pot=$encodedPot"
                } else rawUrl
                SubtitleTrack(
                    url = finalUrl,
                    languageTag = sub.languageTag.orEmpty(),
                    displayName = sub.name?.takeIf { it.isNotBlank() } ?: sub.displayLanguageName.orEmpty(),
                    extension = sub.extension.orEmpty().ifBlank { "vtt" },
                    isAutoGenerated = sub.isAutoGenerated
                )
            }
            .distinctBy { "${it.languageTag}-${it.isAutoGenerated}" }

        val chapters = info.streamSegments.orEmpty().map { seg ->
            VideoChapter(
                title = seg.title.orEmpty(),
                startMs = seg.startTimeSeconds.coerceAtLeast(0) * 1000L,
                previewUrl = seg.previewUrl
            )
        }

        val related = info.relatedItems.orEmpty()
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { item ->
                val id = extractVideoId(item.url) ?: return@mapNotNull null
                RelatedStreamItem(
                    videoId = id,
                    title = item.name.orEmpty(),
                    channel = item.uploaderName.orEmpty(),
                    durationSeconds = item.duration.coerceAtLeast(0L),
                    viewCount = item.viewCount.coerceAtLeast(0L),
                    thumbnailUrl = item.thumbnails.maxByOrNull { it.width }?.url
                        ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
                )
            }

        // Mitigates #1439: negative/missing likeCount normalized to null for RYD/HackerTube fallback.
        val safeLikeCount = info.likeCount.takeIf { it >= 0L }
        val isLive = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM

        val isoDate = runCatching { info.uploadDate?.offsetDateTime()?.toLocalDate()?.toString() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: info.textualUploadDate

        return ExtractedStreamInfo(
            videoId = videoId,
            title = info.name.orEmpty(),
            uploader = info.uploaderName.orEmpty(),
            uploaderUrl = info.uploaderUrl.orEmpty(),
            uploaderAvatarUrl = info.uploaderAvatars.maxByOrNull { it.width }?.url,
            viewCount = info.viewCount.coerceAtLeast(0L),
            likeCount = safeLikeCount,
            durationSeconds = info.duration.coerceAtLeast(0L),
            uploadDate = isoDate,
            description = runCatching { info.description?.content.orEmpty() }.getOrDefault(""),
            thumbnailUrl = info.thumbnails.maxByOrNull { it.width }?.url
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            muxedVideoStreams = muxed,
            videoOnlyStreams = videoOnly,
            audioStreams = audio,
            dashMpdUrl = info.dashMpdUrl?.takeIf { it.isNotBlank() },
            hlsUrl = info.hlsUrl?.takeIf { it.isNotBlank() },
            subtitles = subs,
            chapters = chapters,
            relatedItems = related,
            isLive = isLive,
            ageLimit = info.ageLimit,
            category = info.category.orEmpty(),
            extractedAtMs = System.currentTimeMillis()
        )
    }

    private fun mapVideoStream(v: VideoStream): StreamTrack? {
        if (!v.isUrl || v.content.isBlank()) return null
        val contentLength = runCatching { v.itagItem?.contentLength ?: -1L }.getOrDefault(-1L)
        return StreamTrack(
            url = v.content,
            formatName = v.format?.name.orEmpty(),
            mimeType = v.format?.mimeType ?: "video/mp4",
            resolution = v.getResolution().orEmpty(),
            height = v.height.coerceAtLeast(0),
            fps = v.fps.coerceAtLeast(0),
            bitrate = v.bitrate.coerceAtLeast(0),
            codec = v.codec.orEmpty(),
            isVideoOnly = v.isVideoOnly(),
            isAudioOnly = false,
            contentLength = contentLength,
            itag = v.itag,
            delivery = mapDelivery(v.deliveryMethod)
        )
    }

    private fun mapAudioStream(a: AudioStream): StreamTrack? {
        if (!a.isUrl || a.content.isBlank()) return null
        val contentLength = runCatching { a.itagItem?.contentLength ?: -1L }.getOrDefault(-1L)
        val br = when {
            a.averageBitrate > 0 -> a.averageBitrate * 1000
            a.bitrate > 0 -> a.bitrate
            else -> 128_000
        }
        val locale = runCatching { a.audioLocale }.getOrNull()
        val langTag = locale?.toLanguageTag()?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
        val trackId = runCatching { a.audioTrackId }.getOrNull()?.takeIf { it.isNotBlank() }
        val rawTrackName = a.audioTrackName?.takeIf { it.isNotBlank() }
        val displayTrackName = rawTrackName
            ?: locale?.getDisplayName(Locale.ENGLISH)?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
            ?: trackId
        val trackType = runCatching { a.audioTrackType }.getOrNull()
        val autoDub = when (trackType) {
            AudioTrackType.ORIGINAL -> false
            AudioTrackType.DUBBED, AudioTrackType.DESCRIPTIVE, AudioTrackType.SECONDARY -> true
            null -> rawTrackName.orEmpty().contains("auto", ignoreCase = true) ||
                rawTrackName.orEmpty().contains("dubbed", ignoreCase = true)
        }
        return StreamTrack(
            url = a.content,
            formatName = a.format?.name.orEmpty(),
            mimeType = a.format?.mimeType ?: "audio/mp4",
            resolution = "",
            height = 0,
            fps = 0,
            bitrate = br,
            codec = a.codec.orEmpty(),
            isVideoOnly = false,
            isAudioOnly = true,
            contentLength = contentLength,
            itag = a.itag,
            delivery = mapDelivery(a.deliveryMethod),
            audioTrackName = displayTrackName,
            isAutoDubbed = autoDub,
            audioTrackId = trackId,
            audioLanguageTag = langTag
        )
    }

    private fun mapComment(c: org.schabi.newpipe.extractor.comments.CommentsInfoItem): ExtractedComment {
        return ExtractedComment(
            id = c.commentId.orEmpty().ifBlank { "${c.uploaderName}_${c.textualUploadDate}_${c.hashCode()}" },
            author = c.uploaderName.orEmpty(),
            avatarUrl = c.uploaderAvatars.maxByOrNull { it.width }?.url,
            text = runCatching { c.commentText.content.orEmpty() }.getOrDefault(""),
            likeCount = c.likeCount.coerceAtLeast(0),
            publishedTime = c.textualUploadDate.orEmpty(),
            replyCount = c.replyCount.coerceAtLeast(0),
            isPinned = c.isPinned,
            isChannelOwner = c.isChannelOwner,
            isHeartedByUploader = c.isHeartedByUploader,
            isEdited = runCatching { c.isEdited }.getOrDefault(false),
            repliesPage = runCatching { c.replies }.getOrNull()
        )
    }

    private fun mapDelivery(method: DeliveryMethod?): StreamDelivery = when (method) {
        DeliveryMethod.DASH -> StreamDelivery.DASH
        DeliveryMethod.HLS -> StreamDelivery.HLS
        else -> StreamDelivery.PROGRESSIVE
    }

    private fun codecRank(codec: String, preferred: String): Int {
        val c = codec.lowercase(Locale.ROOT)
        val p = preferred.uppercase(Locale.ROOT)
        return when {
            p == "AV1" && c.startsWith("av01") -> 3
            p == "VP9" && (c.startsWith("vp9") || c.startsWith("vp09")) -> 3
            p == "H264" && c.startsWith("avc1") -> 3
            c.startsWith("avc1") -> 2
            c.startsWith("vp9") || c.startsWith("vp09") -> 1
            else -> 0
        }
    }

    private fun subtitleFormatRank(ext: String?): Int = when (ext?.lowercase(Locale.ROOT)) {
        "vtt" -> 0
        "srt" -> 1
        "ttml" -> 2
        else -> 3
    }

    companion object {
        private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
        private const val MAX_STREAM_CACHE_ENTRIES = 64
    }
}

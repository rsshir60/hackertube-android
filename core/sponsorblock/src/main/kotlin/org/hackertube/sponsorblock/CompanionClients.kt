package org.hackertube.sponsorblock

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

@Serializable
private data class RydResponseDto(
    val id: String = "",
    val likes: Long = 0L,
    val dislikes: Long = 0L,
    val rating: Double = 0.0,
    val viewCount: Long = 0L
)

class ReturnYouTubeDislikeClient(
    private val httpClient: OkHttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
    private val baseUrl: String = "https://returnyoutubedislikeapi.com"
) {
    private data class CacheEntry(val value: ReturnYouTubeDislikeInfo, val expiresAtMs: Long)
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    suspend fun fetchVotes(videoId: String): ReturnYouTubeDislikeInfo? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null
        val now = System.currentTimeMillis()
        cache[videoId]?.let { entry ->
            if (now < entry.expiresAtMs) return@withContext entry.value
            cache.remove(videoId, entry)
        }

        val url = baseUrl.trim().trimEnd('/').toHttpUrlOrNull()?.newBuilder()
            ?.addPathSegment("votes")
            ?.addQueryParameter("videoId", videoId)
            ?.build() ?: return@withContext null

        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "HackerTubeAndroid/1.0")
            .build()

        try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body.string()
                if (body.isBlank()) return@withContext null
                val dto = json.decodeFromString<RydResponseDto>(body)
                val info = ReturnYouTubeDislikeInfo(
                    id = dto.id.ifBlank { videoId },
                    likes = dto.likes.coerceAtLeast(0L),
                    dislikes = dto.dislikes.coerceAtLeast(0L),
                    rating = dto.rating.takeIf { it.isFinite() }?.coerceIn(0.0, 5.0) ?: 0.0,
                    viewCount = dto.viewCount.coerceAtLeast(0L)
                )
                if (cache.size >= MAX_CACHE_ENTRIES) {
                    cache.entries.removeIf { it.value.expiresAtMs <= now }
                    if (cache.size >= MAX_CACHE_ENTRIES) cache.clear()
                }
                cache[videoId] = CacheEntry(info, now + CACHE_TTL_MS)
                info
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val CACHE_TTL_MS = 2 * 60 * 60 * 1000L
        const val MAX_CACHE_ENTRIES = 256
    }
}

@Serializable
private data class DeArrowResponseDto(
    val titles: List<DeArrowTitleDto> = emptyList(),
    val thumbnails: List<DeArrowThumbnailDto> = emptyList()
)

@Serializable
private data class DeArrowTitleDto(
    val title: String = "",
    val original: Boolean = false,
    val votes: Int = 0,
    val locked: Boolean = false
)

@Serializable
private data class DeArrowThumbnailDto(
    val timestamp: Double? = null,
    val original: Boolean = false,
    val votes: Int = 0,
    val locked: Boolean = false
)

class DeArrowClient(
    private val httpClient: OkHttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
    private val defaultBaseUrl: String = SponsorBlockClient.DEFAULT_BASE_URL
) {
    private data class CacheEntry(val value: DeArrowBranding, val expiresAtMs: Long)
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    suspend fun fetchBranding(
        videoId: String,
        baseUrl: String = defaultBaseUrl
    ): DeArrowBranding? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cacheKey = "$cleanBase|$videoId"
        val now = System.currentTimeMillis()
        cache[cacheKey]?.let { entry ->
            if (now < entry.expiresAtMs) return@withContext entry.value
            cache.remove(cacheKey, entry)
        }

        val prefix = SponsorBlockClient.sha256Prefix(videoId, 4)
        val url = cleanBase.toHttpUrlOrNull()?.newBuilder()
            ?.addPathSegments("api/branding/$prefix")
            ?.build() ?: return@withContext null

        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "HackerTubeAndroid/1.0")
            .build()

        try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body.string()
                if (body.isBlank()) return@withContext null
                val map = json.decodeFromString<Map<String, DeArrowResponseDto>>(body)
                val entry = map[videoId] ?: return@withContext null
                val bestTitle = entry.titles
                    .filter { !it.original && (it.locked || it.votes >= 0) && it.title.isNotBlank() }
                    .maxByOrNull { (if (it.locked) 10000 else 0) + it.votes }
                    ?.title
                    ?.replace(">", "")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                val bestThumbTime = entry.thumbnails
                    .filter {
                        val ts = it.timestamp
                        !it.original && ts != null && ts.isFinite() && ts >= 0.0 && (it.locked || it.votes >= 0)
                    }
                    .maxByOrNull { (if (it.locked) 10000 else 0) + it.votes }
                    ?.timestamp
                val result = DeArrowBranding(bestTitle, bestThumbTime, videoId)
                if (cache.size >= MAX_CACHE_ENTRIES) {
                    cache.entries.removeIf { it.value.expiresAtMs <= now }
                    if (cache.size >= MAX_CACHE_ENTRIES) cache.clear()
                }
                cache[cacheKey] = CacheEntry(result, now + CACHE_TTL_MS)
                result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        const val MAX_CACHE_ENTRIES = 256
    }
}

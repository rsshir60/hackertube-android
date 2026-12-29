package org.hackertube.sponsorblock

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

@Serializable
private data class SbVideoBucketDto(
    val videoID: String,
    val segments: List<SbSegmentDto> = emptyList()
)

@Serializable
private data class SbSegmentDto(
    val segment: List<Double> = emptyList(),
    @SerialName("UUID") val uuid: String = "",
    val category: String = "",
    val actionType: String = "skip",
    val videoDuration: Double = 0.0,
    val description: String = "",
    val locked: Int = 0,
    val votes: Int = 0
)

class SponsorBlockClient(
    private val httpClient: OkHttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
    private val defaultBaseUrl: String = DEFAULT_BASE_URL
) {
    private data class CacheEntry(
        val segments: List<SponsorSegment>,
        val expiresAtMs: Long
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    suspend fun fetchSegments(
        videoId: String,
        categories: Set<SponsorCategory> = SponsorCategory.entries.toSet(),
        baseUrl: String = defaultBaseUrl,
        bypassCache: Boolean = false
    ): List<SponsorSegment> = withContext(Dispatchers.IO) {
        if (videoId.isBlank() || categories.isEmpty()) return@withContext emptyList()
        val cleanBase = baseUrl.trim().trimEnd('/')
        val sortedKeys = categories.map { it.wireKey }.sorted()
        val cacheKey = "$cleanBase|$videoId|${sortedKeys.joinToString(",")}"
        val now = System.currentTimeMillis()
        if (!bypassCache) {
            cache[cacheKey]?.let { entry ->
                if (now < entry.expiresAtMs) return@withContext entry.segments
                cache.remove(cacheKey, entry)
            }
        }

        val prefix = sha256Prefix(videoId, 4)
        val normalizedBase = cleanBase.toHttpUrlOrNull() ?: return@withContext emptyList()
        val url = normalizedBase.newBuilder()
            .addPathSegments("api/skipSegments/$prefix")
            .addQueryParameter("categories", json.encodeToString(sortedKeys))
            .addQueryParameter("actionTypes", json.encodeToString(listOf("skip", "mute", "poi", "chapter")))
            .addQueryParameter("service", "YouTube")
            .build()

        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "HackerTubeAndroid/1.0")
            .build()

        try {
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    putCache(cacheKey, emptyList(), now + NEGATIVE_CACHE_TTL_MS)
                    return@withContext emptyList()
                }
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body.string()
                if (body.isBlank()) return@withContext emptyList()
                val buckets = json.decodeFromString<List<SbVideoBucketDto>>(body)
                val segments = buckets
                    .firstOrNull { it.videoID == videoId }
                    ?.segments
                    ?.mapNotNull { dto ->
                        val cat = SponsorCategory.fromWireKey(dto.category) ?: return@mapNotNull null
                        if (dto.segment.size < 2) return@mapNotNull null
                        val startSec = dto.segment[0]
                        val endSec = dto.segment[1]
                        if (!startSec.isFinite() || !endSec.isFinite()) return@mapNotNull null
                        val startMs = (startSec * 1000.0).toLong().coerceAtLeast(0L)
                        val endMs = (endSec * 1000.0).toLong()
                        if (endMs < startMs) return@mapNotNull null
                        if (dto.actionType != "poi" && dto.actionType != "chapter" && endMs == startMs) return@mapNotNull null
                        val durMs = if (dto.videoDuration.isFinite()) {
                            (dto.videoDuration * 1000.0).toLong().coerceAtLeast(0L)
                        } else 0L
                        SponsorSegment(
                            uuid = dto.uuid,
                            startMs = startMs,
                            endMs = endMs,
                            category = cat,
                            actionType = dto.actionType,
                            videoDurationMs = durMs,
                            description = dto.description,
                            locked = dto.locked != 0,
                            votes = dto.votes
                        )
                    }
                    ?.sortedBy { it.startMs }
                    ?: emptyList()
                putCache(cacheKey, segments, now + CACHE_TTL_MS)
                segments
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun putCache(key: String, segments: List<SponsorSegment>, expiresAtMs: Long) {
        if (cache.size >= MAX_CACHE_ENTRIES) {
            val now = System.currentTimeMillis()
            cache.entries.removeIf { it.value.expiresAtMs <= now }
            if (cache.size >= MAX_CACHE_ENTRIES) cache.clear()
        }
        cache[key] = CacheEntry(segments, expiresAtMs)
    }

    fun clearCache() {
        cache.clear()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://sponsor.ajay.app"
        private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        private const val NEGATIVE_CACHE_TTL_MS = 30 * 60 * 1000L
        private const val MAX_CACHE_ENTRIES = 256

        fun sha256Prefix(input: String, length: Int = 4): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            val hex = buildString(digest.size * 2) {
                for (b in digest) {
                    val v = b.toInt() and 0xFF
                    append(HEX_CHARS[v ushr 4])
                    append(HEX_CHARS[v and 0x0F])
                }
            }
            return hex.take(length.coerceIn(4, 32))
        }

        private const val HEX_CHARS = "0123456789abcdef"
    }
}

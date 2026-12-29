package org.hackertube.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.hackertube.data.db.MentionEntity
import org.hackertube.data.db.VideoEntity
import java.io.IOException
import java.io.InputStream

class HackerTubeApiClient(
    private val httpClient: OkHttpClient,
    val json: Json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true },
    private val baseUrlProvider: () -> String = { DEFAULT_BASE_URL }
) {
    private fun base() = baseUrlProvider().trim().trimEnd('/').ifEmpty { DEFAULT_BASE_URL }

    private suspend inline fun <reified T> getJson(path: String, params: Map<String, String> = emptyMap()): T =
        withContext(Dispatchers.IO) {
            val builder = "${base()}$path".toHttpUrlOrNull()?.newBuilder()
                ?: throw IOException("Invalid HackerTube URL: ${base()}$path")
            params.forEach { (k, v) -> if (v.isNotEmpty()) builder.addQueryParameter(k, v) }
            val req = Request.Builder()
                .url(builder.build())
                .header("Accept", "application/json")
                .header("User-Agent", "HackerTubeAndroid/1.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} on $path")
                json.decodeFromString<T>(resp.body.string())
            }
        }

    suspend fun getStats(): ApiStatsDto = getJson("/api/stats")

    suspend fun getExport(): ApiExportDto = getJson("/api/export")

    suspend fun getBrowse(): List<ApiAreaDto> = getJson("/api/browse")

    suspend fun getPlaylists(): List<ApiPlaylistSummaryDto> = getJson("/api/playlists")

    suspend fun getPlaylist(slug: String): ApiPlaylistDetailDto =
        getJson("/api/playlist", mapOf("slug" to slug))

    suspend fun getVideoDetail(vid: String): ApiVideoDetailResponseDto =
        getJson("/api/video", mapOf("vid" to vid))

    suspend fun getRelated(vid: String, limit: Int = 20): List<ApiVideoDto> =
        getJson("/api/related", mapOf("vid" to vid, "n" to limit.toString()))

    suspend fun getDocs(vids: List<String>): List<ApiVideoDto> =
        if (vids.isEmpty()) emptyList() else getJson("/api/docs", mapOf("vids" to vids.joinToString(",")))

    suspend fun getFeed(
        likes: List<String>,
        dislikes: List<String>,
        seen: List<String>,
        seed: String,
        offset: Int,
        n: Int = 36
    ): List<ApiVideoDto> = getJson(
        "/api/feed",
        mapOf(
            "like" to likes.takeLast(50).joinToString(","),
            "dislike" to dislikes.takeLast(50).joinToString(","),
            "seen" to seen.takeLast(200).joinToString(","),
            "seed" to seed,
            "offset" to offset.toString(),
            "n" to n.toString()
        )
    )

    suspend fun getList(params: Map<String, String>): List<ApiVideoDto> = getJson("/api/list", params)

    suspend fun search(query: String, params: Map<String, String> = emptyMap()): ApiSearchResponseDto =
        getJson("/api/search", params + ("q" to query))

    suspend fun <R> downloadArchive(block: suspend (InputStream, Long) -> R): R = withContext(Dispatchers.IO) {
        val url = "${base()}/download/hackertube-data.zip".toHttpUrlOrNull()
            ?: throw IOException("Invalid HackerTube archive URL: ${base()}/download/hackertube-data.zip")
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "HackerTubeAndroid/1.0")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Archive download failed: HTTP ${resp.code}")
            block(resp.body.byteStream(), resp.body.contentLength())
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://hackertube.org"
    }
}

private val stancesJsonCodec = Json

fun ApiVideoDto.toEntity(detailFetched: Boolean = false, now: Long = System.currentTimeMillis()): VideoEntity {
    val areaIds = categories.mapNotNull { it.area.takeIf(String::isNotBlank) }.distinct()
    val catIds = categories.mapNotNull { it.id.takeIf(String::isNotBlank) }.distinct()
    val pubYear = published.take(4).toIntOrNull() ?: 0
    val hnObj = hn
    val stancesStr = hnObj?.stances?.takeIf { it.isNotEmpty() }?.let { stancesJsonCodec.encodeToString(it) } ?: "{}"
    val thumb = thumbnail.ifBlank { if (vid.isNotBlank()) "https://i.ytimg.com/vi/$vid/hq2.jpg" else "" }
    return VideoEntity(
        vid = vid,
        title = title,
        channel = channel,
        summary = summary,
        whyHn = whyHn,
        contentType = contentType,
        level = level,
        shelfLife = shelfLife,
        primaryTopic = primaryTopic,
        tagsCsv = tags.joinToString(","),
        areaIdsCsv = areaIds.joinToString(","),
        categoryIdsCsv = catIds.joinToString(","),
        durationS = durationS,
        views = views,
        likes = likes,
        published = published.take(10),
        publishedYear = pubYear,
        thumbnailUrl = thumb,
        hnMentions = hnObj?.mentions ?: 0,
        hnRecommenders = hnObj?.recommenders ?: 0,
        hnRecMonths = hnObj?.recMonths ?: 0,
        hnStrongRecs = hnObj?.strong ?: 0,
        hnFirstYear = hnObj?.first?.toIntOrNull() ?: 0,
        hnLastYear = hnObj?.last?.toIntOrNull() ?: 0,
        hnLastRec = hnObj?.lastRec.orEmpty(),
        hnScore = score,
        stancesJson = stancesStr,
        topQuoteText = quote?.text.orEmpty(),
        topQuoteCommentId = quote?.id ?: 0L,
        topQuoteYear = quote?.year.orEmpty(),
        detailFetched = detailFetched,
        updatedAt = now
    )
}

fun ApiCommentDto.toEntity(vid: String): MentionEntity = MentionEntity(
    id = id,
    vid = vid,
    author = author,
    ym = ym,
    storyTitle = story,
    stance = stance,
    why = why,
    quote = quote,
    text = text
)

fun ArchiveVideoDto.toEntity(now: Long = System.currentTimeMillis()): VideoEntity {
    val areaIds = categories.mapNotNull { it.area.takeIf(String::isNotBlank) }.distinct()
    val catIds = categories.mapNotNull { it.id.takeIf(String::isNotBlank) }.distinct()
    val hnObj = hn
    val stancesStr = hnObj?.stances?.takeIf { it.isNotEmpty() }?.let { stancesJsonCodec.encodeToString(it) } ?: "{}"
    val lastYear = hnObj?.lastYear ?: 0
    return VideoEntity(
        vid = vid,
        title = title,
        channel = channel,
        summary = summary,
        whyHn = whyHn,
        contentType = contentType,
        level = level,
        shelfLife = shelfLife,
        primaryTopic = primaryTopic,
        tagsCsv = tags.joinToString(","),
        areaIdsCsv = areaIds.joinToString(","),
        categoryIdsCsv = catIds.joinToString(","),
        thumbnailUrl = if (vid.isNotBlank()) "https://i.ytimg.com/vi/$vid/hq2.jpg" else "",
        hnMentions = hnObj?.mentions ?: 0,
        hnRecommenders = hnObj?.recommenders ?: 0,
        hnRecMonths = hnObj?.recMonths ?: 0,
        hnStrongRecs = hnObj?.strongRecs ?: 0,
        hnFirstYear = hnObj?.firstYear ?: 0,
        hnLastYear = lastYear,
        hnLastRec = if (lastYear > 0) "$lastYear-01" else "",
        hnScore = score,
        stancesJson = stancesStr,
        topQuoteText = quote?.text.orEmpty(),
        topQuoteCommentId = quote?.hnCommentId ?: 0L,
        topQuoteYear = quote?.year.orEmpty(),
        detailFetched = false,
        updatedAt = now
    )
}

fun ArchiveMentionDto.toEntity(): MentionEntity = MentionEntity(
    id = hnCommentId,
    vid = vid,
    author = author,
    ym = month,
    storyTitle = storyTitle,
    stance = stance,
    why = why,
    quote = quote,
    text = text
)

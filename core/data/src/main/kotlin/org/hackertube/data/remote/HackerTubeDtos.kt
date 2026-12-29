package org.hackertube.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ApiConfigDto(
    @SerialName("frames_source") val framesSource: String = "youtube"
)

@Serializable
data class ApiStatsDto(
    val videos: Int = 0,
    val comments: Int = 0,
    val recommenders: Int = 0,
    @SerialName("first_year") val firstYear: String = "",
    @SerialName("last_year") val lastYear: String = "",
    val areas: Int = 0,
    val categories: Int = 0
)

@Serializable
data class ApiExportZipDto(
    val name: String = "",
    val bytes: Long = 0L
)

@Serializable
data class ApiExportDto(
    val name: String = "",
    val generated: String = "",
    val videos: Int = 0,
    val mentions: Int = 0,
    val zip: ApiExportZipDto? = null
)

@Serializable
data class ApiCategoryRefDto(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val area: String = "",
    @SerialName("area_name") val areaName: String = ""
)

@Serializable
data class ApiAreaDto(
    val id: String = "",
    val name: String = "",
    val count: Int = 0,
    val categories: List<ApiCategoryItemDto> = emptyList()
)

@Serializable
data class ApiCategoryItemDto(
    val id: String = "",
    val name: String = "",
    val count: Int = 0,
    val description: String = ""
)

@Serializable
data class ApiQuoteDto(
    val text: String = "",
    val id: Long = 0L,
    val year: String = ""
)

@Serializable
data class ApiHnStatsDto(
    val mentions: Int = 0,
    val recommenders: Int = 0,
    @SerialName("rec_months") val recMonths: Int = 0,
    val strong: Int = 0,
    val first: String = "",
    val last: String = "",
    @SerialName("last_rec") val lastRec: String = "",
    val stances: Map<String, Int> = emptyMap()
)

@Serializable
data class ApiVideoDto(
    val vid: String = "",
    val title: String = "",
    val channel: String = "",
    val published: String = "",
    @SerialName("duration_s") val durationS: Long = 0L,
    val views: Long = 0L,
    val likes: Long = 0L,
    val thumbnail: String = "",
    val summary: String = "",
    @SerialName("why_hn") val whyHn: String = "",
    @SerialName("content_type") val contentType: String = "",
    val level: String = "",
    @SerialName("shelf_life") val shelfLife: String = "",
    @SerialName("primary_topic") val primaryTopic: String = "",
    val tags: List<String> = emptyList(),
    val categories: List<ApiCategoryRefDto> = emptyList(),
    val quote: ApiQuoteDto? = null,
    val hn: ApiHnStatsDto? = null,
    val score: Double = 0.0,
    val note: String = ""
)

@Serializable
data class ApiCommentDto(
    val id: Long = 0L,
    val author: String = "",
    val ym: String = "",
    val story: String = "",
    val stance: String = "",
    val why: String = "",
    val quote: String = "",
    val text: String = ""
)

@Serializable
data class ApiVideoDetailResponseDto(
    val video: ApiVideoDto,
    val comments: List<ApiCommentDto> = emptyList()
)

@Serializable
data class ApiSearchResponseDto(
    val weak: Boolean = false,
    val results: List<ApiVideoDto> = emptyList()
)

@Serializable
data class ApiPlaylistSummaryDto(
    val slug: String = "",
    val title: String = "",
    val pitch: String = "",
    val kind: String = "",
    val tier: String = "deep",
    val minutes: Int = 0,
    val count: Int = 0,
    val cover: List<String> = emptyList()
)

@Serializable
data class ApiPlaylistDetailDto(
    val slug: String = "",
    val title: String = "",
    val tier: String = "deep",
    val kind: String = "",
    val pitch: String = "",
    val intro: String = "",
    val minutes: Int = 0,
    val videos: List<ApiVideoDto> = emptyList()
)

// Archive JSONL DTOs (distinct keys from live REST API!)
@Serializable
data class ArchiveQuoteDto(
    val text: String = "",
    @SerialName("hn_comment_id") val hnCommentId: Long = 0L,
    val year: String = ""
)

@Serializable
data class ArchiveHnDto(
    val mentions: Int = 0,
    val recommenders: Int = 0,
    @SerialName("rec_months") val recMonths: Int = 0,
    @SerialName("strong_recs") val strongRecs: Int = 0,
    @SerialName("first_year") val firstYear: Int = 0,
    @SerialName("last_year") val lastYear: Int = 0,
    val stances: Map<String, Int> = emptyMap()
)

@Serializable
data class ArchiveVideoDto(
    val vid: String = "",
    val title: String = "",
    val channel: String = "",
    val summary: String = "",
    @SerialName("why_hn") val whyHn: String = "",
    @SerialName("content_type") val contentType: String = "",
    val level: String = "",
    @SerialName("shelf_life") val shelfLife: String = "",
    @SerialName("primary_topic") val primaryTopic: String = "",
    val tags: List<String> = emptyList(),
    val categories: List<ApiCategoryRefDto> = emptyList(),
    val quote: ArchiveQuoteDto? = null,
    val hn: ArchiveHnDto? = null,
    val score: Double = 0.0
)

@Serializable
data class ArchiveMentionDto(
    @SerialName("hn_comment_id") val hnCommentId: Long = 0L,
    val vid: String = "",
    val author: String = "",
    val month: String = "",
    @SerialName("story_title") val storyTitle: String = "",
    val stance: String = "",
    val why: String = "",
    val quote: String = "",
    val text: String = ""
)

@Serializable
data class ArchiveRelatedPairDto(
    val vid: String = "",
    @SerialName("shared_recommenders") val sharedRecommenders: Double = 1.0
)

@Serializable
data class ArchiveRelatedRowDto(
    val vid: String = "",
    val related: List<ArchiveRelatedPairDto> = emptyList()
)

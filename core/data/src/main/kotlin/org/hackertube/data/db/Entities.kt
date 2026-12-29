package org.hackertube.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "videos",
    indices = [
        Index(value = ["hnScore"]),
        Index(value = ["hnLastRec"]),
        Index(value = ["views"]),
        Index(value = ["durationS"]),
        Index(value = ["publishedYear"]),
        Index(value = ["contentType"]),
        Index(value = ["shelfLife"])
    ]
)
data class VideoEntity(
    @PrimaryKey val vid: String,
    val title: String,
    val channel: String,
    val summary: String,
    val whyHn: String,
    val contentType: String,
    val level: String,
    val shelfLife: String,
    val primaryTopic: String,
    val tagsCsv: String,
    val areaIdsCsv: String,
    val categoryIdsCsv: String,
    val durationS: Long = 0L,
    val views: Long = 0L,
    val likes: Long = 0L,
    val published: String = "",
    val publishedYear: Int = 0,
    val thumbnailUrl: String = "",
    val hnMentions: Int = 0,
    val hnRecommenders: Int = 0,
    val hnRecMonths: Int = 0,
    val hnStrongRecs: Int = 0,
    val hnFirstYear: Int = 0,
    val hnLastYear: Int = 0,
    val hnLastRec: String = "",
    val hnScore: Double = 0.0,
    val stancesJson: String = "{}",
    val topQuoteText: String = "",
    val topQuoteCommentId: Long = 0L,
    val topQuoteYear: String = "",
    val detailFetched: Boolean = false,
    val updatedAt: Long = 0L
)

@Fts4(contentEntity = VideoEntity::class)
@Entity(tableName = "videos_fts")
data class VideoFtsEntity(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Int,
    val title: String,
    val channel: String,
    val summary: String,
    val whyHn: String,
    val primaryTopic: String,
    val tagsCsv: String,
    val topQuoteText: String
)

@Entity(
    tableName = "mentions",
    indices = [Index(value = ["vid"]), Index(value = ["stance"])]
)
data class MentionEntity(
    @PrimaryKey val id: Long,
    val vid: String,
    val author: String,
    val ym: String,
    val storyTitle: String,
    val stance: String,
    val why: String,
    val quote: String,
    val text: String
)

@Entity(tableName = "areas")
data class AreaEntity(
    @PrimaryKey val id: String,
    val name: String,
    val videoCount: Int
)

@Entity(
    tableName = "categories",
    indices = [Index(value = ["areaId"])]
)
data class CategoryEntity(
    @PrimaryKey val id: String,
    val areaId: String,
    val name: String,
    val description: String,
    val videoCount: Int
)

@Entity(
    tableName = "related_edges",
    primaryKeys = ["vid", "relatedVid"],
    indices = [Index(value = ["vid"])]
)
data class RelatedEdgeEntity(
    val vid: String,
    val relatedVid: String,
    val weight: Double
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val slug: String,
    val title: String,
    val tier: String,
    val kind: String,
    val pitch: String,
    val intro: String,
    val minutes: Int,
    val count: Int,
    val coverVidsCsv: String,
    val syncedAt: Long
)

@Entity(
    tableName = "playlist_videos",
    primaryKeys = ["slug", "vid"],
    indices = [Index(value = ["slug", "position"])]
)
data class PlaylistVideoEntity(
    val slug: String,
    val vid: String,
    val position: Int,
    val note: String
)

@Entity(
    tableName = "library_state",
    indices = [
        Index(value = ["liked"]),
        Index(value = ["watchLater"]),
        Index(value = ["lastWatchedAt"]),
        Index(value = ["seen"])
    ]
)
data class LibraryStateEntity(
    @PrimaryKey val vid: String,
    val liked: Boolean = false,
    val disliked: Boolean = false,
    val watchLater: Boolean = false,
    val watchLaterAt: Long = 0L,
    val lastWatchedAt: Long = 0L,
    val resumePositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val seen: Boolean = false
)

@Entity(tableName = "user_playlists")
data class UserPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "user_playlist_items",
    primaryKeys = ["playlistId", "vid"],
    indices = [Index(value = ["playlistId", "position"]), Index(value = ["vid"])]
)
data class UserPlaylistItemEntity(
    val playlistId: Long,
    val vid: String,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "downloads",
    indices = [Index(value = ["vid"]), Index(value = ["status"])]
)
data class DownloadEntity(
    @PrimaryKey val id: String,
    val vid: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String,
    val mode: String, // VIDEO | AUDIO
    val qualityLabel: String,
    val container: String,
    val videoUrl: String?,
    val audioUrl: String?,
    val subtitleUrl: String?,
    val subtitleLang: String?,
    val localUri: String? = null,
    val subtitleLocalUri: String? = null,
    val tempVideoPath: String? = null,
    val tempAudioPath: String? = null,
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: String, // QUEUED | DOWNLOADING | MUXING | PAUSED | COMPLETED | FAILED | CANCELLED
    val errorMessage: String? = null,
    val workId: String? = null,
    val durationS: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long = 0L
)

@Entity(tableName = "sponsor_cache")
data class SponsorCacheEntity(
    @PrimaryKey val vid: String,
    val segmentsJson: String,
    val fetchedAt: Long
)

@Entity(tableName = "ryd_cache")
data class RydCacheEntity(
    @PrimaryKey val vid: String,
    val infoJson: String,
    val fetchedAt: Long
)

@Entity(tableName = "dearrow_cache")
data class DeArrowCacheEntity(
    @PrimaryKey val vid: String,
    val brandingJson: String,
    val fetchedAt: Long
)

@Entity(tableName = "sync_meta")
data class SyncMetaEntity(
    @PrimaryKey val key: String,
    val value: String
)

@Entity(tableName = "recent_searches")
data class RecentSearchEntity(
    @PrimaryKey val query: String,
    val searchedAt: Long
)

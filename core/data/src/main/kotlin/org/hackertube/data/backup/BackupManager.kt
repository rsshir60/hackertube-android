package org.hackertube.data.backup

import androidx.room.withTransaction
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.hackertube.data.db.HackerTubeDatabase
import org.hackertube.data.db.LibraryStateEntity
import org.hackertube.data.db.RecentSearchEntity
import org.hackertube.data.db.UserPlaylistEntity
import org.hackertube.data.db.UserPlaylistItemEntity

@Serializable
data class BackupPlaylistDto(
    val name: String,
    val description: String = "",
    val vids: List<String> = emptyList()
)

/**
 * Compatible with hackertube.org web localStorage keys (likes, dislikes, later, seen)
 * plus resume positions, timestamps, recent searches, and custom user playlists.
 */
@Serializable
data class HackerTubeBackupDto(
    val version: Int = 2,
    val exportedAt: Long = System.currentTimeMillis(),
    val likes: List<String> = emptyList(),
    val dislikes: List<String> = emptyList(),
    val later: List<String> = emptyList(),
    val seen: List<String> = emptyList(),
    val resumeMs: Map<String, Long> = emptyMap(),
    val playlists: List<BackupPlaylistDto> = emptyList(),
    val watchLaterAt: Map<String, Long> = emptyMap(),
    val lastWatchedAt: Map<String, Long> = emptyMap(),
    val durationMs: Map<String, Long> = emptyMap(),
    val recentSearches: List<String> = emptyList()
)

class BackupManager(
    private val database: HackerTubeDatabase,
    private val json: Json = Json { ignoreUnknownKeys = true; prettyPrint = true; coerceInputValues = true }
) {
    suspend fun exportJson(): String {
        val dto = database.withTransaction {
            val states = database.libraryDao().getAllStates()
            val pls = database.userPlaylistDao().getAll().map { pl ->
                BackupPlaylistDto(
                    name = pl.name,
                    description = pl.description,
                    vids = database.userPlaylistDao().getItems(pl.id).map { it.vid }
                )
            }
            val searches = database.recentSearchDao().getAll().map { it.query }
            HackerTubeBackupDto(
                version = CURRENT_VERSION,
                likes = states.filter { it.liked }.map { it.vid },
                dislikes = states.filter { it.disliked }.map { it.vid },
                later = states.filter { it.watchLater }.sortedBy { it.watchLaterAt }.map { it.vid },
                seen = states.filter { it.seen }.sortedByDescending { it.lastWatchedAt }.map { it.vid },
                resumeMs = states.filter { it.resumePositionMs > 0L }.associate { it.vid to it.resumePositionMs },
                playlists = pls,
                watchLaterAt = states.filter { it.watchLater && it.watchLaterAt > 0L }.associate { it.vid to it.watchLaterAt },
                lastWatchedAt = states.filter { it.lastWatchedAt > 0L }.associate { it.vid to it.lastWatchedAt },
                durationMs = states.filter { it.durationMs > 0L }.associate { it.vid to it.durationMs },
                recentSearches = searches
            )
        }
        return json.encodeToString(dto)
    }

    suspend fun importJson(raw: String): Int {
        val dto = json.decodeFromString<HackerTubeBackupDto>(raw)
        val now = System.currentTimeMillis()
        val likesSet = dto.likes.filter { it.isNotBlank() }.toSet()
        val dislikesSet = dto.dislikes.filter { it.isNotBlank() }.toSet()
        val laterSet = dto.later.filter { it.isNotBlank() }.toCollection(LinkedHashSet())
        val seenSet = dto.seen.filter { it.isNotBlank() }.toSet()
        val cleanResume = dto.resumeMs
            .filter { (k, v) -> k.isNotBlank() && v > 0L }
            .mapValues { (_, v) -> v.coerceAtMost(MAX_DURATION_MS) }
        val cleanDuration = dto.durationMs
            .filter { (k, v) -> k.isNotBlank() && v > 0L }
            .mapValues { (_, v) -> v.coerceAtMost(MAX_DURATION_MS) }
        val allVids = buildSet {
            addAll(likesSet)
            addAll(dislikesSet)
            addAll(laterSet)
            addAll(seenSet)
            addAll(cleanResume.keys)
            addAll(dto.lastWatchedAt.keys.filter { it.isNotBlank() })
        }
        database.withTransaction {
            allVids.forEachIndexed { idx, vid ->
                val existing = database.libraryDao().getState(vid) ?: LibraryStateEntity(vid = vid)
                val liked = existing.liked || vid in likesSet
                val disliked = !liked && (existing.disliked || vid in dislikesSet)
                val watchLater = existing.watchLater || vid in laterSet
                val resumePos = cleanResume[vid] ?: existing.resumePositionMs
                val durMs = maxOf(existing.durationMs, cleanDuration[vid] ?: 0L)
                val seen = existing.seen || vid in seenSet || vid in cleanResume
                val importedLastWatched = dto.lastWatchedAt[vid]?.takeIf { it > 0L }
                val lastWatchedAt = when {
                    importedLastWatched != null -> maxOf(existing.lastWatchedAt, importedLastWatched)
                    existing.lastWatchedAt == 0L && (vid in seenSet || vid in cleanResume) -> now + idx
                    else -> existing.lastWatchedAt
                }
                val importedWatchLaterAt = dto.watchLaterAt[vid]?.takeIf { it > 0L }
                val watchLaterAt = when {
                    vid in laterSet && existing.watchLaterAt == 0L -> importedWatchLaterAt ?: (now + idx)
                    else -> existing.watchLaterAt
                }
                database.libraryDao().upsert(
                    existing.copy(
                        liked = liked,
                        disliked = disliked,
                        watchLater = watchLater,
                        watchLaterAt = watchLaterAt,
                        lastWatchedAt = lastWatchedAt,
                        durationMs = durMs,
                        seen = seen,
                        resumePositionMs = resumePos
                    )
                )
            }
            val existingPlaylists = database.userPlaylistDao().getAll()
                .associateBy { it.name.trim() }
                .toMutableMap()
            dto.playlists.forEach { bp ->
                val cleanName = bp.name.trim()
                if (cleanName.isEmpty()) return@forEach
                val cleanVids = bp.vids.filter { it.isNotBlank() }.distinct()
                val existingPl = existingPlaylists[cleanName]
                if (existingPl != null) {
                    val existingVids = database.userPlaylistDao().getItems(existingPl.id).map { it.vid }.toSet()
                    var nextPos = database.userPlaylistDao().nextPosition(existingPl.id)
                    cleanVids.forEach { vid ->
                        if (vid !in existingVids) {
                            database.userPlaylistDao().addItem(UserPlaylistItemEntity(existingPl.id, vid, nextPos++))
                        }
                    }
                } else {
                    val id = database.userPlaylistDao().createPlaylist(
                        UserPlaylistEntity(name = cleanName, description = bp.description.trim())
                    )
                    existingPlaylists[cleanName] = UserPlaylistEntity(id = id, name = cleanName, description = bp.description.trim())
                    cleanVids.forEachIndexed { pos, vid ->
                        database.userPlaylistDao().addItem(UserPlaylistItemEntity(id, vid, pos))
                    }
                }
            }
            dto.recentSearches.asReversed().forEachIndexed { idx, q ->
                val trimmed = q.trim()
                if (trimmed.isNotEmpty()) {
                    database.recentSearchDao().put(RecentSearchEntity(trimmed, now + idx))
                }
            }
        }
        return allVids.size
    }

    companion object {
        const val CURRENT_VERSION = 2
        const val MAX_DURATION_MS = 100L * 60L * 60L * 1000L
    }
}

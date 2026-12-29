package org.hackertube.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(videos: List<VideoEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(video: VideoEntity)

    @Query("SELECT * FROM videos WHERE vid = :vid LIMIT 1")
    suspend fun getById(vid: String): VideoEntity?

    @Query("SELECT * FROM videos WHERE vid = :vid LIMIT 1")
    fun observeById(vid: String): Flow<VideoEntity?>

    @Query("SELECT * FROM videos WHERE vid IN (:vids)")
    suspend fun getByIds(vids: List<String>): List<VideoEntity>

    @Query("SELECT COUNT(*) FROM videos")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM videos")
    fun observeCount(): Flow<Int>

    @RawQuery(observedEntities = [VideoEntity::class])
    suspend fun queryVideos(query: SupportSQLiteQuery): List<VideoEntity>

    @Query(
        """
        SELECT v.* FROM videos v
        JOIN videos_fts fts ON v.rowid = fts.rowid
        WHERE videos_fts MATCH :ftsQuery
        ORDER BY v.hnScore DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun searchFts(ftsQuery: String, limit: Int, offset: Int): List<VideoEntity>

    @Query(
        """
        UPDATE videos SET
          durationS = CASE WHEN :durationS > 0 THEN :durationS ELSE durationS END,
          views = CASE WHEN :views > 0 THEN :views ELSE views END,
          likes = CASE WHEN :likes > 0 THEN :likes ELSE likes END,
          published = CASE WHEN :published != '' THEN :published ELSE published END,
          publishedYear = CASE WHEN :publishedYear > 0 THEN :publishedYear ELSE publishedYear END,
          thumbnailUrl = CASE WHEN :thumbnailUrl != '' THEN :thumbnailUrl ELSE thumbnailUrl END,
          updatedAt = :updatedAt
        WHERE vid = :vid
        """
    )
    suspend fun enrichLiveStats(
        vid: String,
        durationS: Long,
        views: Long,
        likes: Long,
        published: String,
        publishedYear: Int,
        thumbnailUrl: String,
        updatedAt: Long
    )

    @Query("DELETE FROM videos_fts")
    suspend fun clearFts()

    @Query("INSERT INTO videos_fts(videos_fts) VALUES('rebuild')")
    suspend fun rebuildFts()
}

@Dao
interface MentionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(mentions: List<MentionEntity>)

    @Query("SELECT * FROM mentions WHERE vid = :vid ORDER BY CASE stance WHEN 'strong_rec' THEN 0 WHEN 'rec' THEN 1 WHEN 'reference' THEN 2 WHEN 'joke' THEN 3 ELSE 4 END, ym DESC")
    suspend fun getForVideo(vid: String): List<MentionEntity>

    @Query("SELECT COUNT(*) FROM mentions")
    suspend fun count(): Int
}

@Dao
interface TaxonomyDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAreas(areas: List<AreaEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategories(categories: List<CategoryEntity>)

    @Query("SELECT * FROM areas ORDER BY videoCount DESC")
    fun observeAreas(): Flow<List<AreaEntity>>

    @Query("SELECT * FROM areas ORDER BY videoCount DESC")
    suspend fun getAreas(): List<AreaEntity>

    @Query("SELECT * FROM categories WHERE areaId = :areaId ORDER BY videoCount DESC")
    suspend fun getCategoriesForArea(areaId: String): List<CategoryEntity>

    @Query("SELECT * FROM categories ORDER BY videoCount DESC")
    suspend fun getAllCategories(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id LIMIT 1")
    suspend fun getCategory(id: String): CategoryEntity?

    @Query("SELECT * FROM areas WHERE id = :id LIMIT 1")
    suspend fun getArea(id: String): AreaEntity?

    @Query("SELECT COUNT(*) FROM areas")
    suspend fun areaCount(): Int

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun categoryCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRelated(edges: List<RelatedEdgeEntity>)

    @Query(
        """
        SELECT v.* FROM related_edges e
        JOIN videos v ON v.vid = e.relatedVid
        WHERE e.vid = :vid
        ORDER BY e.weight DESC
        LIMIT :limit
        """
    )
    suspend fun getRelatedVideos(vid: String, limit: Int = 20): List<VideoEntity>
}

@Dao
interface PlaylistDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylists(playlists: List<PlaylistEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylistVideos(items: List<PlaylistVideoEntity>)

    @Query("DELETE FROM playlist_videos WHERE slug = :slug")
    suspend fun clearPlaylistVideos(slug: String)

    @Query("SELECT * FROM playlists ORDER BY CASE tier WHEN 'start' THEN 0 ELSE 1 END, title ASC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE slug = :slug LIMIT 1")
    suspend fun getPlaylist(slug: String): PlaylistEntity?

    @Query("SELECT * FROM playlist_videos WHERE slug = :slug ORDER BY position ASC")
    suspend fun getPlaylistVideoRefs(slug: String): List<PlaylistVideoEntity>
}

@Dao
interface LibraryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: LibraryStateEntity)

    @Query("SELECT * FROM library_state WHERE vid = :vid LIMIT 1")
    fun observeState(vid: String): Flow<LibraryStateEntity?>

    @Query("SELECT * FROM library_state WHERE vid = :vid LIMIT 1")
    suspend fun getState(vid: String): LibraryStateEntity?

    @Query("SELECT * FROM library_state")
    suspend fun getAllStates(): List<LibraryStateEntity>

    @Query("SELECT * FROM library_state")
    fun observeAllStates(): Flow<List<LibraryStateEntity>>

    @Query("SELECT v.* FROM videos v JOIN library_state l ON v.vid = l.vid WHERE l.liked = 1 ORDER BY l.lastWatchedAt DESC")
    fun observeLikedVideos(): Flow<List<VideoEntity>>

    @Query("SELECT v.* FROM videos v JOIN library_state l ON v.vid = l.vid WHERE l.watchLater = 1 ORDER BY l.watchLaterAt DESC")
    fun observeWatchLaterVideos(): Flow<List<VideoEntity>>

    @Query("SELECT v.* FROM videos v JOIN library_state l ON v.vid = l.vid WHERE l.lastWatchedAt > 0 ORDER BY l.lastWatchedAt DESC LIMIT 200")
    fun observeHistoryVideos(): Flow<List<VideoEntity>>

    @Query("SELECT vid FROM library_state WHERE liked = 1")
    suspend fun getLikedIds(): List<String>

    @Query("SELECT vid FROM library_state WHERE disliked = 1")
    suspend fun getDislikedIds(): List<String>

    @Query("SELECT vid FROM library_state WHERE watchLater = 1 ORDER BY watchLaterAt ASC")
    suspend fun getWatchLaterIds(): List<String>

    @Query("SELECT vid FROM library_state WHERE seen = 1 ORDER BY lastWatchedAt DESC LIMIT 200")
    suspend fun getSeenIds(): List<String>

    @Query("UPDATE library_state SET lastWatchedAt = 0, resumePositionMs = 0 WHERE lastWatchedAt > 0")
    suspend fun clearHistory()
}

@Dao
interface UserPlaylistDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun createPlaylist(playlist: UserPlaylistEntity): Long

    @Query("UPDATE user_playlists SET name = :name, description = :description WHERE id = :id")
    suspend fun updatePlaylist(id: Long, name: String, description: String)

    @Query("DELETE FROM user_playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("DELETE FROM user_playlist_items WHERE playlistId = :playlistId")
    suspend fun clearItems(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addItem(item: UserPlaylistItemEntity)

    @Query("DELETE FROM user_playlist_items WHERE playlistId = :playlistId AND vid = :vid")
    suspend fun removeItem(playlistId: Long, vid: String)

    @Query("SELECT * FROM user_playlists ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<UserPlaylistEntity>>

    @Query("SELECT * FROM user_playlists ORDER BY createdAt DESC")
    suspend fun getAll(): List<UserPlaylistEntity>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM user_playlist_items WHERE playlistId = :playlistId")
    suspend fun nextPosition(playlistId: Long): Int

    @Query(
        """
        SELECT v.* FROM user_playlist_items i
        JOIN videos v ON v.vid = i.vid
        WHERE i.playlistId = :playlistId
        ORDER BY i.position ASC
        """
    )
    fun observeVideos(playlistId: Long): Flow<List<VideoEntity>>

    @Query("SELECT * FROM user_playlist_items WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getItems(playlistId: Long): List<UserPlaylistItemEntity>

    @Query("SELECT playlistId FROM user_playlist_items WHERE vid = :vid")
    suspend fun playlistIdsContaining(vid: String): List<Long>
}

@Dao
interface DownloadDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: DownloadEntity)

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' ORDER BY completedAt DESC")
    fun observeCompleted(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE vid = :vid AND status = 'COMPLETED' ORDER BY completedAt DESC LIMIT 1")
    suspend fun getCompletedForVideo(vid: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE vid = :vid AND status = 'COMPLETED' ORDER BY completedAt DESC LIMIT 1")
    fun observeCompletedForVideo(vid: String): Flow<DownloadEntity?>

    @Query("UPDATE downloads SET downloadedBytes = :downloaded, totalBytes = :total, speedBytesPerSec = :speed, status = :status WHERE id = :id")
    suspend fun updateProgress(id: String, downloaded: Long, total: Long, speed: Long, status: String)

    @Query("UPDATE downloads SET status = :status, errorMessage = :error, speedBytesPerSec = 0 WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, error: String? = null)

    @Query("UPDATE downloads SET status = 'COMPLETED', localUri = :localUri, subtitleLocalUri = :subtitleUri, downloadedBytes = CASE WHEN totalBytes > 0 THEN totalBytes ELSE downloadedBytes END, totalBytes = CASE WHEN totalBytes > 0 THEN totalBytes ELSE downloadedBytes END, speedBytesPerSec = 0, completedAt = :completedAt, errorMessage = NULL, tempVideoPath = NULL, tempAudioPath = NULL WHERE id = :id")
    suspend fun markCompleted(id: String, localUri: String, subtitleUri: String?, completedAt: Long)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT COALESCE(SUM(totalBytes), 0) FROM downloads WHERE status = 'COMPLETED'")
    fun observeTotalDownloadedBytes(): Flow<Long>
}

@Dao
interface SponsorCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: SponsorCacheEntity)

    @Query("SELECT * FROM sponsor_cache WHERE vid = :vid LIMIT 1")
    suspend fun get(vid: String): SponsorCacheEntity?
}

@Dao
interface RydCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: RydCacheEntity)

    @Query("SELECT * FROM ryd_cache WHERE vid = :vid LIMIT 1")
    suspend fun get(vid: String): RydCacheEntity?
}

@Dao
interface DeArrowCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: DeArrowCacheEntity)

    @Query("SELECT * FROM dearrow_cache WHERE vid = :vid LIMIT 1")
    suspend fun get(vid: String): DeArrowCacheEntity?
}

@Dao
interface SyncMetaDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(meta: SyncMetaEntity)

    @Query("SELECT value FROM sync_meta WHERE `key` = :key LIMIT 1")
    suspend fun get(key: String): String?

    @Query("SELECT * FROM sync_meta")
    fun observeAll(): Flow<List<SyncMetaEntity>>
}

@Dao
interface RecentSearchDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(item: RecentSearchEntity)

    @Query("SELECT query FROM recent_searches ORDER BY searchedAt DESC LIMIT 12")
    fun observeRecent(): Flow<List<String>>

    @Query("SELECT * FROM recent_searches ORDER BY searchedAt DESC LIMIT 50")
    suspend fun getAll(): List<RecentSearchEntity>

    @Query("DELETE FROM recent_searches")
    suspend fun clear()
}

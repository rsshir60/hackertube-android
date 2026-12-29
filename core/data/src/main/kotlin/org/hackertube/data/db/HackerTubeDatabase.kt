package org.hackertube.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        VideoEntity::class,
        VideoFtsEntity::class,
        MentionEntity::class,
        AreaEntity::class,
        CategoryEntity::class,
        RelatedEdgeEntity::class,
        PlaylistEntity::class,
        PlaylistVideoEntity::class,
        LibraryStateEntity::class,
        UserPlaylistEntity::class,
        UserPlaylistItemEntity::class,
        DownloadEntity::class,
        SponsorCacheEntity::class,
        SyncMetaEntity::class,
        RecentSearchEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class HackerTubeDatabase : RoomDatabase() {
    abstract fun videoDao(): VideoDao
    abstract fun mentionDao(): MentionDao
    abstract fun taxonomyDao(): TaxonomyDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun libraryDao(): LibraryDao
    abstract fun userPlaylistDao(): UserPlaylistDao
    abstract fun downloadDao(): DownloadDao
    abstract fun sponsorCacheDao(): SponsorCacheDao
    abstract fun syncMetaDao(): SyncMetaDao
    abstract fun recentSearchDao(): RecentSearchDao

    companion object {
        const val DB_NAME = "hackertube.db"

        fun create(context: Context): HackerTubeDatabase =
            Room.databaseBuilder(context, HackerTubeDatabase::class.java, DB_NAME)
                .fallbackToDestructiveMigration(dropAllTables = false)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}

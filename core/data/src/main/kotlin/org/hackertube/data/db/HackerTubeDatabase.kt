package org.hackertube.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
        RydCacheEntity::class,
        DeArrowCacheEntity::class,
        SyncMetaEntity::class,
        RecentSearchEntity::class
    ],
    version = 2,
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
    abstract fun rydCacheDao(): RydCacheDao
    abstract fun deArrowCacheDao(): DeArrowCacheDao
    abstract fun syncMetaDao(): SyncMetaDao
    abstract fun recentSearchDao(): RecentSearchDao

    fun checkpointWal() {
        try {
            openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        } catch (_: Exception) {
            // Best-effort WAL checkpoint before export/backup.
        }
    }

    companion object {
        const val DB_NAME = "hackertube.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_state_liked` ON `library_state` (`liked`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_state_watchLater` ON `library_state` (`watchLater`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_state_lastWatchedAt` ON `library_state` (`lastWatchedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_state_seen` ON `library_state` (`seen`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_playlist_items_vid` ON `user_playlist_items` (`vid`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `ryd_cache` (`vid` TEXT NOT NULL, `infoJson` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`vid`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `dearrow_cache` (`vid` TEXT NOT NULL, `brandingJson` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`vid`))")
            }
        }

        fun create(context: Context): HackerTubeDatabase =
            Room.databaseBuilder(context, HackerTubeDatabase::class.java, DB_NAME)
                .addMigrations(MIGRATION_1_2)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}

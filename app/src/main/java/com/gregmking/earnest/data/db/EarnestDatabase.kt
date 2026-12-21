package com.gregmking.earnest.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Everything Earnest keeps about your shows: what you follow, their episodes, and what you've
 * played. Schemas are exported to app/schemas; each new version needs a migration from the last.
 */
@Database(
    entities = [
        ShowEntity::class, EpisodeEntity::class, ChapterEntity::class,
        TranscriptEntity::class, TranscriptLineEntity::class, AdMarkEntity::class,
        ListenSessionEntity::class,
    ],
    version = 10,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 7, to = 8)], // 2->3 ReadFeedsAfresh, 3->4 AddVideoAndChapterArtwork, 4->5 AddAutoChapters, 5->6 AddDownloadsSavedNotifications, 6->7 ShowPreferences, 8->9 AddListeningSessions, 9->10 AddFormerUrls
)
abstract class EarnestDatabase : RoomDatabase() {
    abstract fun shows(): ShowDao
    abstract fun episodes(): EpisodeDao
    abstract fun chapters(): ChapterDao
    abstract fun transcripts(): TranscriptDao
    abstract fun ads(): AdDao
    abstract fun stats(): StatsDao
}

/**
 * Version 2 began keeping episodes' transcript links, but a feed that hasn't changed answers "not
 * modified" and isn't read again, so episodes already here would never get theirs. Forgetting the
 * feeds' ETags has each one read in full once more. Chapters taken from show notes go too, since some
 * were saved with codes like "&#8211;" in their titles; they're read again when next needed. No tables change.
 */
internal val ReadFeedsAfresh = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE shows SET etag = NULL, lastModified = NULL")
        db.execSQL("DELETE FROM chapters WHERE source = '${ChapterEntity.CHAPTERS_NOTES}'")
    }
}

/**
 * Version 4 adds video stream links to episodes (from podcast:alternateEnclosure / video enclosures)
 * and keeps artwork-only chapters (toc = 0). Clearing feed validators re-reads followed feeds once
 * so existing shows pick up their video streams and episode artwork.
 */
internal val AddVideoAndChapterArtwork = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE episodes ADD COLUMN videoUrl TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE episodes ADD COLUMN videoType TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE chapters ADD COLUMN toc INTEGER NOT NULL DEFAULT 1")
        db.execSQL("UPDATE shows SET etag = NULL, lastModified = NULL")
        // Episodes with Podcasting 2.0 JSON chapters cached on v3 dropped toc = false artwork chapters; re-fetch once lazily.
        db.execSQL("DELETE FROM chapters WHERE episodeId IN (SELECT id FROM episodes WHERE chaptersUrl IS NOT NULL)")
    }
}

/**
 * Version 5 tracks whether Gemini Nano has attempted auto-generating chapters from an episode's
 * transcript, so chapter generation runs at most once per episode.
 */
internal val AddAutoChapters = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE transcripts ADD COLUMN chaptersChecked INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * Version 6 adds offline downloads, saved episodes, and per-show new-episode notification /
 * auto-download preferences.
 */
internal val AddDownloadsSavedNotifications = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE shows ADD COLUMN notifyNew INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE shows ADD COLUMN autoDownload INTEGER DEFAULT NULL")
        db.execSQL("ALTER TABLE shows ADD COLUMN autoDownloadPaused INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE episodes ADD COLUMN savedAt INTEGER DEFAULT NULL")
        db.execSQL("ALTER TABLE episodes ADD COLUMN downloadedAt INTEGER DEFAULT NULL")
        db.execSQL("ALTER TABLE episodes ADD COLUMN downloadBytes INTEGER DEFAULT NULL")
        db.execSQL("ALTER TABLE episodes ADD COLUMN autoDownloaded INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_episodes_savedAt` ON `episodes` (`savedAt`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_episodes_downloadedAt` ON `episodes` (`downloadedAt`)")
    }
}

internal val ShowPreferences = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE shows ADD COLUMN serial INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE shows ADD COLUMN speedOverride REAL")
        db.execSQL("ALTER TABLE shows ADD COLUMN introSeconds INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE shows ADD COLUMN outroSeconds INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE shows SET etag = NULL, lastModified = NULL")
    }
}

/** Version 9 adds timestamped listening sessions for Your listening stats and yearly recaps. */
internal val AddListeningSessions = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `listening_sessions` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `playedAt` INTEGER NOT NULL,
                `showId` INTEGER,
                `feedUrl` TEXT,
                `showTitle` TEXT NOT NULL,
                `episodeId` INTEGER,
                `episodeGuid` TEXT,
                `episodeTitle` TEXT,
                `msPlayed` INTEGER NOT NULL,
                `trimmedMs` INTEGER NOT NULL,
                `adsSkippedMs` INTEGER NOT NULL
            )""",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_listening_sessions_playedAt` ON `listening_sessions` (`playedAt`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_listening_sessions_showId` ON `listening_sessions` (`showId`)")
    }
}

/**
 * Version 10 remembers the addresses a show's feed has moved from. Clearing feed validators re-reads
 * followed feeds once, so episodes stored with a picture for their audio get the right address.
 */
internal val AddFormerUrls = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE shows ADD COLUMN formerUrls TEXT")
        db.execSQL("UPDATE shows SET etag = NULL, lastModified = NULL")
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): EarnestDatabase =
        Room.databaseBuilder(context, EarnestDatabase::class.java, "earnest.db")
            .addMigrations(
                ReadFeedsAfresh, AddVideoAndChapterArtwork, AddAutoChapters,
                AddDownloadsSavedNotifications, ShowPreferences, AddListeningSessions,
                AddFormerUrls,
            )
            .build()

    @Provides fun shows(db: EarnestDatabase) = db.shows()
    @Provides fun episodes(db: EarnestDatabase) = db.episodes()
    @Provides fun chapters(db: EarnestDatabase) = db.chapters()
    @Provides fun transcripts(db: EarnestDatabase) = db.transcripts()
    @Provides fun ads(db: EarnestDatabase) = db.ads()
    @Provides fun stats(db: EarnestDatabase) = db.stats()
}

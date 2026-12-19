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
    ],
    version = 4,
    autoMigrations = [AutoMigration(from = 1, to = 2)], // 2 -> 3 is ReadFeedsAfresh, 3 -> 4 is AddVideoAndChapterArtwork
)
abstract class EarnestDatabase : RoomDatabase() {
    abstract fun shows(): ShowDao
    abstract fun episodes(): EpisodeDao
    abstract fun chapters(): ChapterDao
    abstract fun transcripts(): TranscriptDao
    abstract fun ads(): AdDao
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

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): EarnestDatabase =
        Room.databaseBuilder(context, EarnestDatabase::class.java, "earnest.db")
            .addMigrations(ReadFeedsAfresh, AddVideoAndChapterArtwork)
            .build()

    @Provides fun shows(db: EarnestDatabase) = db.shows()
    @Provides fun episodes(db: EarnestDatabase) = db.episodes()
    @Provides fun chapters(db: EarnestDatabase) = db.chapters()
    @Provides fun transcripts(db: EarnestDatabase) = db.transcripts()
    @Provides fun ads(db: EarnestDatabase) = db.ads()
}

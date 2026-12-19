package com.gregmking.earnest.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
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
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class EarnestDatabase : RoomDatabase() {
    abstract fun shows(): ShowDao
    abstract fun episodes(): EpisodeDao
    abstract fun chapters(): ChapterDao
    abstract fun transcripts(): TranscriptDao
    abstract fun ads(): AdDao
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): EarnestDatabase =
        Room.databaseBuilder(context, EarnestDatabase::class.java, "earnest.db").build()

    @Provides fun shows(db: EarnestDatabase) = db.shows()
    @Provides fun episodes(db: EarnestDatabase) = db.episodes()
    @Provides fun chapters(db: EarnestDatabase) = db.chapters()
    @Provides fun transcripts(db: EarnestDatabase) = db.transcripts()
    @Provides fun ads(db: EarnestDatabase) = db.ads()
}

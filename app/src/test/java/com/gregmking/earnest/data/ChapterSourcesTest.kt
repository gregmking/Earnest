package com.gregmking.earnest.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.feed.FeedChapter
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ChapterSourcesTest {
    private lateinit var db: EarnestDatabase
    private lateinit var repository: PodcastRepository
    private var id = 0L

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EarnestDatabase::class.java)
            .allowMainThreadQueries().build()
        repository = PodcastRepository(db, OkHttpClient())
        val show = db.shows().insert(
            ShowEntity(
                feedUrl = "https://example.com/feed", title = "Field Notes", author = null, description = null, imageUrl = null, link = null,
                categories = "", followed = true, followedAt = 1, etag = null, lastModified = null, refreshedAt = 1,
            ),
        )
        id = db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = show, guid = "a", title = "The long way to the harbor", description = "0:00 Intro<br>5:00 News<br>20:00 Mail", publishedAt = 1, durationMs = 2_400_000,
                    audioUrl = "https://example.com/a.mp3", audioType = null, audioBytes = null, imageUrl = null, link = null,
                    season = null, number = null, type = null, chaptersUrl = null, positionMs = 900_000, lastPlayedAt = 5,
                ),
            ),
        ).single()
    }

    @After fun tearDown() = db.close()

    private suspend fun chapters() = repository.chapters(id).first()

    @Test fun `show notes give chapters, and the audio file's replace them`() = runBlocking {
        repository.loadChapters(repository.episode(id).first()!!)
        assertEquals(listOf("Intro", "News", "Mail"), chapters().map { it.title })
        assertTrue(chapters().all { it.source == ChapterEntity.CHAPTERS_NOTES })
        repository.offerAudioChapters(id, listOf(FeedChapter(0, "Start"), FeedChapter(60_000, "Middle")))
        assertEquals(listOf("Start", "Middle"), chapters().map { it.title })
    }

    @Test fun `the feed's chapters are never replaced`() = runBlocking {
        db.chapters().replace(id, listOf(ChapterEntity(id, 0, "Feed one", null, null), ChapterEntity(id, 10, "Feed two", null, null)))
        repository.loadChapters(repository.episode(id).first()!!)
        repository.offerAudioChapters(id, listOf(FeedChapter(0, "Start"), FeedChapter(60_000, "Middle")))
        assertEquals(listOf("Feed one", "Feed two"), chapters().map { it.title })
    }

    @Test fun `model chapters fill an empty episode and yield to notes or audio chapters`() = runBlocking {
        assertTrue(repository.offerModelChapters(id, listOf(FeedChapter(0, "Topic A"), FeedChapter(180_000, "Topic B"))))
        assertEquals(listOf("Topic A", "Topic B"), chapters().map { it.title })
        assertTrue(chapters().all { it.source == ChapterEntity.CHAPTERS_MODEL })

        // Notes chapters outrank model chapters and replace them.
        repository.loadChapters(repository.episode(id).first()!!)
        assertEquals(listOf("Intro", "News", "Mail"), chapters().map { it.title })
        assertTrue(chapters().all { it.source == ChapterEntity.CHAPTERS_NOTES })

        // Model chapters never replace notes chapters.
        assertFalse(repository.offerModelChapters(id, listOf(FeedChapter(0, "Ignored A"), FeedChapter(180_000, "Ignored B"))))
        assertEquals(listOf("Intro", "News", "Mail"), chapters().map { it.title })
    }
}

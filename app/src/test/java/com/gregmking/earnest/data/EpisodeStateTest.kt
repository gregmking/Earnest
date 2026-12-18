package com.gregmking.earnest.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.data.db.EarnestDatabase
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
class EpisodeStateTest {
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
                    showId = show, guid = "a", title = "The long way to the harbor", description = null, publishedAt = 1, durationMs = 2_400_000,
                    audioUrl = "https://example.com/a.mp3", audioType = null, audioBytes = null, imageUrl = null, link = null,
                    season = null, number = null, type = null, chaptersUrl = null, positionMs = 900_000, lastPlayedAt = 5,
                ),
            ),
        ).single()
    }

    @After fun tearDown() = db.close()

    private suspend fun now() = repository.episode(id).first()!!

    @Test fun `undoing Mark played brings back your place`() = runBlocking {
        val before = repository.setPlayed(id, true)!!
        assertTrue(now().played)
        assertEquals(0, now().positionMs)
        repository.restoreState(before)
        assertEquals(before, now())
        assertEquals(900_000, now().positionMs)
    }

    @Test fun `playing a played episode again puts it in progress`() = runBlocking {
        repository.finish(id)
        repository.startAgain(id, 0)
        repository.savePosition(id, 60_000)
        assertFalse(now().played)
        assertEquals(60_000, now().positionMs)
    }

    @Test fun `an episode marked played while it plays stays played`() = runBlocking {
        repository.setPlayed(id, true)
        repository.savePosition(id, 960_000)
        assertTrue(now().played)
        assertEquals(0, now().positionMs)
    }
}

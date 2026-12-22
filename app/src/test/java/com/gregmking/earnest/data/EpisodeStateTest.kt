package com.gregmking.earnest.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.core.ui.authorIfNotTitle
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

    @Test fun `the player's length replaces the feed's`() = runBlocking {
        repository.setDuration(id, 2_640_000)
        assertEquals(2_640_000L, now().durationMs)
    }

    @Test fun `Shows counts only the new episodes New lists`() = runBlocking {
        val old = now()
        val recent = old.copy(id = 0, guid = "b", publishedAt = System.currentTimeMillis(), isNew = true)
        db.episodes().insert(listOf(recent, old.copy(id = 0, guid = "c", isNew = true)))
        assertEquals(1, repository.newEpisodes().first().size)
        assertEquals(1, repository.followedShows().first().single().newCount)
    }

    @Test fun `an author who is only the title again isn't repeated`() {
        assertEquals(null, authorIfNotTitle("The MacRumors Show ", "The MacRumors show"))
        assertEquals("The New York Times", authorIfNotTitle("The New York Times", "Hard Fork"))
    }

    @Test fun `clearing History still lets a played download be removed`() = runBlocking {
        db.episodes().setDownloaded(id, 1_000L, 10L, false)
        repository.finish(id)
        val clearedAt = System.currentTimeMillis() + 1
        assertEquals(emptyList<Long>(), repository.history(clearedAt).first().map { it.episode.id })
        assertEquals(listOf(id), db.episodes().playedAutoRemovableDownloads().first().map { it.id })
    }

    @Test fun `History leaves out an episode put back to unplayed`() = runBlocking {
        assertEquals(listOf(id), repository.history(0L).first().map { it.episode.id })
        repository.setPlayed(id, true)
        assertEquals(listOf(id), repository.history(0L).first().map { it.episode.id })
        repository.setPlayed(id, false)
        assertEquals(emptyList<Long>(), repository.history(0L).first().map { it.episode.id })
    }

    @Test fun `an episode left paused doesn't come back into a cleared History`() = runBlocking {
        val clearedAt = System.currentTimeMillis()
        assertEquals(emptyList<Long>(), repository.history(clearedAt).first().map { it.episode.id })
        // Switching to another episode saves the paused one's place, which can be a little off the last save.
        repository.keepPosition(id, 900_040)
        assertEquals(900_040, now().positionMs)
        assertEquals(emptyList<Long>(), repository.history(clearedAt).first().map { it.episode.id })
        // Listening again brings it back.
        Thread.sleep(2)
        repository.savePosition(id, 900_040)
        assertEquals(listOf(id), repository.history(clearedAt).first().map { it.episode.id })
    }
}

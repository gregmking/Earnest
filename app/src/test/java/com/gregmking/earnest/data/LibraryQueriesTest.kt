package com.gregmking.earnest.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The queries that run again on every change to episodes give the same answers, just cheaper. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LibraryQueriesTest {
    private lateinit var db: EarnestDatabase

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), EarnestDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After fun tearDown() = db.close()

    @Test fun `followed shows count their new, started and all episodes, and know the newest`() = runBlocking {
        val busy = show("https://example.com/busy.xml", followed = true)
        val empty = show("https://example.com/empty.xml", followed = true)
        show("https://example.com/unfollowed.xml", followed = false)
        episode(busy, "new", publishedAt = 5_000, isNew = true)
        episode(busy, "new-played", publishedAt = 6_000, isNew = true, played = true)
        episode(busy, "new-old", publishedAt = 500, isNew = true)
        episode(busy, "started", publishedAt = 4_000, positionMs = 30_000)
        episode(busy, "started-played", publishedAt = 3_000, positionMs = 30_000, played = true)

        val shows = db.shows().followed(since = 1_000).first().associateBy { it.show.id }

        assertEquals(setOf(busy, empty), shows.keys)
        with(shows.getValue(busy)) {
            assertEquals(1, newCount)
            assertEquals(1, inProgressCount)
            assertEquals(5, episodeCount)
            assertEquals(6_000L, latestAt)
        }
        with(shows.getValue(empty)) {
            assertEquals(0, newCount)
            assertEquals(0, inProgressCount)
            assertEquals(0, episodeCount)
            assertNull(latestAt)
        }
    }

    @Test fun `a show's page lists its episodes as before, without their notes`() = runBlocking {
        val id = show("https://example.com/feed.xml", followed = true)
        episode(id, "a", publishedAt = 1_000, description = "<p>Notes</p>")
        episode(id, "b", publishedAt = 2_000, description = "<p>More notes</p>", positionMs = 10_000)

        val full = db.episodes().forShow(id).first()
        val listed = db.episodes().forShowList(id).first()

        assertEquals(full.map { it.copy(description = null) }, listed)
    }

    private suspend fun show(url: String, followed: Boolean): Long = db.shows().insert(
        ShowEntity(
            feedUrl = url, title = url, author = null, description = null, imageUrl = null, link = null,
            categories = "", followed = followed, followedAt = if (followed) 1L else null,
            etag = null, lastModified = null, refreshedAt = 1L,
        ),
    )

    private suspend fun episode(
        showId: Long,
        guid: String,
        publishedAt: Long,
        isNew: Boolean = false,
        played: Boolean = false,
        positionMs: Long = 0,
        description: String? = null,
    ): Long = db.episodes().insert(
        listOf(
            EpisodeEntity(
                showId = showId, guid = guid, title = guid, description = description, publishedAt = publishedAt,
                durationMs = 600_000L, audioUrl = "https://example.com/$guid.mp3", audioType = "audio/mpeg",
                audioBytes = null, imageUrl = null, link = null, season = null, number = null, type = null,
                chaptersUrl = null, isNew = isNew, played = played, positionMs = positionMs,
            ),
        ),
    ).first()
}

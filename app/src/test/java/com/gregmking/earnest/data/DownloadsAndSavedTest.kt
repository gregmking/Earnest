package com.gregmking.earnest.data

import android.app.Application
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class DownloadsAndSavedTest {

    private lateinit var db: EarnestDatabase
    private lateinit var repo: PodcastRepository

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), EarnestDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = PodcastRepository(db, OkHttpClient())
    }

    @After fun teardown() {
        db.close()
    }

    @Test fun `work records only appear for existing episodes still needing audio`() = runBlocking {
        val show = insertShow(followed = true)
        val episode = insertEpisode(show, "pending", "On the pier")
        val eligible = db.episodes().pendingDownloads(listOf(episode, episode + 1))
        assertEquals(listOf(episode), eligible.first())
        db.episodes().setDownloaded(episode, 100L, 256L, false)
        assertTrue(eligible.first().isEmpty())
    }

    @Test fun `saving and unsaving episodes updates saved list and count`() = runBlocking {
        val showId = insertShow(followed = true)
        val ep1 = insertEpisode(showId, "g1", "First")
        val ep2 = insertEpisode(showId, "g2", "Second")

        assertEquals(0, repo.savedCount().first())

        val before1 = repo.setSaved(ep1, true)!!
        assertNull(before1.savedAt)
        Thread.sleep(5)
        repo.setSaved(ep2, true)

        assertEquals(2, repo.savedCount().first())
        val saved = repo.savedEpisodes().first()
        assertEquals(listOf(ep2, ep1), saved.map { it.episode.id })

        val beforeUnsave = repo.setSaved(ep2, false)!!
        assertNotNull(beforeUnsave.savedAt)
        assertEquals(1, repo.savedCount().first())

        // Undo restores exact savedAt timestamp
        repo.restoreSaved(ep2, beforeUnsave.savedAt)
        assertEquals(2, repo.savedCount().first())
    }

    @Test fun `deleteUnused preserves unfollowed shows with saved or downloaded episodes`() = runBlocking {
        val showSaved = insertShow(followed = false, url = "https://example.com/saved.xml", refreshedAt = 100L)
        val showDownloaded = insertShow(followed = false, url = "https://example.com/dl.xml", refreshedAt = 100L)
        val showPlain = insertShow(followed = false, url = "https://example.com/plain.xml", refreshedAt = 100L)

        val epSaved = insertEpisode(showSaved, "s1", "Saved")
        val epDownloaded = insertEpisode(showDownloaded, "d1", "Downloaded")
        insertEpisode(showPlain, "p1", "Plain")

        repo.setSaved(epSaved, true)
        db.episodes().setDownloaded(epDownloaded, downloadedAt = 2000L, downloadBytes = 12345L, autoDownloaded = false)

        db.shows().deleteUnused(before = 5000L)

        assertNotNull(db.shows().showNow(showSaved))
        assertNotNull(db.shows().showNow(showDownloaded))
        assertNull(db.shows().showNow(showPlain))
    }

    @Test fun `playing an episode resumes auto-download for a paused show`() = runBlocking {
        val showId = insertShow(followed = true)
        val epId = insertEpisode(showId, "g1", "Episode 1")
        db.shows().setAutoDownloadPaused(showId, true)
        assertTrue(db.shows().showNow(showId)!!.autoDownloadPaused)

        repo.savePosition(epId, 15_000L)
        assertFalse(db.shows().showNow(showId)!!.autoDownloadPaused)
    }

    @Test fun `unfollowing turns off a show's notifications and auto-download choice`() = runBlocking {
        val showId = insertShow(followed = true)
        db.shows().setNotifyNew(showId, true)
        db.shows().setAutoDownload(showId, true)
        db.shows().setAutoDownloadPaused(showId, true)

        repo.unfollow(showId)
        val show = db.shows().showNow(showId)!!
        assertFalse(show.followed)
        assertFalse(show.notifyNew)
        assertNull(show.autoDownload)
        assertFalse(show.autoDownloadPaused)
    }

    @Test fun `playedAutoRemovableDownloads excludes saved episodes`() = runBlocking {
        val showId = insertShow(followed = true)
        val epNormal = insertEpisode(showId, "g1", "Normal")
        val epSaved = insertEpisode(showId, "g2", "Saved")

        db.episodes().setDownloaded(epNormal, 1000L, 5000L, autoDownloaded = true)
        db.episodes().setDownloaded(epSaved, 1000L, 5000L, autoDownloaded = false)
        repo.setSaved(epSaved, true)

        repo.finish(epNormal)
        repo.finish(epSaved)

        val removable = db.episodes().playedAutoRemovableDownloads().first()
        assertEquals(listOf(epNormal), removable.map { it.id })
    }

    @Test fun `a played episode downloaded again is kept until it's played again`() = runBlocking {
        val showId = insertShow(followed = true)
        val epId = insertEpisode(showId, "g1", "Replay")
        repo.finish(epId)
        db.episodes().setDownloaded(epId, System.currentTimeMillis() + 1_000, 5000L, autoDownloaded = false)

        assertTrue(db.episodes().playedAutoRemovableDownloads().first().isEmpty())
    }

    @Test fun `transcript copies are kept for audio another episode has downloaded`() = runBlocking {
        val showA = insertShow(followed = true, url = "https://example.com/a.xml")
        val showB = insertShow(followed = true, url = "https://example.com/b.xml")
        val played = insertEpisode(showA, "same", "Played")
        val downloaded = insertEpisode(showB, "same", "Downloaded")
        val other = insertEpisode(showA, "other", "Other")
        repo.finish(played)
        repo.finish(other)
        db.episodes().setDownloaded(downloaded, 1000L, 5000L, autoDownloaded = false)

        assertEquals(listOf("https://example.com/other.mp3"), db.episodes().playedTransientAudioUrls().first())
    }

    private suspend fun insertShow(
        followed: Boolean,
        url: String = "https://example.com/feed.xml",
        refreshedAt: Long = 10_000L,
    ): Long = db.shows().insert(
        ShowEntity(
            feedUrl = url,
            title = "Test Show",
            author = "Host",
            description = null,
            imageUrl = null,
            link = null,
            categories = "",
            followed = followed,
            followedAt = if (followed) 1000L else null,
            etag = null,
            lastModified = null,
            refreshedAt = refreshedAt,
        ),
    )

    private suspend fun insertEpisode(showId: Long, guid: String, title: String): Long =
        db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = showId,
                    guid = guid,
                    title = title,
                    description = null,
                    publishedAt = 10_000L,
                    durationMs = 600_000L,
                    audioUrl = "https://example.com/$guid.mp3",
                    audioType = "audio/mpeg",
                    audioBytes = null,
                    imageUrl = null,
                    link = null,
                    season = null,
                    number = null,
                    type = null,
                    chaptersUrl = null,
                ),
            ),
        ).first()
}

package com.gregmking.earnest.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.ReadFeedsAfresh
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** A show read again and again as its feed changes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class RefreshTest {
    private lateinit var db: EarnestDatabase
    private lateinit var repository: PodcastRepository

    /** What the feed holds now: guid to title, newest first. Null: the host is down. */
    private var feed: List<Pair<String, String>>? = listOf("b" to "Second", "a" to "First")

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EarnestDatabase::class.java).allowMainThreadQueries().build()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("")
                .code(if (feed == null) 503 else 200).body(feed?.let(::rss).orEmpty().toResponseBody("application/rss+xml".toMediaType())).build()
        }.build()
        repository = PodcastRepository(db, client)
    }

    @After fun tearDown() = db.close()

    private fun rss(items: List<Pair<String, String>>): String {
        val now = ZonedDateTime.now(ZoneOffset.UTC)
        return """<?xml version="1.0"?><rss version="2.0"><channel><title>Field Notes</title>""" +
            items.mapIndexed { i, (guid, title) ->
                "<item><title>$title</title><guid>$guid</guid><pubDate>${DateTimeFormatter.RFC_1123_DATE_TIME.format(now.minusHours(i + 1L))}</pubDate>" +
                    """<enclosure url="https://example.com/$guid.mp3" type="audio/mpeg" length="1"/></item>"""
            }.joinToString("") + "</channel></rss>"
    }

    @Test fun `updating the app reads every feed afresh, for what it newly keeps`() = runBlocking {
        val show = follow()
        db.shows().update(db.shows().showNow(show)!!.copy(etag = "\"abc\"", lastModified = "yesterday"))
        val episode = repository.episodes(show).first().first().id
        db.chapters().replace(episode, listOf(ChapterEntity(episode, 0, "&#8211; Intro", null, null, ChapterEntity.CHAPTERS_NOTES)))
        ReadFeedsAfresh.migrate(db.openHelper.writableDatabase)
        val after = db.shows().showNow(show)!!
        assertEquals(null, after.etag)
        assertEquals(null, after.lastModified)
        assertEquals(0, db.chapters().count(episode))
    }

    @Test fun `archive updates preserve show preferences and marking older leaves the selected episode alone`() = runBlocking {
        val id = follow()
        assertEquals(2, db.episodes().withShowNow((1L..1200L).toList()).size)
        repository.setSpeed(id, 1.25f)
        repository.setSkip(id, true, 30)
        repository.setSkip(id, false, 45)
        repository.refresh(id)
        val show = db.shows().showNow(id)!!
        assertEquals(1.25f, show.speedOverride)
        assertEquals(30, show.introSeconds)
        assertEquals(45, show.outroSeconds)
        val (newest, oldest) = repository.episodes(id).first()
        db.shows().update(show.copy(serial = true))
        assertEquals(listOf(oldest.id, newest.id), repository.playQueue(oldest.id, true).map { it.episode.id })
        assertEquals(setOf(oldest.id), repository.markBefore(id, newest.publishedAt))
        assertEquals(emptySet<Long>(), repository.markBefore(id, newest.publishedAt))
        assertEquals(listOf(false, true), repository.episodes(id).first().map { it.played })
        repository.markBefore(id, Long.MAX_VALUE)
        // New's All filter retains played entries. Unplayed and Play all must both be empty.
        assertEquals(listOf(true), repository.newEpisodes().first().map { it.episode.played })
        assertEquals(emptyList<Long>(), repository.newQueue().map { it.episode.id })
    }

    @Test fun `signed links can rotate without losing the download or the latest stream URL`() = runBlocking {
        val show = follow()
        val ep = repository.episodes(show).first().first()
        val original = ep.audioUrl + "?token=original"
        db.episodes().update(listOf(ep.copy(audioUrl = original, downloadedAt = 100, downloadBytes = 2048)))
        repeat(2) { repository.refresh(show) }
        val downloaded = repository.episodeNow(ep.id)!!
        assertEquals(original, downloaded.playbackUrl)
        assertEquals(ep.audioUrl, downloaded.audioUrl)
        db.episodes().setDownloaded(ep.id, null, null, false)
        assertEquals(ep.audioUrl, repository.episodeNow(ep.id)!!.playbackUrl)
    }

    private suspend fun follow(): Long = repository.follow("https://example.com/feed")

    private suspend fun titles(show: Long) = repository.episodes(show).first().map { it.title }

    @Test fun `New has the newest episode when you follow and what arrives later, not the back catalogue`() = runBlocking {
        val show = follow()
        assertEquals(listOf("Second", "First"), titles(show))
        feed = listOf("c" to "Third") + feed!!
        assertEquals(1, repository.refreshAll().newEpisodes)
        assertEquals(listOf("Third", "Second"), repository.newEpisodes().first().map { it.episode.title })
    }

    @Test fun `what you've heard survives a refresh, and a changed title`() = runBlocking {
        val show = follow()
        val (second, first) = repository.episodes(show).first()
        repository.savePosition(second.id, 90_000)
        repository.setDuration(second.id, 1_234_000)
        repository.finish(first.id)
        feed = listOf("b" to "Second, corrected")
        repository.refreshAll()
        val now = repository.episodes(show).first()
        assertEquals(listOf("Second, corrected", "First"), now.map { it.title })
        assertEquals(second.id to 90_000L, now[0].id to now[0].positionMs)
        assertEquals(1_234_000L, now[0].durationMs)
        assertTrue(now[1].played)
    }

    @Test fun `a host that's down leaves everything as it was`() = runBlocking {
        val show = follow()
        feed = null
        assertTrue(repository.refreshAll().allFailed)
        assertEquals(listOf("Second", "First"), titles(show))
    }
}

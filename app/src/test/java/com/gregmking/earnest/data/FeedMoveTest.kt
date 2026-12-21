package com.gregmking.earnest.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.data.db.EarnestDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Shows that change address or host. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class FeedMoveTest {
    private data class Item(val guid: String, val title: String, val hoursAgo: Long, val audio: String = "https://example.com/$guid.mp3")

    private val old = "https://old.example.com/feed"
    private val new = "https://new.example.com/feed"
    private val now = ZonedDateTime.now(ZoneOffset.UTC)

    /** What each address answers with; any other is 404. */
    private val feeds = mutableMapOf<String, String>()
    private lateinit var db: EarnestDatabase
    private lateinit var repository: PodcastRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EarnestDatabase::class.java).allowMainThreadQueries().build()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val body = feeds[chain.request().url.toString()]
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("").header("ETag", "\"1\"")
                .code(if (body == null) 404 else 200).body(body.orEmpty().toResponseBody("application/rss+xml".toMediaType())).build()
        }.build()
        repository = PodcastRepository(db, client)
    }

    @After fun tearDown() = db.close()

    private fun rss(vararg items: Item, movedTo: String? = null) =
        """<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel><title>Show</title>""" +
            movedTo?.let { "<itunes:new-feed-url>$it</itunes:new-feed-url>" }.orEmpty() +
            items.joinToString("") {
                "<item><title>${it.title}</title><guid>${it.guid}</guid>" +
                    "<pubDate>${DateTimeFormatter.RFC_1123_DATE_TIME.format(now.minusHours(it.hoursAgo))}</pubDate>" +
                    """<enclosure url="${it.audio}" type="audio/mpeg"/></item>"""
            } + "</channel></rss>"

    private suspend fun episodes(show: Long) = repository.episodes(show).first()

    @Test fun `a show that moved is still the one you follow, by either address`() = runBlocking {
        feeds[old] = rss(Item("a", "A", 1), movedTo = new)
        feeds[new] = rss(Item("a", "A", 1))
        val id = repository.follow(old)
        repository.refresh(id)
        assertEquals(new, db.shows().showNow(id)!!.feedUrl)
        assertEquals(setOf(old, new), repository.followedFeedUrls().first())
        assertEquals(id, repository.follow(old))
        assertEquals(1, db.shows().followedNow().size)
    }

    @Test fun `an old address leads to the show you already follow at its new one`() = runBlocking {
        feeds[old] = rss(Item("a", "A", 1), movedTo = new)
        feeds[new] = rss(Item("a", "A", 1))
        val id = repository.follow(new)
        assertFalse(old in repository.followedFeedUrls().first())
        assertEquals(id, repository.follow(old))
        assertTrue(old in repository.followedFeedUrls().first())
        assertEquals(1, db.shows().count())
    }

    @Test fun `a new address that doesn't work is left for later`() = runBlocking {
        feeds[old] = rss(Item("a", "A", 1), movedTo = new)
        val id = repository.follow(old)
        repository.refresh(id)
        assertEquals(old, db.shows().showNow(id)!!.feedUrl)
        // Nothing to say the feed is unchanged, so it's read again and the move with it.
        assertNull(db.shows().showNow(id)!!.etag)
        // An empty feed isn't the show either.
        feeds[new] = rss()
        repository.refresh(id)
        assertEquals(old, db.shows().showNow(id)!!.feedUrl)
        feeds[new] = rss(Item("b", "B", 0), Item("a", "A", 1))
        assertEquals(1, repository.refresh(id))
        assertEquals(new, db.shows().showNow(id)!!.feedUrl)
        assertEquals("\"1\"", db.shows().showNow(id)!!.etag)
    }

    @Test fun `two addresses that each name the other don't send a show back and forth`() = runBlocking {
        feeds[old] = rss(Item("a", "A", 1), movedTo = new)
        feeds[new] = rss(Item("a", "A", 1), movedTo = old)
        val id = repository.follow(old)
        repeat(3) { repository.refresh(id) }
        assertEquals(new, db.shows().showNow(id)!!.feedUrl)
    }

    @Test fun `episodes whose ids change keep what you've heard`() = runBlocking {
        feeds[old] = rss(Item("b", "Second", 1), Item("a", "First", 2))
        val id = repository.follow(old)
        val (second, first) = episodes(id)
        repository.finish(first.id)
        repository.savePosition(second.id, 60_000L)
        feeds[old] = rss(
            Item("host2/c", "Third", 0),
            // Renamed too, but it's the same file.
            Item("host2/b", "Second, corrected", 1, audio = second.audioUrl + "?from=host2"),
            Item("host2/a", "First", 2, audio = "https://host2.example.com/1.mp3"),
        )
        assertEquals(1, repository.refresh(id))
        val after = episodes(id)
        assertEquals(listOf("host2/c", "host2/b", "host2/a"), after.map { it.guid })
        assertEquals(listOf(second.id, first.id), after.drop(1).map { it.id })
        assertEquals(60_000L, after[1].positionMs)
        assertTrue(after[2].played)
    }

    @Test fun `a bulletin that reuses its title and file is a new episode each time`() = runBlocking {
        val file = "https://example.com/latest.mp3"
        feeds[old] = rss(Item("mon", "Headlines", 24, file))
        val id = repository.follow(old)
        val monday = episodes(id).single()
        repository.finish(monday.id)
        feeds[old] = rss(Item("tue", "Headlines", 0, file))
        assertEquals(1, repository.refresh(id))
        val tuesday = episodes(id).first()
        assertNotEquals(monday.id, tuesday.id)
        assertFalse(tuesday.played)
    }
}

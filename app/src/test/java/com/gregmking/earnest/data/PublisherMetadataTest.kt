package com.gregmking.earnest.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.data.db.TranscriptEntity
import com.gregmking.earnest.data.transcript.FetchOutcome
import com.gregmking.earnest.data.transcript.TranscriptRepository
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A publisher's optional metadata must not exhaust memory or overwrite stored metadata. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PublisherMetadataTest {
    private lateinit var db: EarnestDatabase
    private lateinit var server: HttpServer
    private lateinit var podcasts: PodcastRepository
    private lateinit var transcripts: TranscriptRepository
    private lateinit var episode: EpisodeEntity
    private val replies = ConcurrentHashMap<String, Reply>()

    private data class Reply(val bytes: ByteArray, val type: String, val chunked: Boolean, val gzip: Boolean)

    @Before fun setUp() = runBlocking {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/", ::answer)
            start()
        }
        val url = "http://127.0.0.1:${server.address.port}"
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EarnestDatabase::class.java)
            .allowMainThreadQueries().build()
        val client = OkHttpClient()
        podcasts = PodcastRepository(db, client)
        transcripts = TranscriptRepository(db.transcripts(), client)
        val show = db.shows().insert(
            ShowEntity(
                feedUrl = "$url/feed", title = "Show", author = null, description = null, imageUrl = null, link = null,
                categories = "", followed = true, followedAt = 1, etag = null, lastModified = null, refreshedAt = 1,
            ),
        )
        val id = db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = show, guid = "episode", title = "Episode", description = "0:00 Intro<br>5:00 News<br>8:00 Mail", publishedAt = 1,
                    durationMs = 600_000, audioUrl = "$url/audio", audioType = null, audioBytes = null, imageUrl = null, link = null,
                    season = null, number = null, type = null, chaptersUrl = "$url/chapters",
                    transcriptUrl = "$url/transcript", transcriptType = "text/vtt",
                ),
            ),
        ).single()
        episode = db.episodes().episodeNow(id)!!
    }

    @After fun tearDown() {
        server.stop(0)
        db.close()
    }

    private fun answer(exchange: HttpExchange) {
        try {
            val reply = replies.getValue(exchange.requestURI.path)
            exchange.responseHeaders.add("Content-Type", reply.type)
            if (reply.gzip) exchange.responseHeaders.add("Content-Encoding", "gzip")
            exchange.sendResponseHeaders(200, if (reply.chunked) 0L else reply.bytes.size.toLong())
            exchange.responseBody.use { it.write(reply.bytes) }
        } catch (_: IOException) {
            // The client stops reading when the size limit is reached.
        } finally {
            exchange.close()
        }
    }

    private fun respond(path: String, text: String, type: String, chunked: Boolean = false, gzip: Boolean = false) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val payload = if (gzip) ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write(bytes) }
        }.toByteArray() else bytes
        replies[path] = Reply(payload, type, chunked, gzip)
    }

    private val vtt = "WEBVTT\n\n00:00:00.000 --> 00:00:05.000\nHello listeners.\n"
    private val chapterJson = """{"chapters":[{"startTime":0,"title":"Publisher intro"}]}"""

    @Test fun `ordinary compressed transcripts and chunked chapters are stored`() = runBlocking {
        respond("/transcript", vtt, "text/vtt", gzip = true)
        respond("/chapters", chapterJson, "application/json", chunked = true)
        assertEquals(FetchOutcome.Saved, transcripts.ensureShowTranscript(episode))
        assertEquals(listOf("Hello listeners."), db.transcripts().linesNow(episode.id).map { it.text })
        podcasts.loadChapters(episode)
        assertEquals(listOf("Publisher intro"), podcasts.chapters(episode.id).first().map { it.title })
    }

    @Test fun `oversized fixed-length transcript isn't stored`() = runBlocking {
        respond("/transcript", vtt + " ".repeat(4 * 1024 * 1024), "text/vtt")
        assertEquals(FetchOutcome.Failed, transcripts.ensureShowTranscript(episode))
        assertNull(db.transcripts().transcriptNow(episode.id))
        assertTrue(db.transcripts().linesNow(episode.id).isEmpty())
    }

    @Test fun `oversized chunked transcript cannot overwrite an existing transcript`() = runBlocking {
        respond("/transcript", vtt, "text/vtt")
        assertEquals(FetchOutcome.Saved, transcripts.ensureShowTranscript(episode))
        val before = db.transcripts().linesNow(episode.id)
        val replacement = vtt.replace("Hello listeners.", "New text")
        respond("/transcript", replacement + " ".repeat(4 * 1024 * 1024), "text/vtt", chunked = true)
        assertEquals(FetchOutcome.Failed, transcripts.fetchShowTranscript(episode))
        assertEquals(before, db.transcripts().linesNow(episode.id))
        assertEquals(TranscriptEntity.SOURCE_SHOW, db.transcripts().transcriptNow(episode.id)?.source)
    }

    @Test fun `chapters larger than the decoded limit fall back to show notes`() = runBlocking {
        respond("/chapters", chapterJson + " ".repeat(1024 * 1024), "application/json", gzip = true)
        podcasts.loadChapters(episode)
        val chapters = podcasts.chapters(episode.id).first()
        assertEquals(listOf("Intro", "News", "Mail"), chapters.map { it.title })
        assertTrue(chapters.all { it.source == ChapterEntity.CHAPTERS_NOTES })
    }
}

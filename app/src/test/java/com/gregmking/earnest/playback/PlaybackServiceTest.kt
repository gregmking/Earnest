package com.gregmking.earnest.playback

import android.content.Context
import android.os.Bundle
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.ListenableFuture
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.settings.SettingsRepository
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Duration
import javax.inject.Inject

/** The playback service as it runs, with its own player, database and settings. Streams never load: nothing answers at their address. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HiltTestApplication::class)
class PlaybackServiceTest {
    @get:Rule val hilt = HiltAndroidRule(this)
    @Inject lateinit var db: EarnestDatabase
    @Inject lateinit var repository: PodcastRepository
    @Inject lateinit var settings: SettingsRepository

    private lateinit var service: ServiceController<PlaybackService>
    private lateinit var browser: MediaBrowser
    private lateinit var ids: List<Long>
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Before fun setUp() {
        hilt.inject()
        runBlocking {
            val now = System.currentTimeMillis()
            suspend fun show(title: String) = db.shows().insert(
                ShowEntity(
                    feedUrl = "http://127.0.0.1:1/$title", title = title, author = null, description = null, imageUrl = null, link = null,
                    categories = "", followed = true, followedAt = 1, etag = null, lastModified = null, refreshedAt = now,
                ),
            )
            val notes = show("The Field Notes")
            val trail = show("Paper Trail")
            fun episode(show: Long, title: String, age: Long, position: Long = 0) = EpisodeEntity(
                showId = show, guid = title, title = title, description = null, publishedAt = now - age * 3_600_000, durationMs = 2_400_000,
                audioUrl = "http://127.0.0.1:1/$age.mp3", audioType = null, audioBytes = null, imageUrl = null, link = null,
                season = null, number = null, type = null, chaptersUrl = null, isNew = true, positionMs = position, lastPlayedAt = position.takeIf { it > 0 },
            )
            ids = db.episodes().insert(
                listOf(
                    episode(notes, "The long way to the harbor", 1),
                    episode(trail, "Letters never sent", 2, position = 600_000),
                    episode(notes, "A natural history of the tide clock", 3),
                ),
            )
        }
        start()
    }

    @After fun tearDown() { stop(); db.close() }

    private fun start() {
        service = Robolectric.buildService(PlaybackService::class.java).create()
        val session = service.get().onGetSession(androidx.media3.session.MediaSession.ControllerInfo.createTestOnlyControllerInfo(context.packageName, 0, 0, 0, 0, true, Bundle.EMPTY, true))!!
        browser = MediaBrowser.Builder(context, session.token).buildAsync().await()
    }

    private fun stop() {
        browser.release()
        service.destroy()
        idle()
    }

    private fun idle() { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)); Thread.sleep(5) }

    private fun until(what: String, check: () -> Boolean) {
        repeat(600) { if (check()) return; idle() }
        error("Never happened: $what")
    }

    private fun <T> ListenableFuture<T>.await(): T { until("an answer") { isDone }; return get() }

    private fun send(name: String, args: Bundle = Bundle.EMPTY) = browser.sendCustomCommand(SessionCommand(name, Bundle.EMPTY), args).await()

    private fun queue(player: Player = browser) = List(player.mediaItemCount) { player.getMediaItemAt(it).episodeId }

    @Test fun `quick extensions preserve the existing deadline`() {
        send(Commands.SET_SLEEP_TIMER, SleepArgs.bundle(15))
        until("timer") { SleepTimer.from(browser.sessionExtras).on }
        val end = SleepTimer.from(browser.sessionExtras).endsAt
        send(Commands.SET_SLEEP_TIMER, SleepArgs.bundle(SleepArgs.EXTEND_FIVE))
        send(Commands.SET_SLEEP_TIMER, SleepArgs.bundle(SleepArgs.EXTEND_FIFTEEN))
        until("extended timer") { SleepTimer.from(browser.sessionExtras).endsAt == end + 20 * 60_000L }
        send(Commands.SET_SLEEP_TIMER, SleepArgs.bundle(SleepArgs.OFF))
        until("cancelled timer") { !SleepTimer.from(browser.sessionExtras).on }
    }

    @Test fun `intro and speed overrides respect explicit seek and global speed`() {
        runBlocking {
            val show = repository.episodeNow(ids.first())!!.showId
            repository.setSpeed(show, 1.5f)
            repository.setSkip(show, true, 30)
        }
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids.first(), null))
        until("show speed") { browser.playbackParameters.speed == 1.5f }
        assertEquals(30000L, browser.currentPosition)
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids.first(), 0L))
        until("explicit start") { browser.currentPosition == 0L }
        assertEquals(1f, runBlocking { settings.speed.first() })
    }

    @Test fun `an episode plays from where you left it, with New after it`() {
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[1], null))
        until("the queue") { queue() == listOf(ids[1], ids[2]) }
        assertEquals(600_000, browser.currentPosition)
        assertTrue(browser.playWhenReady)
    }

    @Test fun `a restart brings back the queue, paused where you stopped`() {
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[1], null))
        until("the queue saved") { runBlocking { settings.queue.first() == listOf(ids[1], ids[2]) && settings.lastEpisodeId.first() == ids[1] } }
        stop()
        start()
        send(Commands.RESTORE)
        until("the queue") { queue() == listOf(ids[1], ids[2]) }
        assertEquals(600_000, browser.currentPosition)
        assertFalse(browser.playWhenReady)
        var transitions = 0
        browser.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { transitions++ }
        })
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[1], null))
        until("resumed") { browser.playWhenReady }
        assertEquals(600_000, browser.currentPosition)
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[1], 120_000))
        until("chapter") { browser.currentPosition == 120_000L }
        assertEquals(0, transitions)
    }

    @Test fun `the car browses New, In progress and Shows`() {
        val root = browser.getLibraryRoot(null).await().value!!
        fun inside(id: String) = browser.getChildren(id, 0, 50, null).await().value!!
        val tabs = inside(root.mediaId)
        assertEquals(listOf("New", "In progress", "Shows"), tabs.map { it.mediaMetadata.title })
        assertEquals(ids, inside(tabs[0].mediaId).map { it.episodeId })
        assertEquals(listOf(ids[1]), inside(tabs[1].mediaId).map { it.episodeId })
        val shows = inside(tabs[2].mediaId)
        assertEquals(listOf("The Field Notes", "Paper Trail"), shows.map { it.mediaMetadata.title })
        assertEquals(listOf(ids[0], ids[2]), inside(shows[0].mediaId).map { it.episodeId })
        // One page at a time.
        assertEquals(listOf(ids[2]), browser.getChildren(tabs[0].mediaId, 1, 2, null).await().value!!.map { it.episodeId })
    }

    private fun ask(words: String) = browser.setMediaItem(
        MediaItem.Builder().setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(words).build()).build(),
    )

    @Test fun `asking for a serial starts with the first unplayed episode and continues in order`() {
        runBlocking {
            val show = db.shows().showNow(repository.episodeNow(ids.first())!!.showId)!!
            db.shows().update(show.copy(serial = true))
        }
        ask("The Field Notes")
        until("serial queue") { queue() == listOf(ids[2], ids[0]) }
    }

    @Test fun `asking for a show plays its newest unplayed episode`() {
        runBlocking { repository.finish(ids[0]) }
        ask("field notes")
        until("the episode") { queue().firstOrNull() == ids[2] }
    }

    @Test fun `asking for an episode plays it`() {
        ask("Letters never")
        until("the episode") { queue().firstOrNull() == ids[1] && browser.currentPosition == 600_000L }
    }

    @Test fun `asking for nothing in particular plays New`() {
        ask("")
        until("New") { queue() == ids }
    }

    @Test fun `picking an episode in the car plays it as the app does`() {
        browser.setMediaItem(MediaItem.Builder().setMediaId(ids[1].toString()).build())
        until("the queue") { queue() == listOf(ids[1], ids[2]) && browser.currentPosition == 600_000L }
    }

    @Test fun `skipping on keeps your place and moves the queue along`() {
        send(Commands.PLAY_NEW)
        until("New") { queue() == ids }
        browser.seekToNextMediaItem()
        until("the next one, where you left it") { browser.currentMediaItem?.episodeId == ids[1] && browser.currentPosition == 600_000L }
        assertFalse(runBlocking { repository.episodeNow(ids[0])!!.played })
    }

    @Test fun `switching between audio and video keeps position and queue`() {
        val videoEpId = runBlocking {
            val showId = db.shows().followedNow().first().id
            db.episodes().insert(
                listOf(
                    EpisodeEntity(
                        showId = showId, guid = "vid-hls", title = "Primary Tech Video", description = null,
                        publishedAt = System.currentTimeMillis(), durationMs = 3_600_000,
                        audioUrl = "http://127.0.0.1:1/ep.mp3", audioType = "audio/mpeg", audioBytes = null,
                        imageUrl = null, link = null, season = null, number = null, type = null, chaptersUrl = null,
                        videoUrl = "http://127.0.0.1:1/ep.m3u8", videoType = "application/x-mpegURL",
                        isNew = true, positionMs = 420_000,
                    ),
                ),
            ).single()
        }
        send(Commands.PLAY_EPISODE, Args.playEpisode(videoEpId, 420_000))
        until("audio loaded") { browser.currentMediaItem?.episodeId == videoEpId }
        assertTrue(browser.currentMediaItem!!.mediaMetadata.hasVideo)
        assertFalse(browser.currentMediaItem!!.mediaMetadata.isVideo)
        val originalQueue = queue()

        val audioMetadata = browser.currentMediaItem!!.mediaMetadata
        send(Commands.SET_VIDEO_MODE, Args.videoMode(true))
        until("switched to video") { browser.currentMediaItem?.mediaMetadata?.isVideo == true }
        // An extras-only change is invisible to Media3 Compose state equality.
        assertFalse(audioMetadata == browser.currentMediaItem?.mediaMetadata)
        assertEquals(videoEpId, browser.currentMediaItem?.episodeId)
        assertEquals(420_000L, browser.currentPosition)
        assertTrue(browser.playWhenReady)
        assertEquals(originalQueue, queue())

        browser.pause()
        send(Commands.SET_VIDEO_MODE, Args.videoMode(false))
        until("switched back to audio") { browser.currentMediaItem?.mediaMetadata?.isVideo == false }
        assertEquals(videoEpId, browser.currentMediaItem?.episodeId)
        assertEquals(420_000L, browser.currentPosition)
        assertFalse(browser.playWhenReady)
        assertEquals(originalQueue, queue())
    }

    @Test fun `starting playback automatically fetches publisher chapters and transcript`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val chaptersJson = """{"version":"1.2.0","chapters":[{"startTime":0,"title":"Intro"},{"startTime":120,"title":"Main"}]}"""
        val vtt = "WEBVTT\n\n00:00:00.000 --> 00:00:08.000\nWelcome to the show.\n\n00:02:00.000 --> 00:02:10.000\nMain topic begins.\n"
        server.createContext("/chapters.json") { ex ->
            val bytes = chaptersJson.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/transcript.vtt") { ex ->
            val bytes = vtt.toByteArray()
            ex.responseHeaders.add("Content-Type", "text/vtt")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val epId = runBlocking {
                val showId = db.shows().followedNow().first().id
                db.episodes().insert(
                    listOf(
                        EpisodeEntity(
                            showId = showId, guid = "auto-assets", title = "Auto Assets Episode", description = null,
                            publishedAt = System.currentTimeMillis(), durationMs = 1_800_000,
                            audioUrl = "http://127.0.0.1:1/auto.mp3", audioType = "audio/mpeg", audioBytes = null,
                            imageUrl = null, link = null, season = null, number = null, type = null,
                            chaptersUrl = "$base/chapters.json",
                            transcriptUrl = "$base/transcript.vtt",
                            transcriptType = "text/vtt",
                            isNew = true,
                        ),
                    ),
                ).single()
            }
            send(Commands.PLAY_EPISODE, Args.playEpisode(epId, null))
            until("publisher chapters fetched automatically") {
                runBlocking { db.chapters().forEpisode(epId).first().map { it.title } == listOf("Intro", "Main") }
            }
            until("publisher transcript fetched automatically") {
                runBlocking { db.transcripts().transcriptNow(epId)?.complete == true && db.transcripts().linesNow(epId).size == 2 }
            }
        } finally {
            server.stop(0)
        }
    }
}

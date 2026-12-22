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

    private fun until(what: String, tries: Int = 600, check: () -> Boolean) {
        repeat(tries) { if (check()) return; idle() }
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

    @Test fun `global speed applies everywhere and persists`() {
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids.first(), null))
        until("loaded") { browser.currentMediaItem?.episodeId == ids.first() }
        browser.setPlaybackSpeed(1.5f)
        until("global speed saved") { runBlocking { settings.speed.first() == 1.5f } }
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[1], null))
        until("second episode keeps global speed") { browser.currentMediaItem?.episodeId == ids[1] && browser.playbackParameters.speed == 1.5f }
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
    }

    /** An episode that isn't in New, so it's only in the queue when it was put there. */
    private fun older(): Long = runBlocking {
        db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = db.shows().followedNow().first().id, guid = "old", title = "Picked by hand", description = null,
                    publishedAt = 1_000, durationMs = 2_400_000, audioUrl = "http://127.0.0.1:1/old.mp3", audioType = null, audioBytes = null,
                    imageUrl = null, link = null, season = null, number = null, type = null, chaptersUrl = null,
                    videoUrl = "http://127.0.0.1:1/old.m3u8", videoType = "application/x-mpegURL",
                ),
            ),
        ).single()
    }

    private fun playFirstWithOnePicked(): Long {
        val old = older()
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[0], null))
        until("the queue") { queue() == ids }
        assertTrue(browser.addToUpNext(old))
        // Its title comes from the service, so by then it's really there.
        until("the picked one, last") { queue() == ids + old && browser.getMediaItemAt(3).mediaMetadata.title != null }
        return old
    }

    @Test fun `an episode put in Up next by hand stays when another is played`() {
        val old = playFirstWithOnePicked()
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[1], null))
        until("the picked one next, then New") { queue() == listOf(ids[1], old, ids[2]) }
        send(Commands.PLAY_NEW)
        until("the same with Play all") { queue() == listOf(ids[0], old, ids[1], ids[2]) }
        browser.setMediaItem(MediaItem.Builder().setMediaId(ids[2].toString()).build())
        until("and from the car") { queue() == listOf(ids[2], old) }
        // Once it's the one playing, it's no longer still to come.
        send(Commands.PLAY_EPISODE, Args.playEpisode(old, null))
        until("just once") { queue() == listOf(old) + ids }
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[1], null))
        until("New only") { queue() == listOf(ids[1], ids[2]) }
    }

    @Test fun `Play next on one that was following on makes it picked`() {
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[0], null))
        until("the queue") { queue() == ids }
        assertTrue(browser.playNext(ids[1]))
        until("picked") { queue() == ids && browser.getMediaItemAt(1).mediaMetadata.run { isPicked && title != null } }
        // On its own the last of New has nothing after it.
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[2], null))
        until("still next") { queue() == listOf(ids[2], ids[1]) }
    }

    @Test fun `what you put in Up next is still yours after a restart`() {
        val old = playFirstWithOnePicked()
        until("saved") { runBlocking { settings.queue.first() == ids + old && settings.pickedInQueue.first() == setOf(old) } }
        stop()
        start()
        send(Commands.RESTORE)
        until("the queue") { queue() == ids + old }
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[1], null))
        until("the picked one next") { queue() == listOf(ids[1], old, ids[2]) }
    }

    @Test fun `Clear can be undone, and what was picked stays picked`() {
        val old = playFirstWithOnePicked()
        val cleared = browser.clearUpNext()
        until("cleared") { queue() == listOf(ids[0]) }
        browser.restoreUpNext(cleared)
        until("back in order") { queue() == ids + old && browser.getMediaItemAt(3).mediaMetadata.title != null }
        assertEquals(listOf(false, false, false, true), List(4) { browser.getMediaItemAt(it).mediaMetadata.isPicked })
    }

    @Test fun `a chapter tap moves within the episode, keeping Up next and video`() {
        val old = older()
        send(Commands.PLAY_EPISODE, Args.playEpisode(old, 1_000))
        until("loaded") { queue() == listOf(old) + ids }
        browser.removeUpNext(ids[0])
        until("one taken out") { queue() == listOf(old, ids[1], ids[2]) }
        send(Commands.SET_VIDEO_MODE, Args.videoMode(true))
        until("video") { browser.currentMediaItem?.mediaMetadata?.isVideo == true }
        send(Commands.PLAY_EPISODE, Args.playEpisode(old, 60_000))
        until("moved") { browser.currentPosition == 60_000L }
        assertEquals(listOf(old, ids[1], ids[2]), queue())
        assertTrue(browser.currentMediaItem!!.mediaMetadata.isVideo)
    }

    @Test fun `Play all with the Started filter plays only what you've started`() {
        send(Commands.PLAY_NEW, Args.playNew(startedOnly = true))
        until("the one in progress") { queue() == listOf(ids[1]) && browser.currentPosition == 600_000L }
    }

    @Test fun `a dropped stream loads again by itself, and Play loads it at once`() {
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[0], null))
        until("the stream failed", tries = 3_000) { browser.playerError != null && browser.playbackState == Player.STATE_IDLE }
        until("another try", tries = 3_000) { browser.playbackState == Player.STATE_BUFFERING }
        until("that failed too", tries = 3_000) { browser.playbackState == Player.STATE_IDLE }
        // The button shows Play now, so that's what one tap does.
        browser.togglePlay()
        until("loading") { browser.playbackState == Player.STATE_BUFFERING }
        assertTrue(browser.playWhenReady)
        assertEquals(ids[0], browser.currentMediaItem?.episodeId)
    }

    @Test fun `a transcript or chapter tap after a failed stream loads it again`() {
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[0], null))
        until("the stream failed", tries = 3_000) { browser.playerError != null && browser.playbackState == Player.STATE_IDLE }
        browser.playFrom(30_000)
        until("loading from there") { browser.playbackState == Player.STATE_BUFFERING && browser.currentPosition == 30_000L }
    }

    @Test fun `the car browses New, In progress, Shows and Downloads`() {
        runBlocking { db.episodes().setDownloaded(ids[2], downloadedAt = 1_000L, downloadBytes = 2048L, autoDownloaded = false) }
        val root = browser.getLibraryRoot(null).await().value!!
        fun inside(id: String) = browser.getChildren(id, 0, 50, null).await().value!!
        val tabs = inside(root.mediaId)
        assertEquals(listOf("New", "In progress", "Shows", "Downloads"), tabs.map { it.mediaMetadata.title })
        assertEquals(ids, inside(tabs[0].mediaId).map { it.episodeId })
        assertEquals(listOf(ids[1]), inside(tabs[1].mediaId).map { it.episodeId })
        val shows = inside(tabs[2].mediaId)
        assertEquals(listOf("The Field Notes", "Paper Trail"), shows.map { it.mediaMetadata.title })
        assertEquals(listOf(ids[0], ids[2]), inside(shows[0].mediaId).map { it.episodeId })
        assertEquals(listOf(ids[2]), inside(tabs[3].mediaId).map { it.episodeId })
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

    @Test fun `playing something else keeps a paused episode's place without counting as listening`() {
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[1], null))
        until("in History") { runBlocking { repository.episodeNow(ids[1])!!.lastPlayedAt != 600_000L } }
        browser.pause()
        until("paused") { !browser.playWhenReady }
        // As it was before History was cleared, and with the player a little off the saved place.
        runBlocking { db.episodes().setState(ids[1], played = false, positionMs = 600_000, lastPlayedAt = 5) }
        // By index: a plain seek is ignored until the stream has loaded.
        browser.seekTo(browser.currentMediaItemIndex, 600_040)
        until("moved") { browser.currentPosition == 600_040L }
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[0], null))
        until("its place saved") { queue().firstOrNull() == ids[0] && runBlocking { repository.episodeNow(ids[1])!!.positionMs == 600_040L } }
        // Every save on the way out has landed once the next episode is in History.
        until("the next one in History") { runBlocking { repository.episodeNow(ids[0])!!.lastPlayedAt != null } }
        repeat(20) { idle() }
        assertEquals(5L, runBlocking { repository.episodeNow(ids[1])!!.lastPlayedAt })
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

        val audioMetadata = browser.currentMediaItem!!.mediaMetadata
        send(Commands.SET_VIDEO_MODE, Args.videoMode(true))
        until("switched to video") { browser.currentMediaItem?.mediaMetadata?.isVideo == true }
        // An extras-only change is invisible to Media3 Compose state equality.
        assertFalse(audioMetadata == browser.currentMediaItem?.mediaMetadata)
        assertEquals(videoEpId, browser.currentMediaItem?.episodeId)
        assertEquals(420_000L, browser.currentPosition)
        assertTrue(browser.playWhenReady)

        send(Commands.SET_VIDEO_MODE, Args.videoMode(false))
        until("switched back to audio") { browser.currentMediaItem?.mediaMetadata?.isVideo == false }
        assertEquals(videoEpId, browser.currentMediaItem?.episodeId)
        assertEquals(420_000L, browser.currentPosition)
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

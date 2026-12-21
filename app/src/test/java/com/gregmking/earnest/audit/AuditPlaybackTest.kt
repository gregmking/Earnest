package com.gregmking.earnest.audit

import com.gregmking.earnest.playback.*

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
class AuditPlaybackTest {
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
        repeat(4000) { if (check()) return; idle() }
        error("Never happened: $what")
    }

    private fun <T> ListenableFuture<T>.await(): T { until("an answer") { isDone }; return get() }

    private fun send(name: String, args: Bundle = Bundle.EMPTY) = browser.sendCustomCommand(SessionCommand(name, Bundle.EMPTY), args).await()

    private fun queue(player: Player = browser) = List(player.mediaItemCount) { player.getMediaItemAt(it).episodeId }


    private fun older(): Long = runBlocking {
        val showId = db.shows().followedNow().first().id
        db.episodes().insert(listOf(EpisodeEntity(
            showId = showId, guid = "old", title = "Picked by hand", description = null, publishedAt = 1_000, durationMs = 2_400_000,
            audioUrl = "http://127.0.0.1:1/old.mp3", audioType = null, audioBytes = null, imageUrl = null, link = null,
            season = null, number = null, type = null, chaptersUrl = null,
            videoUrl = "http://127.0.0.1:1/old.m3u8", videoType = "application/x-mpegURL",
        ))).single()
    }

    @Test fun `F01a playing another episode drops the hand-queued one`() {
        val old = older()
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[0], null))
        until("queue") { queue() == ids }
        assertTrue(browser.addToUpNext(old))
        until("hand-queued") { queue() == ids + old }
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[1], null))
        until("replaced") { browser.currentMediaItem?.episodeId == ids[1] }
        println("AUDIT F01a queue after = " + queue() + " hand-queued=" + old)
        assertFalse(old in queue())
    }

    @Test fun `F01b a chapter tap on the playing episode drops the hand-queued one`() {
        val old = older()
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[0], null))
        until("queue") { queue() == ids }
        assertTrue(browser.addToUpNext(old))
        until("hand-queued") { queue() == ids + old }
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[0], 60_000))
        until("moved") { browser.currentPosition == 60_000L }
        println("AUDIT F01b queue after = " + queue())
        assertFalse(old in queue())
    }

    @Test fun `F01c a chapter tap drops video back to audio`() {
        val old = older()
        send(Commands.PLAY_EPISODE, Args.playEpisode(old, 1_000))
        until("loaded") { browser.currentMediaItem?.episodeId == old }
        send(Commands.SET_VIDEO_MODE, Args.videoMode(true))
        until("video") { browser.currentMediaItem?.mediaMetadata?.isVideo == true }
        send(Commands.PLAY_EPISODE, Args.playEpisode(old, 60_000))
        until("moved") { browser.currentPosition == 60_000L }
        println("AUDIT F01c isVideo after = " + browser.currentMediaItem?.mediaMetadata?.isVideo)
        assertFalse(browser.currentMediaItem!!.mediaMetadata.isVideo)
    }

    @Test fun `F03 a failed stream stays stopped, the queue halts and pause is what the first tap does`() {
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[0], null))
        until("the stream failed") { browser.playerError != null }
        println("AUDIT F03 error: state=" + browser.playbackState + " playWhenReady=" + browser.playWhenReady + " item=" + browser.currentMediaItemIndex)
        assertEquals(Player.STATE_IDLE, browser.playbackState)
        assertTrue(browser.playWhenReady)
        repeat(3000) { idle() } // a minute of the player's time
        println("AUDIT F03 a minute on: state=" + browser.playbackState + " item=" + browser.currentMediaItemIndex)
        assertEquals(Player.STATE_IDLE, browser.playbackState)
        assertEquals(0, browser.currentMediaItemIndex)
        // Chapter and transcript taps in Now Playing.
        browser.seekTo(30_000); if (!browser.playWhenReady) browser.play()
        repeat(50) { idle() }
        println("AUDIT F03 after a chapter tap: state=" + browser.playbackState)
        assertEquals(Player.STATE_IDLE, browser.playbackState)
        // PlayerActions.togglePause, word for word.
        fun toggle() { browser.let { if (it.playWhenReady) it.pause() else it.play() } }
        toggle(); repeat(50) { idle() }
        println("AUDIT F03 first tap: state=" + browser.playbackState + " playWhenReady=" + browser.playWhenReady)
        assertEquals(Player.STATE_IDLE, browser.playbackState)
        assertFalse(browser.playWhenReady)
        toggle()
        until("second tap loads") { browser.playbackState == Player.STATE_BUFFERING }
        println("AUDIT F03 second tap: loading")
    }

    private fun spaced(gapMs: Long): Pair<Int, Set<Float>> {
        val seen = mutableListOf<Float>()
        val player = service.get().onGetSession(androidx.media3.session.MediaSession.ControllerInfo.createTestOnlyControllerInfo(context.packageName, 0, 0, 0, 0, true, Bundle.EMPTY, true))!!.player
        val listener = object : Player.Listener { override fun onPlaybackParametersChanged(p: androidx.media3.common.PlaybackParameters) { seen += p.speed } }
        fun real(ms: Long) { val end = System.nanoTime() + ms * 1_000_000; while (System.nanoTime() < end) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2)); Thread.sleep(2) } }
        browser.setPlaybackSpeed(1f); real(500)
        player.addListener(listener)
        for (s in listOf(1.1f, 1.2f, 1.3f, 1.4f, 1.5f)) { browser.setPlaybackSpeed(s); real(gapMs) }
        real(1_000); val before = seen.size; seen.clear(); real(2_000)
        println("AUDIT S2 gap=${gapMs}ms: changes until 1 s after the last tap=$before, in the next 2 s=${seen.size} ${seen.toSet()} now=${player.playbackParameters.speed}")
        player.removeListener(listener)
        return seen.size to seen.toSet()
    }

    @Test fun `S2 speed taps at human pace`() {
        send(Commands.PLAY_EPISODE, Args.playEpisode(ids[0], null))
        until("loaded") { browser.currentMediaItem?.episodeId == ids[0] }
        println("AUDIT S2 " + listOf(200L, 120L, 80L, 40L, 20L, 10L, 5L).associateWith { spaced(it).first })
    }
}

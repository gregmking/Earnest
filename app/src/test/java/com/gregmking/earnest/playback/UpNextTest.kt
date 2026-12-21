package com.gregmking.earnest.playback

import android.app.Application
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class UpNextTest {
    private lateinit var player: Player

    @Before fun setUp() {
        // Fills in an item added by id alone, as the service does.
        player = object : ForwardingPlayer(ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Context>()).build()) {
            override fun addMediaItem(index: Int, mediaItem: MediaItem) = super.addMediaItem(index, item(mediaItem.episodeId!!))
            override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) = super.addMediaItems(index, mediaItems.map { item(it.episodeId!!) })
        }
        player.setMediaItems((1L..4L).map(::item))
        player.seekTo(1, 0)
    }

    @After fun tearDown() = player.release()

    private fun item(id: Long) = MediaItem.Builder().setMediaId("$id").setUri("https://example.com/$id.mp3").build()
    private fun queue() = player.upNext().map { it.episodeId }

    @Test fun `bulk marking removes runs without disturbing the loaded episode or unrelated entries`() {
        player.addToUpNext(5)
        player.addToUpNext(6)
        player.addToUpNext(7)
        player.removePlayedFromQueue(setOf(1L, 2L, 3L, 4L, 6L))
        assertEquals(2L, player.currentMediaItem?.episodeId)
        assertEquals(listOf(5L, 7L), queue())
    }

    @Test fun `only what comes after the current episode is up next`() = assertEquals(listOf(3L, 4L), queue())

    @Test fun `Play next adds an episode, or moves one already coming up`() {
        assertTrue(player.playNext(4))
        assertEquals(listOf(4L, 3L), queue())
        assertEquals(2L, player.currentMediaItem?.episodeId)
        assertFalse(player.playNext(2))
        assertEquals(listOf(4L, 3L), queue())
    }

    @Test fun `Add to Up next puts an episode last, once`() {
        assertTrue(player.addToUpNext(1))
        assertEquals(listOf(3L, 4L, 1L), queue())
        assertEquals(setOf(3L, 4L, 1L), player.upNextIds())
        assertFalse(player.addToUpNext(3))
        assertFalse(player.addToUpNext(2))
        assertEquals(listOf(3L, 4L, 1L), queue())
    }

    @Test fun `episodes move, leave and clear without touching the current one`() {
        player.moveUpNext(3, 1)
        assertEquals(listOf(4L, 3L), queue())
        player.moveUpNext(3, 9)
        assertEquals(listOf(4L, 3L), queue())
        player.removeUpNext(4)
        player.removeUpNext(2)
        assertEquals(listOf(3L), queue())
        player.clearUpNext()
        player.clearUpNext()
        assertTrue(queue().isEmpty())
        assertEquals(2L, player.currentMediaItem?.episodeId)
    }

    @Test fun `one taken out goes back where it was`() {
        assertEquals(0, player.removeUpNext(3))
        player.insertUpNext(3, 0)
        player.insertUpNext(3, 0)
        assertEquals(listOf(3L, 4L), queue())
    }

    @Test fun `Clear can be undone, without doubling what was added since`() {
        val cleared = player.clearUpNext()
        assertTrue(queue().isEmpty())
        player.addToUpNext(4)
        player.restoreUpNext(cleared)
        assertEquals(listOf(4L, 3L), queue())
        assertEquals(2L, player.currentMediaItem?.episodeId)
    }

    @Test fun `tapping one skips to it`() {
        player.playUpNext(4)
        assertEquals(4L, player.currentMediaItem?.episodeId)
        assertTrue(player.playWhenReady)
    }
}
